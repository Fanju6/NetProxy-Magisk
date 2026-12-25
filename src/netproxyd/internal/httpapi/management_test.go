package httpapi

import (
	"io"
	"net/http"
	"path/filepath"
	"strings"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
)

type releaseTransport struct {
	t       *testing.T
	path    string
	payload string
}

func (f *releaseTransport) RoundTrip(req *http.Request) (*http.Response, error) {
	if req.Header.Get("Authorization") != "" || req.URL.Host != "github.com" || req.URL.Scheme != "https" {
		f.t.Fatal("不能转发管理凭据或请求非官方源")
	}
	if req.URL.Path != f.path || req.URL.RawQuery != "" {
		f.t.Fatal("更新通道请求不匹配", req.URL)
	}
	return &http.Response{StatusCode: 200, Body: io.NopCloser(strings.NewReader(f.payload))}, nil
}

func TestPublicReleaseLookup(t *testing.T) {
	server := resourceFixture(t)
	defer server.stopEvents()
	previous := http.DefaultClient
	fixture := &releaseTransport{t, "/NetProxy-Project/NetProxy/releases/latest/download/update.json", `{"version":"v9.0.0","versionCode":1024,"zipUrl":"ignored"}`}
	http.DefaultClient = &http.Client{Transport: fixture}
	defer func() { http.DefaultClient = previous }()
	resourceAssertSuccess(t, server, "GET", "/api/v1/updates/latest", "", "update.latest", nil)
	resourceAssertSuccess(t, server, "GET", "/api/v1/updates/latest?channel=stable", "", "update.latest", nil)
	fixture.path = "/NetProxy-Project/NetProxy/releases/download/nightly/update.json"
	fixture.payload = `{"version":"Module v9.0.0-beta.1","versionCode":1025}`
	var data struct {
		Version string `json:"version"`
		Build   int64  `json:"version_code"`
	}
	resourceAssertSuccess(t, server, "GET", "/api/v1/updates/latest?channel=nightly", "", "update.latest", &data)
	if data.Version != "Module v9.0.0-beta.1" || data.Build != 1025 {
		t.Fatal(data)
	}
	for _, query := range []string{"channel=", "channel=beta", "channel=nightly&channel=stable", "url=file"} {
		if w, _ := resourceRequest(t, server, "GET", "/api/v1/updates/latest?"+query, ""); w.Code != 400 {
			t.Fatal(query, w.Code)
		}
	}
	fixture.payload = "{}"
	if w, _ := resourceRequest(t, server, "GET", "/api/v1/updates/latest?channel=nightly", ""); w.Code != 502 {
		t.Fatal(w.Code)
	}
}

func TestPublicResetConfigScopeAndRevision(t *testing.T) {
	server := resourceFixture(t)
	defer server.stopEvents()
	resourceWriteFile(t, filepath.Join(paths.New(server.options.InstallRoot).Defaults(), "config", "netproxy.json"), strings.Replace(resourceTestModule, "blacklist", "whitelist", 1))
	const wifi = "/api/v1/configs/netproxy%2Fwifi"
	var doc map[string]string
	resourceAssertSuccess(t, server, "GET", wifi, "", "config.read", &doc)
	body := resourceJSON(t, map[string]any{"revision": doc["revision"], "reset": true})
	for _, path := range []string{"/api/v1/configs/netproxy", "/api/v1/configs/netproxy%2Fauto_start"} {
		if w, _ := resourceRequest(t, server, "PUT", path, body); w.Code != 400 {
			t.Fatal(path, w.Code)
		}
	}
	for _, bad := range []string{`{"revision":"x","reset":false}`, `{"revision":"x","content":"{}","reset":true}`} {
		if w, _ := resourceRequest(t, server, "PUT", wifi, bad); w.Code != 400 {
			t.Fatal(w.Code)
		}
	}
	resourceAssertSuccess(t, server, "PUT", wifi, body, "config.apply", nil)
	if w, _ := resourceRequest(t, server, "PUT", wifi, body); w.Code != 409 {
		t.Fatal(w.Code)
	}
	resourceAssertSuccess(t, server, "GET", wifi, "", "config.read", &doc)
	if !strings.Contains(doc["content"], `"mode": "whitelist"`) {
		t.Fatal("未恢复预置值")
	}
}
