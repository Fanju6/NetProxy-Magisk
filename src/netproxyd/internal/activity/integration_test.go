package activity

import (
	"context"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
)

// 仅显式提供测试内核时运行。流量、代理和控制接口全部限制在回环地址。
func TestLocalCore(t *testing.T) {
	binary := os.Getenv("NETPROXY_TEST_SING_BOX")
	if binary == "" {
		t.Skip("未指定测试内核")
	}
	port := func() int {
		l, err := net.Listen("tcp4", "127.0.0.1:0")
		if err != nil {
			t.Fatal(err)
		}
		defer l.Close()
		return l.Addr().(*net.TCPAddr).Port
	}
	ctx, cancel := context.WithTimeout(t.Context(), 15*time.Second)
	defer cancel()
	api, proxy := port(), port()
	dir := t.TempDir()
	config := fmt.Sprintf(`{
        "log":{"level":"fatal"},
        "services":[{"type":"api","listen":"127.0.0.1","listen_port":%d,"secret":"test-secret"}],
        "inbounds":[{"type":"mixed","tag":"test-in","listen":"127.0.0.1","listen_port":%d}],
        "outbounds":[{"type":"direct","tag":"test-out"}],
        "route":{"find_process":true,"final":"test-out"}
    }`, api, proxy)
	if err := os.WriteFile(filepath.Join(dir, "config.json"), []byte(config), 0600); err != nil {
		t.Fatal(err)
	}
	cmd := exec.CommandContext(ctx, binary, "run", "-c", "config.json")
	cmd.Dir = dir
	cmd.Stderr = os.Stderr
	if err := cmd.Start(); err != nil {
		t.Fatal(err)
	}
	defer func() { cancel(); _ = cmd.Wait() }()
	address := fmt.Sprintf("127.0.0.1:%d", api)
	client, err := serviceapi.New(address, "test-secret")
	if err != nil {
		t.Fatal(err)
	}
	defer client.Close()
	for {
		if _, err := client.Ready(ctx); err == nil {
			break
		} else if ctx.Err() != nil {
			t.Fatal(err)
		}
		time.Sleep(50 * time.Millisecond)
	}
	m := New(filepath.Join(dir, "usage.db"), true, func(context.Context) (*serviceapi.Client, error) { return serviceapi.New(address, "test-secret") })
	done := make(chan struct{})
	go func() { defer close(done); m.Run(ctx) }()
	defer func() { cancel(); <-done; _ = m.Close() }()
	wait := func(match func(Snapshot) bool) Snapshot {
		t.Helper()
		for {
			state, _ := m.Snapshot(0)
			if match(state) {
				return state
			}
			if ctx.Err() != nil {
				t.Fatalf("未收到预期快照: %+v", state)
			}
			time.Sleep(25 * time.Millisecond)
		}
	}
	wait(func(s Snapshot) bool { return s.Online })
	target := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = io.WriteString(w, strings.Repeat("A", 4096))
		w.(http.Flusher).Flush()
		<-r.Context().Done()
	}))
	defer target.Close()
	u, _ := url.Parse(fmt.Sprintf("http://127.0.0.1:%d", proxy))
	browser := http.Client{Transport: &http.Transport{Proxy: http.ProxyURL(u)}}
	req, _ := http.NewRequestWithContext(ctx, "GET", target.URL, nil)
	response, err := browser.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer response.Body.Close()
	if _, err = io.CopyN(io.Discard, response.Body, 4096); err != nil {
		t.Fatal(err)
	}
	active := wait(func(s Snapshot) bool { return s.Total == 1 && s.Items[0].Down >= 4096 })
	c := active.Items[0]
	if c.Inbound != "test-in" || c.Outbound != "test-out" || c.Type != "direct" || c.Up == 0 || c.DownRate == 0 {
		t.Fatal(c)
	}
	if err = client.CloseConnection(ctx, c.ID); err != nil {
		t.Fatal(err)
	}
	closed := wait(func(s Snapshot) bool { return s.Total == 0 && len(s.Items) > 0 && s.Items[0].End != 0 }).Items[0]
	report, err := m.Report("day", 0, "node", "test-out")
	if err != nil || report.Direct != (Bytes{closed.Up, closed.Down}) || report.Total != report.Direct {
		t.Fatal(err, report, closed)
	}
	t.Logf("真实内核关闭帧与统计一致: ↑%d ↓%d 字节", closed.Up, closed.Down)
}
