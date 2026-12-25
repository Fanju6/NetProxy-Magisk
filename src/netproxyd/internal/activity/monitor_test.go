package activity

import (
	"path/filepath"
	"testing"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
)

func TestAccounting(t *testing.T) {
	path := filepath.Join(t.TempDir(), "data", "usage.db")
	m := New(path, true, nil)
	report := func(dimension, value string) Report {
		t.Helper()
		r, err := m.Report("day", 0, dimension, value)
		if err != nil {
			t.Fatal(err)
		}
		return r
	}
	if !report("", "").Enabled {
		t.Fatal("首次使用应默认记录")
	}
	defer func() { _ = m.Close() }()
	conn := serviceapi.Connection{ID: "a", Domain: "example.org", App: "browser", Type: "direct", Outbound: "direct", Start: m.since - 5000, Up: 100, Down: 200}
	m.consume(true, []serviceapi.ConnectionEvent{{Detail: new(conn)}})
	m.consume(false, []serviceapi.ConnectionEvent{{Kind: 1, ID: "a", Up: 10, Down: 20}})
	snapshot, version := m.Snapshot(0)
	if !snapshot.Online || snapshot.Total != 1 || snapshot.Items[0].DownRate != 20 || snapshot.Items[0].Up != 110 {
		t.Fatal(snapshot)
	}
	if _, next := m.Snapshot(version); next != version {
		t.Fatal("无变化时重复发送")
	}
	conn.Up, conn.Down = 112, 225
	m.consume(true, []serviceapi.ConnectionEvent{{Detail: new(conn)}})
	conn.Up, conn.Down, conn.End = 113, 226, m.since+30
	end := serviceapi.ConnectionEvent{Kind: 2, ID: conn.ID, End: conn.End, Detail: new(conn)}
	m.consume(false, []serviceapi.ConnectionEvent{end, end})
	short := serviceapi.Connection{ID: "b", Start: m.since + 1, End: m.since + 10, App: "app", Domain: "other.net", Outbound: "Proxy", Up: 7, Down: 30}
	m.consume(false, []serviceapi.ConnectionEvent{{Kind: 2, ID: "b", Detail: new(short), End: short.End}})
	m.consume(true, []serviceapi.ConnectionEvent{{Detail: new(conn)}, {Detail: new(short)}})
	if s, _ := m.Snapshot(0); s.Total != 0 || len(s.Items) != 2 || s.Items[0].ID != "b" {
		t.Fatal(s)
	}
	if r := report("", ""); r.Total != (Bytes{20, 56}) || r.Direct != (Bytes{13, 26}) || len(r.Bars) != 24 || r.Apps[0].Name != "browser" {
		t.Fatal(r)
	}
	if err := m.Close(); err != nil {
		t.Fatal(err)
	}
	m = New(path, true, nil)
	if r := report("app", "app"); !r.Enabled || r.Total != (Bytes{7, 30}) || len(r.Domains) != 1 || r.Domains[0].Name != "other.net" {
		t.Fatal(r)
	}
	if r := report("node", "direct"); r.Total != (Bytes{13, 26}) {
		t.Fatal(r)
	}
	if r := report("domain", "other.net"); r.Total != (Bytes{7, 30}) {
		t.Fatal(r)
	}
	conn.End = 0
	m.consume(true, []serviceapi.ConnectionEvent{{Detail: new(conn)}})
	m.consume(false, []serviceapi.ConnectionEvent{{Kind: 1, ID: "a", Down: 4}})
	if enabled, err := m.Clear(); err != nil || !enabled {
		t.Fatal(err)
	}
	conn.Down += 14
	m.consume(true, []serviceapi.ConnectionEvent{{Detail: new(conn)}})
	m.SetEnabled(false)
	m.consume(false, []serviceapi.ConnectionEvent{{Kind: 1, ID: "a", Down: 5000}})
	if r := report("", ""); r.Enabled || r.Total != (Bytes{0, 10}) {
		t.Fatal(r)
	}
	if err := m.Close(); err != nil {
		t.Fatal(err)
	}
	m = New(path, false, nil)
	if r := report("", ""); r.Enabled || r.Total != (Bytes{0, 10}) {
		t.Fatal("关闭统计后仍应可读历史", r)
	}
	m.SetEnabled(true)
	if !report("", "").Enabled {
		t.Fatal("重新开启记录失败")
	}
}

func TestPeriodsAndRetention(t *testing.T) {
	now := time.Date(2024, 3, 31, 18, 0, 0, 0, time.UTC)
	for _, tc := range []struct {
		period string
		offset int
		start  string
		days   int
	}{
		{"week", 0, "2024-03-25", 7}, {"week", 1, "2024-03-18", 7}, {"month", 1, "2024-02-01", 29}, {"day", 1, "2024-03-30", 1},
	} {
		start, n := periodRange(now, tc.period, tc.offset)
		if start.Format(time.DateOnly) != tc.start || n != tc.days {
			t.Fatal(tc, start, n)
		}
	}
	m := New(filepath.Join(t.TempDir(), "usage.db"), true, nil)
	defer m.Close()
	expired := oldest(time.Now()).AddDate(0, 0, -1)
	m.add(expired, &serviceapi.Connection{}, 1234, 5678)
	if err := m.flush(); err != nil {
		t.Fatal(err)
	}
	if r, err := m.Report("month", 3, "", ""); err != nil || r.Total != (Bytes{}) {
		t.Fatal(err, r)
	}
}
