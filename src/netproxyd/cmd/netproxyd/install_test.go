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
		if err := checkExistingHome(layout); err != nil {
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
		if err := checkExistingHome(layout); err != nil {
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
		if err := os.Remove(layout.InboundConfig()); err != nil || checkExistingHome(layout) == nil {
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
	for _, mode := range []string{"restart", "old-host", "reboot", "expired", "invalid", "stale-state"} {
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
			path := filepath.Join(l.Home, upgradeStart)
			want := "boot"
			uptime := time.Hour
			switch mode {
			case "reboot":
				uptime = 0
			case "expired":
				then := time.Now().Add(-20 * time.Minute)
				if err := os.Chtimes(path, then, then); err != nil {
					t.Fatal(err)
				}
			case "old-host":
				want = "idle"
			case "invalid", "stale-state":
				want = "idle"
				path = filepath.Join(l.Runtime(), shutdownState)
				if mode == "stale-state" {
					then := time.Now().Add(-20 * time.Minute)
					if err := os.Chtimes(path, then, then); err != nil {
						t.Fatal(err)
					}
					break
				}
				if err := os.WriteFile(path, []byte("action"), 0600); err != nil {
					t.Fatal(err)
				}
			}
			if got := consumeUpgradeStart(l, uptime); got != want {
				t.Fatal(got)
			}
		})
	}
}

func TestMissingSchemaRequiresExplicitReset(t *testing.T) {
	layout := installFixture(t)
	if err := os.Remove(layout.ConfigSchema()); err != nil {
		t.Fatal(err)
	}
	if initializeHome(layout, platform.Android) == nil || checkExistingHome(layout) == nil || checkInstallHome(layout.Home) == nil {
		t.Fatal("accepted unversioned data")
	}
	if _, err := os.Stat(layout.ConfigSchema()); !os.IsNotExist(err) {
		t.Fatal("silently replaced the missing marker")
	}
}

func TestInstallRejectsCatalogSymlink(t *testing.T) {
	layout := installFixture(t)
	if err := os.Rename(layout.Catalog(), layout.Catalog()+".old"); err != nil {
		t.Fatal(err)
	}
	if err := os.Symlink(layout.Catalog()+".old", layout.Catalog()); err != nil {
		t.Skip("symlink unavailable:", err)
	}
	if checkExistingHome(layout) == nil || checkInstallHome(layout.Home) == nil {
		t.Fatal("accepted a catalog symlink")
	}
}

func TestStageInstallPreservesLiveHomeUntilActivation(t *testing.T) {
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
	if err := stageInstallHome(layout); err != nil {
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
	if string(content) == "kept-node" {
		t.Fatal("fresh activation unexpectedly preserved the Catalog")
	}
}
