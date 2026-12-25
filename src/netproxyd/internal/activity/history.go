package activity

import (
	"cmp"
	"encoding/binary"
	"encoding/json/v2"
	"errors"
	"os"
	"path/filepath"
	"slices"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
	"github.com/sagernet/bbolt"
)

const dayLimit = 8192

type history struct {
	prunedBefore string
	writeErr     error
	path         string
	db           *bbolt.DB
	pending      map[slot]Bytes
}

type slot struct {
	day string
	dimensions
}

type dimensions struct {
	Hour              int
	Direct            bool
	App, Domain, Node string
}

type Bytes struct {
	Up   int64 `json:"upload"`
	Down int64 `json:"download"`
}

func (b Bytes) plus(other Bytes) Bytes { return Bytes{b.Up + other.Up, b.Down + other.Down} }

func (h *history) open() error {
	if h.db != nil {
		return nil
	}
	if err := os.MkdirAll(filepath.Dir(h.path), 0700); err != nil {
		return err
	}
	db, err := bbolt.Open(h.path, 0600, &bbolt.Options{Timeout: time.Second})
	if err != nil {
		return err
	}
	before := oldest(time.Now()).Format(time.DateOnly)
	err = db.Update(func(tx *bbolt.Tx) error {
		return prune(tx, before)
	})
	if err != nil {
		_ = db.Close()
		return err
	}
	h.db = db
	h.prunedBefore = before
	return nil
}

func (m *Monitor) Clear() (bool, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if err := m.open(); err != nil {
		return false, err
	}
	if err := m.db.Update(func(tx *bbolt.Tx) error { return prune(tx, "9999-12-31") }); err != nil {
		return false, err
	}
	clear(m.pending)
	m.writeErr = nil
	m.since = time.Now().UnixMilli()
	return m.enabled, nil
}

func (m *Monitor) Close() error {
	m.mu.Lock()
	defer m.mu.Unlock()
	err := m.flush()
	if m.db == nil {
		return err
	}
	err = errors.Join(err, m.db.Close())
	m.db = nil
	return err
}

// 只记录归属与字节数，不写入连接 ID、端口、源地址和请求内容。
func (m *Monitor) add(now time.Time, c *serviceapi.Connection, up, down int64) {
	if !m.enabled || up <= 0 && down <= 0 {
		return
	}
	k := slot{now.Format(time.DateOnly), dimensions{now.Hour(), c.Type == "direct", c.App, c.Domain, c.Outbound}}
	if _, ok := m.pending[k]; !ok && len(m.pending) >= dayLimit {
		k.App, k.Domain, k.Node = "", "", ""
	}
	m.pending[k] = m.pending[k].plus(Bytes{max(up, 0), max(down, 0)})
}

func oldest(now time.Time) time.Time {
	return time.Date(now.Year(), now.Month()-2, 1, 0, 0, 0, 0, now.Location())
}

func prune(tx *bbolt.Tx, before string) error {
	var expired [][]byte
	if err := tx.ForEach(func(name []byte, _ *bbolt.Bucket) error {
		if len(name) == len(time.DateOnly) && string(name) < before {
			expired = append(expired, slices.Clone(name))
		}
		return nil
	}); err != nil {
		return err
	}
	for _, name := range expired {
		if err := tx.DeleteBucket(name); err != nil {
			return err
		}
	}
	return nil
}

func stored(raw []byte) Bytes {
	if len(raw) != 16 {
		return Bytes{}
	}
	return Bytes{int64(binary.LittleEndian.Uint64(raw)), int64(binary.LittleEndian.Uint64(raw[8:]))}
}

// 每分钟批量提交，失败时保留内存增量。每天限制明细条数，超额仍计入总量。
func (h *history) flush() error {
	before := oldest(time.Now()).Format(time.DateOnly)
	if len(h.pending) == 0 && (h.db == nil || h.prunedBefore == before) {
		return nil
	}
	if err := h.open(); err != nil {
		return err
	}
	err := h.db.Update(func(tx *bbolt.Tx) error {
		for k, v := range h.pending {
			if k.day < before {
				continue
			}
			b, err := tx.CreateBucketIfNotExists([]byte(k.day))
			if err != nil {
				return err
			}

			key, err := json.Marshal(k.dimensions)
			if err != nil {
				return err
			}
			previous := b.Get(key)
			if previous == nil {
				if b.Sequence() >= dayLimit {
					key, _ = json.Marshal(dimensions{Hour: k.Hour, Direct: k.Direct})
					previous = b.Get(key)
				} else if _, err := b.NextSequence(); err != nil {
					return err
				}
			}
			v = v.plus(stored(previous))
			raw := binary.LittleEndian.AppendUint64(nil, uint64(v.Up))
			if err = b.Put(key, binary.LittleEndian.AppendUint64(raw, uint64(v.Down))); err != nil {
				return err
			}
		}
		if h.prunedBefore == before {
			return nil
		}
		return prune(tx, before)
	})
	h.writeErr = err
	if err == nil {
		h.prunedBefore = before
		clear(h.pending)
	}
	return err
}

