package httpapi

import (
	json "encoding/json/v2"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"

	"github.com/Fanju6/NetProxy-Magisk/src/netproxyd/internal/apiconfig"
	"github.com/Fanju6/NetProxy-Magisk/src/netproxyd/internal/host"
	"github.com/Fanju6/NetProxy-Magisk/src/netproxyd/internal/platform"
)

func TestWindowsHostScope(t *testing.T) {
	options := host.NewOptions(t.TempDir())
	options.Platform = platform.Windows
	config := apiconfig.Config{Listen: apiconfig.DefaultListen, Secret: "windows-test-secret"}
	for _, invalid := range []apiconfig.Config{
		{Listen: "0.0.0.0:9090", Secret: config.Secret},
		{Listen: config.Listen},
		{Listen: config.Listen, Secret: apiconfig.DefaultSecret},
		{Listen: config.Listen, Secret: config.Secret, AllowOrigins: []string{"*"}},
	} {
		if _, err := New(options, invalid); err == nil {
			t.Fatal("Windows accepted an unsafe management listener")
		}
	}
	server, err := New(options, config)
	if err != nil {
		t.Fatal(err)
	}
	defer server.stopEvents()
	_, response := resourceRequest(t, server, "GET", "/api/v1/info", "")
	var info struct {
		Capabilities struct {
			Backends []string `json:"inbound_backends"`
			Apps     bool     `json:"app_proxy"`
			Network  bool     `json:"network_matching"`
			Start    bool     `json:"auto_start"`
		} `json:"capabilities"`
	}
	if err := json.Unmarshal(response.Data, &info); err != nil {
		t.Fatal(err)
	}
	c := info.Capabilities
	if len(c.Backends) != 1 || c.Backends[0] != "tun" || c.Apps || c.Network || !c.Start {
		t.Fatal("Windows 能力声明与路由不一致", c)
	}
	for _, test := range []struct {
		path, origin string
		status       int
	}{
		{"/api/v1/info", "", http.StatusOK},
		{"/api/v1/info", "https://example.test", http.StatusForbidden},
		{"/api/v1/app-policy", "", http.StatusNotFound},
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

func TestDesktopPanel(t *testing.T) {
	for _, target := range []platform.OS{platform.Windows, platform.Linux} {
		t.Run(string(target), func(t *testing.T) { testDesktopPanel(t, target) })
	}
}

func testDesktopPanel(t *testing.T, target platform.OS) {
	options := host.NewOptions(t.TempDir())
	options.Platform = target
	if _, err := host.ResolveConfig(options, "netproxy/auto_start"); err != nil {
		t.Fatal(err)
	}
	for _, name := range []string{"netproxy/wifi", "inbound/ebpf", "inbound/app", "inbound/root_policy"} {
		if _, err := host.ResolveConfig(options, name); err == nil {
			t.Fatal(name)
		}
	}
	config := apiconfig.Config{Listen: apiconfig.DefaultListen, Secret: "linux-test-secret", AllowOrigins: []string{"https://www.netproxy.store"}}
	for _, bad := range []apiconfig.Config{{Listen: config.Listen}, {Listen: config.Listen, Secret: apiconfig.DefaultSecret}, {Listen: "0.0.0.0:9090", Secret: config.Secret}} {
		if _, err := New(options, bad); err == nil {
			t.Fatal("桌面端不应接受公开管理接口")
		}
	}
	server, err := New(options, config)
	if err != nil {
		t.Fatal(err)
	}
	defer server.stopEvents()
	for _, path := range []string{"/api/v1/info", "/api/v1/events"} {
		req := httptest.NewRequest("OPTIONS", "http://"+config.Listen+path, nil)
		req.Header.Set("Origin", apiconfig.PanelOrigin)
		req.Header.Set("Access-Control-Request-Method", "GET")
		req.Header.Set("Access-Control-Request-Headers", "Authorization")
		req.Header.Set("Access-Control-Request-Private-Network", "true")
		w := httptest.NewRecorder()
		server.ServeHTTP(w, req)
		if w.Code != http.StatusNoContent || w.Header().Get("Access-Control-Allow-Origin") != apiconfig.PanelOrigin || w.Header().Get("Access-Control-Allow-Private-Network") != "true" {
			t.Fatalf("%s: %d %v", path, w.Code, w.Header())
		}
	}
	req := httptest.NewRequest("GET", "http://"+config.Listen+"/api/v1/info", nil)
	req.Header.Set("Origin", apiconfig.PanelOrigin)
	w := httptest.NewRecorder()
	server.ServeHTTP(w, req)
	if w.Code != http.StatusUnauthorized {
		t.Fatalf("面板不能绕过鉴权: %d", w.Code)
	}
	for origin, want := range map[string]int{"https://www.netproxy.store": http.StatusOK, "https://example.test": http.StatusForbidden} {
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

func TestDesktopPortConflictClearsOldConnection(t *testing.T) {
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()
	dir := t.TempDir()
	options := host.NewOptions(dir)
	options.Platform = platform.Windows
	options.WorkerPIDFile = filepath.Join(dir, "daemon.pid")
	path := filepath.Join(dir, "connection.json")
	if err := os.WriteFile(path, []byte("{}"), 0600); err != nil {
		t.Fatal(err)
	}
	server, err := New(options, apiconfig.Config{Listen: listener.Addr().String(), Secret: "desktop-test-secret"})
	if err != nil {
		t.Fatal(err)
	}
	defer server.stopEvents()
	if err := server.Serve(t.Context()); err == nil {
		t.Fatal("未报告端口冲突")
	}
	if _, err := os.Stat(path); !os.IsNotExist(err) {
		t.Fatal("仍在提供旧连接文件")
	}
}
