package httpapi

import (
	json "encoding/json/v2"
	"net/http"
	"net/http/httptest"
	"slices"
	"testing"

	moduleconfig "github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/host"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func TestDesktopHostScope(t *testing.T) {
	for _, target := range []platform.OS{platform.Windows, platform.Linux} {
		t.Run(string(target), func(t *testing.T) { testDesktopHostScope(t, target) })
	}
}

func testDesktopHostScope(t *testing.T, target platform.OS) {
	options := host.NewOptions(t.TempDir())
	options.Platform = target
	if _, err := host.ResolveConfig(options, "netproxy/auto_start"); err != nil {
		t.Fatal(err)
	}
	if _, err := host.ResolveConfig(options, "netproxy/wifi"); err != nil {
		t.Fatal(err)
	}
	for _, name := range []string{"inbound/ebpf", "inbound/backend"} {
		if _, err := host.ResolveConfig(options, name); (err == nil) != (target == platform.Linux) {
			t.Fatal(name, err)
		}
	}
	if _, err := host.ResolveConfig(options, "inbound/app"); err != nil {
		t.Fatal(err)
	}
	if _, err := host.ResolveConfig(options, "inbound/root_policy"); err == nil {
		t.Fatal("unexpected root_policy")
	}
	config := moduleconfig.DefaultModule().API
	server, err := New(options, config)
	if err != nil {
		t.Fatal(err)
	}
	defer server.stopEvents()
	_, response := resourceRequest(t, server, "GET", "/api/v1/info", "")
	var info struct {
		Capabilities struct {
			Backends  []string `json:"inbound_backends"`
			Fields    []string `json:"tun_fields"`
			Redirect  bool     `json:"tun_auto_redirect"`
			Apps      bool     `json:"app_proxy"`
			Processes bool     `json:"process_proxy"`
			Network   bool     `json:"network_matching"`
			Start     bool     `json:"auto_start"`
		} `json:"capabilities"`
	}
	if err := json.Unmarshal(response.Data, &info); err != nil {
		t.Fatal(err)
	}
	c := info.Capabilities
	if !slices.Contains(c.Fields, "address") || slices.Contains(c.Fields, "route_address_set") ||
		slices.Contains(c.Fields, "include_mac_address") || c.Redirect != (target == platform.Linux) ||
		slices.Contains(c.Fields, "auto_redirect") != c.Redirect {
		t.Fatal("受管 TUN 字段与平台不一致", c)
	}
	if !slices.Contains(c.Backends, "tun") || slices.Contains(c.Backends, "ebpf") != (target == platform.Linux) || c.Apps || !c.Processes || !c.Network || !c.Start {
		t.Fatal("桌面端能力声明与路由不一致", c)
	}
	for _, test := range []struct {
		path, origin string
		status       int
	}{
		{"/api/v1/info", "", http.StatusOK},
		{"/api/v1/info", "https://example.test", http.StatusOK},
		{"/api/v1/app-policy", "", http.StatusNotFound},
		{"/api/v1/desktop/apps", "", http.StatusOK},
	} {
		r := httptest.NewRequest("GET", "http://"+config.Listen+test.path, nil)
		r.Header.Set("Authorization", "Bearer "+config.Secret)
		if test.origin != "" {
			r.Header.Set("Origin", test.origin)
		}
		w := httptest.NewRecorder()
		server.ServeHTTP(w, r)
		if w.Code != test.status {
			t.Errorf("%s: status=%d want=%d", test.path, w.Code, test.status)
		}
	}
}

func TestPanelPreflight(t *testing.T) {
	const panel = "https://panel.example.org"
	server := resourceFixture(t)
	server.config.AllowOrigins = []string{panel}
	config := server.config
	for _, path := range []string{"/api/v1/info", "/api/v1/events"} {
		req := httptest.NewRequest("OPTIONS", "http://"+config.Listen+path, nil)
		req.Header.Set("Origin", panel)
		req.Header.Set("Access-Control-Request-Method", "GET")
		req.Header.Set("Access-Control-Request-Headers", "Authorization")
		req.Header.Set("Access-Control-Request-Private-Network", "true")
		w := httptest.NewRecorder()
		server.ServeHTTP(w, req)
		if w.Code != http.StatusNoContent || w.Header().Get("Access-Control-Allow-Origin") != panel || w.Header().Get("Access-Control-Allow-Private-Network") != "true" {
			t.Fatalf("%s: %d %v", path, w.Code, w.Header())
		}
	}
	req := httptest.NewRequest("GET", "http://"+config.Listen+"/api/v1/info", nil)
	req.Header.Set("Origin", panel)
	w := httptest.NewRecorder()
	server.ServeHTTP(w, req)
	if w.Code != http.StatusUnauthorized {
		t.Fatalf("面板不能绕过鉴权: %d", w.Code)
	}
	for origin, want := range map[string]int{panel: http.StatusOK, "https://example.test": http.StatusForbidden} {
		req := httptest.NewRequest("GET", "http://"+config.Listen+"/api/v1/info", nil)
		req.Header.Set("Authorization", "Bearer "+config.Secret)
		req.Header.Set("Origin", origin)
		w := httptest.NewRecorder()
		server.ServeHTTP(w, req)
		if w.Code != want {
			t.Errorf("%s: got %d", origin, w.Code)
		}
	}
}
