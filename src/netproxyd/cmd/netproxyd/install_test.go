package main

import (
	"bytes"
	json "encoding/json/v2"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/host"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/httpapi"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func installFixture(t *testing.T) paths.Layout {
	t.Helper()
	layout := paths.New(filepath.Join(t.TempDir(), "home"))
	layout.StateRoot = filepath.Join(t.TempDir(), "state")
	layout.InstallRoot = filepath.Clean(filepath.Join("..", "..", ".."))
	if err := os.MkdirAll(layout.Home, 0700); err != nil {
		t.Fatal(err)
	}
	if err := initializeHome(layout, platform.Android); err != nil {
		t.Fatal(err)
	}
	return layout
}

func TestPreserveOnFirstInstallAndUpgrade(t *testing.T) {
	for _, target := range []platform.OS{platform.Android, platform.Windows, platform.Linux} {
		layout := paths.New(t.TempDir())
		layout.StateRoot = t.TempDir()
		layout.InstallRoot = filepath.Join("..", "..", "..")
		if err := installHome(layout, target, installPreserve); err != nil {
			t.Fatal(err)
		}
		if _, err := os.Stat(layout.Config()); !os.IsNotExist(err) {
			t.Fatal("preserve created configuration before first startup")
		}
		if err := initializeHome(layout, target); err != nil {
			t.Fatal(err)
		}
		verifyInstalledAPI(t, layout, target, "100")
		saved := []string{layout.HostConfig(), layout.InboundConfig(), filepath.Join(layout.Catalog(), "default", "provider.json"), layout.UsageDB()}
		if err := os.WriteFile(layout.UsageDB(), []byte("stats"), 0600); err != nil {
			t.Fatal(err)
		}
		before := make(map[string]string)
		for _, file := range saved {
			data, err := os.ReadFile(file)
			if err != nil {
				t.Fatal(err)
			}
			before[file] = string(data)
		}
		template, err := os.ReadFile(filepath.Join(layout.Defaults(), "config", "singbox", "config.json"))
		if err != nil {
			t.Fatal(err)
		}
		main := paths.SingBoxConfig(layout.SingBoxDir())
		if got, err := os.ReadFile(main); err != nil || !bytes.Equal(got, template) {
			t.Fatalf("%s 未原样使用主配置模板: %v", target, err)
		}
		custom := bytes.ReplaceAll(template, []byte(`"NETPROXY"`), []byte(`"custom-test-key"`))
		if err := os.WriteFile(main, custom, 0600); err != nil {
			t.Fatal(err)
		}
		if err := installHome(layout, target, installPreserve); err != nil {
			t.Fatal(err)
		}
		if err := initializeHome(layout, target); err != nil {
			t.Fatal(err)
		}
		if got, err := os.ReadFile(main); err != nil || !bytes.Equal(got, custom) {
			t.Fatalf("%s 保留升级改写了主配置: %v", target, err)
		}
		verifyInstalledAPI(t, layout, target, "101")
		for file, content := range before {
			if data, err := os.ReadFile(file); err != nil || string(data) != content {
				t.Fatalf("%s 升级改写了 %s: %v", target, file, err)
			}
		}
		if err := os.Remove(layout.InboundConfig()); err != nil || installHome(layout, target, installPreserve) == nil {
			t.Fatalf("%s 必需文件缺失时应拒绝覆盖: %v", target, err)
		}
		if err := os.RemoveAll(layout.Config()); err != nil {
			t.Fatal(err)
		}
		if err := initializeHome(layout, target); err == nil {
			t.Fatal("mistook an existing data directory for a new installation")
		}
	}
}

func verifyInstalledAPI(t *testing.T, layout paths.Layout, target platform.OS, build string) {
	t.Helper()
	api, err := config.LoadAPI(layout.HostConfig())
	if err != nil {
		t.Fatal(err)
	}
	options := host.FromLayout(layout, target, "test", build)
	options.Telemetry = nil
	server, err := httpapi.New(options, api)
	if err != nil {
		t.Fatal(err)
	}
	for path, expected := range map[string]map[string]any{
		"info":    {"version_code": build, "platform": string(target)},
		"service": {"state": "stopped", "configured_backend": "tun"},
	} {
		req := httptest.NewRequest("GET", "http://"+api.Listen+"/api/v1/"+path, nil)
		req.Header.Set("Authorization", "Bearer "+api.Secret)
		w := httptest.NewRecorder()
		server.ServeHTTP(w, req)
		var result struct {
			Data map[string]any `json:"data"`
		}
		if w.Code != 200 || json.Unmarshal(w.Body.Bytes(), &result) != nil {
			t.Fatalf("%s %s: HTTP %d", target, path, w.Code)
		}
		for key, want := range expected {
			if result.Data[key] != want {
				t.Fatalf("%s %s %s: got %v want %v", target, path, key, result.Data[key], want)
			}
		}
	}
}

func TestDesktopUpgradeStart(t *testing.T) {
	layout := installFixture(t)
	for running, want := range map[bool]string{true: "resume", false: "idle"} {
		if err := saveShutdownState(layout, running); err != nil {
			t.Fatal(err)
		}
		if err := stageUpgradeStart(layout); err != nil {
			t.Fatal(err)
		}
		if got := consumeUpgradeStart(layout, time.Hour); got != want {
			t.Fatalf("running=%v: got %s want %s", running, got, want)
		}
		if consumeUpgradeStart(layout, time.Hour) != "boot" {
			t.Fatal("升级交接被重复使用")
		}
	}
	for _, mode := range []string{"restart", "old-host", "reboot", "expired", "invalid"} {
		t.Run(mode, func(t *testing.T) {
			l := installFixture(t)
			if mode != "old-host" {
				if err := saveShutdownState(l, true); err != nil {
					t.Fatal(err)
				}
			}
			if mode != "restart" {
				if err := stageUpgradeStart(l); err != nil {
					t.Fatal(err)
				}
			}
			path := filepath.Join(l.Runtime(), upgradeStart)
			uptime := time.Hour
			switch mode {
			case "reboot":
				uptime = 0
			case "expired":
				then := time.Now().Add(-20 * time.Minute)
				if err := os.Chtimes(path, then, then); err != nil {
					t.Fatal(err)
				}
			case "invalid":
				if err := os.WriteFile(path, []byte("action"), 0600); err != nil {
					t.Fatal(err)
				}
			}
			if got := consumeUpgradeStart(l, uptime); got != "boot" {
				t.Fatal(got)
			}
		})
	}
}

func TestMissingSchemaRequiresExplicitReset(t *testing.T) {
	for _, mode := range []installMode{installNodes, installFresh} {
		layout := installFixture(t)
		if err := os.Remove(layout.ConfigSchema()); err != nil {
			t.Fatal(err)
		}
		if err := initializeHome(layout, platform.Android); err == nil {
			t.Fatal("started with unversioned data")
		}
		if installHome(layout, platform.Windows, installPreserve) == nil ||
			stageInstallHome(layout, platform.Android, installPreserve) == nil {
			t.Fatal("accepted unversioned data in preserve mode")
		}
		if _, err := os.Stat(layout.ConfigSchema()); !os.IsNotExist(err) {
			t.Fatal("silently replaced the missing marker")
		}
		if err := installHome(layout, platform.Android, mode); err != nil {
			t.Fatal(err)
		}
		if err := initializeHome(layout, platform.Android); err != nil {
			t.Fatal(err)
		}
	}
}

func TestInstallNodesResetsConfigAndKeepsCatalog(t *testing.T) {
	layout := installFixture(t)
	meta := filepath.Join(layout.Catalog(), "default", "meta.json")
	if err := os.WriteFile(meta, []byte(`{"name":"kept"}`), 0600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(layout.HostConfig(), []byte(`{"auto_start":true}`), 0600); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(filepath.Join(layout.Data(), "other"), 0700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(layout.Data(), "other", "discard"), []byte("x"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := installHome(layout, platform.Android, installNodes); err != nil {
		t.Fatal(err)
	}
	if content, err := os.ReadFile(meta); err != nil || string(content) != `{"name":"kept"}` {
		t.Fatalf("catalog was not preserved: %q, %v", content, err)
	}
	if _, err := os.Stat(filepath.Join(layout.Data(), "other")); !os.IsNotExist(err) {
		t.Fatal("non-catalog data survived node-only install")
	}
	if content, err := os.ReadFile(layout.HostConfig()); err != nil || string(content) == `{"auto_start":true}` {
		t.Fatal("old configuration survived reset")
	}
}

func TestInstallFreshReinitializesDataAndPreserveDoesNotChangeIt(t *testing.T) {
	layout := installFixture(t)
	if err := os.WriteFile(layout.HostConfig(), []byte("sentinel"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := installHome(layout, platform.Android, installPreserve); err != nil {
		t.Fatal(err)
	}
	if content, _ := os.ReadFile(layout.HostConfig()); string(content) != "sentinel" {
		t.Fatal("preserve changed the host configuration")
	}
	if err := installHome(layout, platform.Android, installFresh); err != nil {
		t.Fatal(err)
	}
	if content, err := os.ReadFile(layout.HostConfig()); err != nil || string(content) == "sentinel" {
		t.Fatal("fresh install kept the old configuration")
	}
	if _, err := os.Stat(filepath.Join(layout.Catalog(), "default", "provider.json")); err != nil {
		t.Fatal("fresh install did not seed the default catalog:", err)
	}
}

func TestInstallNodesRejectsCatalogSymlinksWithoutChangingHome(t *testing.T) {
	layout := installFixture(t)
	if err := os.RemoveAll(filepath.Join(layout.Catalog(), "default")); err != nil {
		t.Fatal(err)
	}
	if err := os.Symlink(t.TempDir(), filepath.Join(layout.Catalog(), "linked")); err != nil {
		t.Skip("symlink unavailable:", err)
	}
	if err := os.WriteFile(layout.HostConfig(), []byte("sentinel"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := installHome(layout, platform.Android, installNodes); err == nil {
		t.Fatal("accepted a catalog symlink")
	}
	if content, err := os.ReadFile(layout.HostConfig()); err != nil || string(content) != "sentinel" {
		t.Fatal("failed install modified existing data")
	}
}

func TestStageInstallPreservesLiveHomeUntilActivation(t *testing.T) {
	for _, mode := range []struct {
		name string
		mode installMode
	}{
		{name: "nodes", mode: installNodes},
		{name: "fresh", mode: installFresh},
	} {
		t.Run(mode.name, func(t *testing.T) {
			layout := installFixture(t)
			if err := os.WriteFile(layout.HostConfig(), []byte("sentinel"), 0600); err != nil {
				t.Fatal(err)
			}
			provider := filepath.Join(layout.Catalog(), "default", "provider.json")
			if err := os.WriteFile(provider, []byte("kept-node"), 0600); err != nil {
				t.Fatal(err)
			}
			layout.InstallRoot = filepath.Join(t.TempDir(), "module")
			if err := os.MkdirAll(layout.InstallRoot, 0700); err != nil {
				t.Fatal(err)
			}
			defaults := filepath.Join("..", "..", "..", "defaults")
			if err := os.MkdirAll(filepath.Join(layout.InstallRoot, "defaults"), 0700); err != nil {
				t.Fatal(err)
			}
			if err := os.CopyFS(filepath.Join(layout.InstallRoot, "defaults"), os.DirFS(defaults)); err != nil {
				t.Fatal(err)
			}
			if err := stageInstallHome(layout, platform.Android, mode.mode); err != nil {
				t.Fatal(err)
			}
			if _, err := os.Lstat(filepath.Join(layout.InstallRoot, ".home")); !os.IsNotExist(err) {
				t.Fatal("staging replaced the activation candidate before validation")
			}
			if content, _ := os.ReadFile(layout.HostConfig()); string(content) != "sentinel" {
				t.Fatal("staging changed live data before module switch")
			}
			if content, err := os.ReadFile(provider); err != nil || string(content) != "kept-node" {
				t.Fatal("staging changed live Catalog before module switch")
			}
			if err := commitInstallStage(layout); err != nil {
				t.Fatal(err)
			}
			if err := activateHome(layout); err != nil {
				t.Fatal(err)
			}
			if content, err := os.ReadFile(layout.HostConfig()); err != nil || string(content) == "sentinel" {
				t.Fatal("activation did not commit the selected configuration")
			}
			content, err := os.ReadFile(filepath.Join(layout.Catalog(), "default", "provider.json"))
			if err != nil {
				t.Fatal(err)
			}
			if mode.mode == installNodes && string(content) != "kept-node" {
				t.Fatal("activation did not preserve the Catalog")
			}
			if mode.mode == installFresh && string(content) == "kept-node" {
				t.Fatal("fresh activation unexpectedly preserved the Catalog")
			}
		})
	}
}
