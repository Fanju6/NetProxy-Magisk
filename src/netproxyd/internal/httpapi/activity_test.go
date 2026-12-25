package httpapi

import (
	"context"
	"net/http"
	"net/http/httptest"
	"testing"

	moduleconfig "github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
)

func TestPublicUsage(t *testing.T) {
	s := resourceFixture(t)
	defer s.activity.Close()
	const path = "/api/v1/traffic/usage"
	var report struct {
		Enabled bool `json:"enabled"`
	}
	resourceAssertSuccess(t, s, "GET", path, "", "traffic.usage", &report)
	if !report.Enabled {
		t.Fatal("默认应开启流量记录")
	}
	resourceAssertSuccess(t, s, "GET", path+"?period=month&offset=1&dimension=domain&value=example.org", "", "traffic.usage", nil)
	resourceAssertSuccess(t, s, "DELETE", path, "", "traffic.cleared", nil)
	for _, query := range []string{"?offset=-1", "?period=year", "?dimension=app", "?value=bad", "?period=week&period=day"} {
		if w, _ := resourceRequest(t, s, "GET", path+query, ""); w.Code != 400 {
			t.Fatal(w.Code, query)
		}
	}
	if w, _ := resourceRequest(t, s, "PUT", path, `{"enabled":true}`); w.Code != http.StatusMethodNotAllowed {
		t.Fatal(w.Code)
	}
}

func TestTrafficStatisticsConfig(t *testing.T) {
	s := resourceFixture(t)
	defer s.activity.Close()
	const usage = "/api/v1/traffic/usage"
	const section = "/api/v1/configs/netproxy%2Ftraffic_statistics"
	check := func(server *Server, expected bool) {
		t.Helper()
		var report struct {
			Enabled *bool `json:"enabled"`
		}
		resourceAssertSuccess(t, server, "GET", usage, "", "traffic.usage", &report)
		cfg, err := moduleconfig.LoadModule(server.options.HostConfig)
		if err != nil || cfg.TrafficStatistics != expected || report.Enabled == nil || *report.Enabled != expected {
			t.Fatalf("统计配置与运行状态不一致，应为 %t: %v", expected, err)
		}
	}

	var original map[string]string
	resourceAssertSuccess(t, s, "GET", section, "", "config.read", &original)
	update := resourceJSON(t, map[string]string{"revision": original["revision"], "content": `{"traffic_statistics":false}`})
	resourceAssertSuccess(t, s, "POST", section+"/validate", update, "config.validate", nil)
	check(s, true)
	resourceAssertSuccess(t, s, "PUT", section, update, "config.apply", nil)
	resourceAssertSuccess(t, s, "DELETE", usage, "", "traffic.cleared", nil)
	check(s, false)
	if w, result := resourceRequest(t, s, "PUT", section, update); w.Code != http.StatusConflict || result.Code != "config.conflict" {
		t.Fatal("未拒绝过期的统计配置", w.Code, result.Code)
	}
	if err := s.activity.Close(); err != nil {
		t.Fatal(err)
	}
	restarted, err := New(s.options, s.config)
	if err != nil {
		t.Fatal(err)
	}
	defer restarted.activity.Close()
	check(restarted, false)
	var whole map[string]string
	resourceAssertSuccess(t, restarted, "GET", "/api/v1/configs/netproxy", "", "config.read", &whole)
	body := resourceJSON(t, map[string]string{"revision": whole["revision"], "content": resourceTestModule})
	resourceAssertSuccess(t, restarted, "PUT", "/api/v1/configs/netproxy", body, "config.apply", nil)
	check(restarted, true)
}

func TestPublicConnectionControl(t *testing.T) {
	s := resourceFixture(t)
	const path = "/api/v1/connections"
	if w, _ := resourceRequest(t, s, "DELETE", path+"/bad", ""); w.Code != 400 {
		t.Fatal(w.Code)
	}
	if w, _ := resourceRequest(t, s, "DELETE", path, ""); w.Code != 502 {
		t.Fatal(w.Code)
	}
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/daemon.StartedService/CloseAllConnections" && r.URL.Path != "/daemon.StartedService/CloseConnection" {
			t.Error(r.URL.Path)
		}
		w.Header().Set("grpc-status", "0")
		_, _ = w.Write(make([]byte, 5))
	}))
	defer server.Close()
	s.activity.Connect = func(context.Context) (*serviceapi.Client, error) { return serviceapi.New(server.URL, "") }
	resourceAssertSuccess(t, s, "DELETE", path+"/01234567-89ab-4cde-8abc-0123456789ab", "", "connections.closed", nil)
	resourceAssertSuccess(t, s, "DELETE", path, "", "connections.closed", nil)
}
