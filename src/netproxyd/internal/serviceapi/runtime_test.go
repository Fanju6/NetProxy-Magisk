package serviceapi

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestServiceConfig(t *testing.T) {
	path := filepath.Join(t.TempDir(), "config.json")
	load := func(entries string) (*Endpoint, error) {
		t.Helper()
		if err := os.WriteFile(path, []byte(`{"services":[`+entries+`]}`), 0600); err != nil {
			t.Fatal(err)
		}
		return Load(path)
	}
	const api = `{"type":"api","listen":"127.0.0.1","listen_port":3456,"secret":"private-marker"}`
	for addr, want := range map[string]string{"127.0.0.2": "127.0.0.2:3456", "0.0.0.0": "127.0.0.1:3456", "::": "[::1]:3456", "::1": "[::1]:3456"} {
		e, err := load(`{"type":"other"},` + strings.Replace(api, "127.0.0.1", addr, 1))
		if err != nil || e.address != want || e.secret != "private-marker" {
			t.Fatalf("listen %s: %v", addr, err)
		}
	}
	for i, invalid := range []string{"", api + "," + api, strings.Replace(api, "127.0.0.1", "192.0.2.1", 1), strings.Replace(api, "3456", "0", 1), strings.Replace(api, "3456", "65536", 1), strings.Replace(api, "private-marker", "", 1), strings.Replace(api, "{", `{"tls":{"enabled":true},`, 1)} {
		if _, err := load(invalid); err == nil || strings.Contains(err.Error(), "private-marker") {
			t.Fatalf("invalid case %d accepted or leaked credentials", i)
		}
	}
}
