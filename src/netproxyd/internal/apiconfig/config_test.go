package apiconfig

import (
	"os"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"testing"
)

func TestInitializeIsAtomicAndKeepsIdentity(t *testing.T) {
	path := filepath.Join(t.TempDir(), "config", "api.json")
	var tasks sync.WaitGroup
	results := make(chan Config, 16)
	for range 16 {
		tasks.Go(func() {
			config, err := Initialize(t.Context(), path)
			if err != nil {
				t.Error(err)
				return
			}
			results <- config
		})
	}
	tasks.Wait()
	close(results)
	var previous Config
	for config := range results {
		if previous.Secret != "" && !previous.Equal(config) {
			t.Fatal("并发初始化轮换了凭据")
		}
		if err := config.Validate(); err != nil {
			t.Fatal(err)
		}
		previous = config
	}
	if previous.Secret == "" {
		t.Fatal("没有生成凭据")
	}
	info, err := os.Stat(path)
	if err != nil {
		t.Fatal(err)
	}
	if runtime.GOOS != "windows" && info.Mode().Perm() != 0o600 {
		t.Fatal("凭据权限不是0600", info.Mode())
	}
	next, err := Initialize(t.Context(), filepath.Join(t.TempDir(), "api.json"))
	if err != nil || !next.Equal(previous) || next.Secret != "NETPROXY" || next.Listen != "127.0.0.1:9090" || next.AllowOrigins == nil || len(next.AllowOrigins) != 0 {
		t.Fatal("首次初始化未使用默认配置", err)
	}
}

func TestSecretIndependentOfNetworkSettings(t *testing.T) {
	c := Config{Listen: "0.0.0.0:9090", Secret: DefaultSecret, AllowOrigins: []string{"https://example.org"}}
	if err := c.Validate(); err != nil {
		t.Fatal(err)
	}
	for _, c := range []Config{
		{Listen: DefaultListen, Secret: "bad\nheader"},
		{Listen: DefaultListen, Secret: "short"},
	} {
		if c.Validate() == nil {
			t.Fatal("unsafe configuration accepted")
		}
	}
}

func TestInvalidConfigIsNeverReplaced(t *testing.T) {
	for _, content := range []string{`{"listen":"8.8.8.8:9090","secret":"` + strings.Repeat("a", 64) + `"}`,
		`{"listen":"127.0.0.1:9090"}`, `{"listen":"127.0.0.1:9090","secret":null}`, `{"listen":"127.0.0.1:9090","secret":"leak-marker","extra":true}`,
		`{"listen":"127.0.0.1:9090","listen":"127.0.0.1:9092","secret":"` + strings.Repeat("a", 64) + `"}`, "null", "[]"} {
		path := filepath.Join(t.TempDir(), "api.json")
		if err := os.WriteFile(path, []byte(content), 0o600); err != nil {
			t.Fatal(err)
		}
		_, err := Initialize(t.Context(), path)
		if err == nil || strings.Contains(err.Error(), "leak-marker") {
			t.Fatal("无效配置被接受或泄漏", err)
		}
		after, err := os.ReadFile(path)
		if err != nil || string(after) != content {
			t.Fatal("损坏凭据被覆盖", err)
		}
	}
}

func TestHTTPConfig(t *testing.T) {
	c := Config{Listen: "0.0.0.0:9090", Secret: strings.Repeat("a", 64), AllowOrigins: []string{"https://example.org"}}
	if c.Validate() != nil || c.LocalURL() != "http://127.0.0.1:9090" {
		t.Fatal("invalid LAN configuration")
	}
	for _, origin := range []string{"null", "https://x/path", "https://*.*.test", "https://user@example.org"} {
		c.AllowOrigins = []string{origin}
		if c.Validate() == nil {
			t.Fatal(origin)
		}
	}
}

func TestExplicitEmptySecret(t *testing.T) {
	path := filepath.Join(t.TempDir(), "api.json")
	if err := os.WriteFile(path, []byte(`{"listen":"127.0.0.1:9090","secret":"","allow_origins":["*","https://*.example.org"]}`), 0600); err != nil {
		t.Fatal(err)
	}
	if c, err := Load(path); err != nil || c.Secret != "" {
		t.Fatal("empty secret rejected", err)
	}
}
