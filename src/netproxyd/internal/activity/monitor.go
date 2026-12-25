// Package activity 在宿主内共享一条连接订阅，按需保留用量聚合。
package activity

import (
	"cmp"
	"context"
	"slices"
	"strings"
	"sync"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
)

type Monitor struct {
	Connect  func(context.Context) (*serviceapi.Client, error)
	mu       sync.Mutex
	watchers int
	wake     chan struct{}
	online   bool
	enabled  bool
	since    int64
	active   map[string]*serviceapi.Connection
	recent   []serviceapi.Connection
	revision uint64
	history
}

type Snapshot struct {
	Online bool                    `json:"online"`
	Total  int                     `json:"total"`
	Items  []serviceapi.Connection `json:"items"`
}

func New(path string, enabled bool, connect func(context.Context) (*serviceapi.Client, error)) *Monitor {
	return &Monitor{
		Connect: connect, revision: 1, wake: make(chan struct{}, 1),
		enabled: enabled, since: time.Now().UnixMilli(),
		active:  make(map[string]*serviceapi.Connection),
		history: history{path: path, pending: make(map[slot]Bytes)},
	}
}

func (m *Monitor) signal() {
	select {
	case m.wake <- struct{}{}:
	default:
	}
}

func (m *Monitor) SetEnabled(enabled bool) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.enabled != enabled {
		m.enabled = enabled
		m.since = time.Now().UnixMilli()
		m.signal()
	}
}

func (m *Monitor) Watch(delta int) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.watchers += delta
	m.signal()
}

func (m *Monitor) Snapshot(previous uint64) (Snapshot, uint64) {
	m.mu.Lock()
	revision := m.revision
	if previous != 0 && previous == revision {
		m.mu.Unlock()
		return Snapshot{}, previous
	}
	result := Snapshot{Online: m.online}
	if m.online {
		result.Total = len(m.active)
		result.Items = make([]serviceapi.Connection, 0, len(m.active)+len(m.recent))
		for _, c := range m.active {
			result.Items = append(result.Items, *c)
		}
		for i := len(m.recent) - 1; i >= 0; i-- {
			result.Items = append(result.Items, m.recent[i])
		}
	}
	m.mu.Unlock()
	slices.SortFunc(result.Items[:result.Total], func(a, b serviceapi.Connection) int {
		return cmp.Or(cmp.Compare(b.Start, a.Start), strings.Compare(a.ID, b.ID))
	})
	return result, revision
}

// 只有打开请求页或启用历史统计时才连接内核。退出前等待订阅停止再刷盘。
func (m *Monitor) Run(ctx context.Context) {
	var cancel context.CancelFunc
	var done chan struct{}
	var tick *time.Ticker
	var flush <-chan time.Time
	for {
		m.mu.Lock()
		wanted := m.enabled || m.watchers > 0
		// 暂停后仍需刷完已统计的增量，写入失败时下一分钟重试。
		needsFlush := m.enabled || len(m.pending) > 0
		m.mu.Unlock()
		if !wanted || ctx.Err() != nil {
			if cancel != nil {
				cancel()
				<-done
				cancel = nil
				m.mu.Lock()
				clear(m.active)
				m.recent = nil
				m.mu.Unlock()
			}
			if ctx.Err() != nil {
				if tick != nil {
					tick.Stop()
				}
				return
			}
		} else if cancel == nil {
			var session context.Context
			session, cancel = context.WithCancel(ctx)
			done = make(chan struct{})
			go func() {
				defer close(done)
				for session.Err() == nil {
					client, err := m.Connect(session)
					if err == nil {
						_ = client.SubscribeConnections(session, m.consume)
						client.Close()
					}
					m.mu.Lock()
					m.online = false
					m.revision++
					m.mu.Unlock()
					select {
					case <-session.Done():
						return
					case <-time.After(2 * time.Second):
					}
				}
			}()
		}
		if needsFlush && tick == nil {
			tick = time.NewTicker(time.Minute)
			flush = tick.C
		} else if !needsFlush && tick != nil {
			tick.Stop()
			tick = nil
			flush = nil
		}
		select {
		case <-ctx.Done():
		case <-m.wake:
		case <-flush:
			m.mu.Lock()
			_ = m.flush()
			m.mu.Unlock()
		}
	}
}

func (m *Monitor) consume(reset bool, events []serviceapi.ConnectionEvent) {
	m.mu.Lock()
	defer m.mu.Unlock()
	now := time.Now()
	previous := m.active
	if reset {
		previous = make(map[string]*serviceapi.Connection, len(m.active)+len(m.recent))
		for id, c := range m.active {
			previous[id] = c
		}
		for i := range m.recent {
			previous[m.recent[i].ID] = &m.recent[i]
		}
		clear(m.active)
		m.recent = nil
		m.online = true
	}
	for _, event := range events {
		c := event.Detail
		if event.Kind == 1 {
			current := m.active[event.ID]
			if current == nil {
				continue
			}
			current.UpRate, current.DownRate = event.Up, event.Down
			current.Up += event.Up
			current.Down += event.Down
			m.add(now, current, event.Up, event.Down)
			continue
		}
		if c == nil {
			if event.Kind != 2 {
				continue
			}
			c = m.active[event.ID]
			if c == nil {
				continue
			}
		}
		if event.Kind == 2 {
			if m.active[c.ID] == nil && slices.ContainsFunc(m.recent, func(old serviceapi.Connection) bool { return c.ID == old.ID }) {
				continue
			}
			c.End = event.End
			c.UpRate, c.DownRate = 0, 0
		}
		// 首次快照仅设基线；断线重连和关闭帧都按累计值补差，不能再加一次总量。
		if prior := previous[c.ID]; prior != nil {
			m.add(now, c, c.Up-prior.Up, c.Down-prior.Down)
		} else if c.Start >= m.since {
			m.add(now, c, c.Up, c.Down)
		}
		if c.End == 0 {
			m.active[c.ID] = c
		} else {
			delete(m.active, c.ID)
			m.recent = append(m.recent, *c)
		}
	}
	if len(m.recent) > 1000 {
		m.recent = m.recent[len(m.recent)-1000:]
	}
	m.revision++
}
