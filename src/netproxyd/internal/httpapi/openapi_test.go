package httpapi

import (
	"bufio"
	"context"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"net/http"
	"os"
	"strconv"
	"strings"
	"testing"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/contract"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func TestPublicContract(t *testing.T) {
	content, err := os.ReadFile("../../../../docs/public/openapi.json")
	if err != nil {
		t.Fatal(err)
	}
	var spec struct {
		Paths  map[string]map[string]jsontext.Value `json:"paths"`
		Errors map[string][]string                  `json:"x-error-codes"`
	}
	if err := json.Unmarshal(content, &spec); err != nil {
		t.Fatal(err)
	}
	f := resourceFixture(t)
	registered := make(map[string]bool)
	for _, target := range []platform.OS{platform.Android, platform.Windows, platform.Linux} {
		f.options.Platform = target
		s, err := newServer(f.options, f.config, func(pattern string) {
			if registered[pattern] {
				return
			}
			registered[pattern] = true
			method, path, found := strings.Cut(pattern, " /api/v1")
			if !found || spec.Paths[path][strings.ToLower(method)] == nil {
				t.Errorf("missing operation %s", pattern)
			}
			delete(spec.Paths[path], strings.ToLower(method))
		})
		if err != nil {
			t.Fatal(err)
		}
		s.stopEvents()
	}
	for path, methods := range spec.Paths {
		for method := range methods {
			t.Errorf("unregistered %s %s", method, path)
		}
	}
	for status, codes := range spec.Errors {
		for _, code := range codes {
			if strings.HasPrefix(code, "command.") || strings.HasPrefix(code, "usage.") {
				t.Fatal(code)
			}
			switch status {
			case "408", "409", "502", "504", "422":
				if got := failureStatus(code, &contract.Error{Code: code}); http.StatusText(got) == "" || status != strconv.Itoa(got) {
					t.Errorf("%s: HTTP %d want %s", code, got, status)
				}
			}
		}
	}
}

func TestPublicSSE(t *testing.T) {
	s, cancel, done := serveFixture(t)
	defer func() {
		cancel()
		if err := <-done; err != nil {
			t.Error(err)
		}
	}()
	for _, topics := range []string{"status,traffic", "traffic", "status", "groups", "subscriptions", "connections"} {
		t.Run(topics, func(t *testing.T) {
			ctx, stop := context.WithTimeout(t.Context(), 5*time.Second)
			defer stop()
			req, err := http.NewRequestWithContext(ctx, "GET", s.config.LocalURL()+"/api/v1/events?topics="+topics, nil)
			if err != nil {
				t.Fatal(err)
			}
			req.Header.Set("Authorization", "Bearer "+s.config.Secret)
			client := http.Client{Transport: &http.Transport{}}
			defer client.CloseIdleConnections()
			resp, err := client.Do(req)
			if err != nil {
				t.Fatal(err)
			}
			defer resp.Body.Close()
			if resp.StatusCode != 200 || !strings.HasPrefix(resp.Header.Get("Content-Type"), "text/event-stream") {
				t.Fatal(resp.Status)
			}
			pending := map[string]bool{}
			for _, topic := range strings.Split(topics, ",") {
				pending[topic] = true
			}
			scan := bufio.NewScanner(resp.Body)
			remaining := len(pending)
			var name string
			for scan.Scan() {
				line := scan.Text()
				if v, ok := strings.CutPrefix(line, "event: "); ok {
					name = v
				}
				if v, ok := strings.CutPrefix(line, "data: "); ok {
					if _, ok := pending[name]; !ok {
						t.Fatalf("unexpected event %s", name)
					}
					var result contract.Result
					if json.Unmarshal([]byte(v), &result) != nil || !result.OK {
						t.Fatalf("invalid %s event: %s", name, result.Code)
					}
					recordExchange(t, "GET /api/v1/events", nil, 200, name, "", []byte(v))
					if pending[name] {
						remaining--
						pending[name] = false
					}
					if remaining == 0 {
						return
					}
				}
			}
			t.Fatalf("missing events %v (%v)", pending, scan.Err())
		})
	}
}

// Only synthetic fixture responses are passed to the documentation validator.
func recordExchange(t *testing.T, pattern string, query map[string][]string, status int, event, body string, response []byte) {
	t.Helper()
	dir := os.Getenv("NETPROXY_CONTRACT_DIR")
	if dir == "" || !strings.Contains(pattern, " /api/v1/") || strings.Contains(pattern, "resource-test-") {
		return
	}
	file, err := os.CreateTemp(dir, "exchange-*.json")
	if err != nil {
		t.Fatal(err)
	}
	defer file.Close()
	sample := map[string]any{"pattern": pattern, "query": query, "status": status, "event": event, "response": jsontext.Value(response)}
	if status < 300 && body != "" {
		sample["body"] = jsontext.Value(body)
	}
	if err := json.MarshalWrite(file, sample); err != nil {
		t.Fatal(err)
	}
}

func TestPublicDesktopApps(t *testing.T) {
	f := resourceFixture(t)
	options := f.options
	options.Platform = platform.Windows
	s, err := New(options, f.config)
	if err != nil {
		t.Fatal(err)
	}
	defer s.stopEvents()
	s.processes = func(context.Context) ([]desktopApp, error) {
		return []desktopApp{{Identifier: "browser.exe", Label: "Browser"}}, nil
	}
	_, response := resourceRequest(t, s, "GET", "/api/v1/apps", "")
	var listing struct {
		Users []struct {
			Apps []desktopApp `json:"apps"`
		} `json:"users"`
	}
	if json.Unmarshal(response.Data, &listing) != nil || len(listing.Users) != 1 || len(listing.Users[0].Apps) != 1 || listing.Users[0].Apps[0] != (desktopApp{Identifier: "browser.exe", Label: "Browser"}) {
		t.Fatal(string(response.Data))
	}
	if w, _ := resourceRequest(t, s, "GET", "/api/v1/apps?smart=true", ""); w.Code != 400 {
		t.Fatal(w.Code)
	}
}

func TestPublicExamples(t *testing.T) {
	s := resourceFixture(t)
	for _, path := range []string{"info", "service", "catalog/groups", "policy-groups?source=config", "nodes", "configs", "configs/netproxy%2Fauto_start", "mode", "app-policy", "logs"} {
		w, result := resourceRequest(t, s, "GET", "/api/v1/"+path, "")
		if !result.OK {
			t.Errorf("%s: %d %s", path, w.Code, result.Code)
		}
	}
	for _, path := range []string{"nodes/get", "catalog", "subscriptions", "config?target=inbound", "network/wifi-list"} {
		w, _ := resourceRequest(t, s, "GET", "/api/v1/"+path, "")
		if w.Code != 404 {
			t.Error(path, w.Code)
		}
	}
}