type Entry struct {
	Name string `json:"name"`
	Bytes
}

type Report struct {
	Enabled bool    `json:"enabled"`
	Online  bool    `json:"online"`
	Start   string  `json:"start"`
	End     string  `json:"end"`
	Earlier bool    `json:"earlier"`
	Total   Bytes   `json:"total"`
	Direct  Bytes   `json:"direct"`
	Bars    []Bytes `json:"bars"`
	Apps    []Entry `json:"apps"`
	Domains []Entry `json:"domains"`
	Nodes   []Entry `json:"nodes"`
}

func ranking(values map[string]Bytes) []Entry {
	result := make([]Entry, 0, len(values))
	for k, v := range values {
		result = append(result, Entry{k, v})
	}
	slices.SortFunc(result, func(a, b Entry) int {
		return cmp.Or(cmp.Compare(b.Up+b.Down, a.Up+a.Down), cmp.Compare(a.Name, b.Name))
	})
	return result[:min(len(result), 100)]
}

func periodRange(now time.Time, period string, offset int) (time.Time, int) {
	start := time.Date(now.Year(), now.Month(), now.Day(), 0, 0, 0, 0, now.Location())
	switch period {
	case "week":
		return start.AddDate(0, 0, -(int(now.Weekday())+6)%7-7*offset), 7
	case "month":
		start = start.AddDate(0, -offset, 1-start.Day())
		return start, start.AddDate(0, 1, -1).Day()
	default:
		return start.AddDate(0, 0, -offset), 1
	}
}

func (m *Monitor) Report(period string, offset int, dimension, value string) (Report, error) {
	now := time.Now()
	start, days := periodRange(now, period, offset)
	result := Report{Start: start.Format(time.DateOnly), End: start.AddDate(0, 0, days-1).Format(time.DateOnly), Earlier: start.After(oldest(now))}
	bins := days
	if days == 1 {
		bins = 24
	}
	result.Bars = make([]Bytes, bins)
	apps, domains, nodes := map[string]Bytes{}, map[string]Bytes{}, map[string]Bytes{}
	collect := func(day int, d dimensions, v Bytes) {
		if dimension == "app" && d.App != value || dimension == "domain" && d.Domain != value || dimension == "node" && d.Node != value {
			return
		}
		if days == 1 {
			day = d.Hour
		}
		if day < 0 || day >= bins {
			return
		}
		result.Bars[day] = result.Bars[day].plus(v)
		result.Total = result.Total.plus(v)
		if d.Direct {
			result.Direct = result.Direct.plus(v)
		}
		apps[d.App] = apps[d.App].plus(v)
		domains[d.Domain] = domains[d.Domain].plus(v)
		nodes[d.Node] = nodes[d.Node].plus(v)
	}
	dates := map[string]int{}
	for i := range days {
		day := start.AddDate(0, 0, i)
		if !day.Before(oldest(now)) {
			dates[day.Format(time.DateOnly)] = i
		}
	}

	// 在同一把锁内取得待写增量和只读快照，扫描历史时不阻塞实时连接事件。
	m.mu.Lock()
	if err := m.open(); err != nil {
		m.mu.Unlock()
		return Report{}, err
	}
	result.Enabled, result.Online = m.enabled, m.online
	var tx *bbolt.Tx
	err := m.writeErr
	if err == nil {
		for k, v := range m.pending {
			if index, ok := dates[k.day]; ok {
				collect(index, k.dimensions, v)
			}
		}
		tx, err = m.db.Begin(false)
	}
	m.mu.Unlock()
	if err != nil {
		return Report{}, err
	}
	defer tx.Rollback()
	for date, index := range dates {
		b := tx.Bucket([]byte(date))
		if b == nil {
			continue
		}
		if err := b.ForEach(func(key, v []byte) error {
			var d dimensions
			if err := json.Unmarshal(key, &d); err != nil {
				return err
			}
			collect(index, d, stored(v))
			return nil
		}); err != nil {
			return Report{}, err
		}
	}
	result.Apps, result.Domains, result.Nodes = ranking(apps), ranking(domains), ranking(nodes)
	return result, nil
}
