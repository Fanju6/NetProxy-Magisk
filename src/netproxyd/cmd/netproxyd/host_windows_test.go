package main

import (
	json "encoding/json/v2"
	"os"
	"path/filepath"
	"reflect"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/host"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func TestWindowsMainConfigKeepsNativeInbounds(t *testing.T) {
	stock, err := os.ReadFile(filepath.Join("..", "..", "..", "defaults", "config", "singbox", "config.json"))
	if err != nil {
		t.Fatal(err)
	}
	generated, err := host.DesktopMainConfig(stock, "windows-test-secret")
	if err != nil {
		t.Fatal(err)
	}
	var before, after map[string]any
	if err := json.Unmarshal(stock, &before); err != nil {
		t.Fatal(err)
	}
	if err := json.Unmarshal(generated, &after); err != nil {
		t.Fatal(err)
	}
	for _, section := range []string{"inbounds", "outbounds", "route", "dns"} {
		if !reflect.DeepEqual(before[section], after[section]) {
			t.Fatalf("Windows changed native section %s", section)
		}
	}
	experimental := after["experimental"].(map[string]any)
	if cache := experimental["cache_file"].(map[string]any); cache["path"] != "../../data/singbox/cache.db" {
		t.Fatal("cache_file did not use the Windows data directory")
	}
}

func TestWindowsBundle(t *testing.T) {
	bundle := os.Getenv("NETPROXY_TEST_WINDOWS_BUNDLE")
	if bundle == "" {
		t.Skip("仅在 Windows 打包时使用实际内核验证")
	}
	t.Setenv("ProgramData", t.TempDir())
	layout := paths.Default()
	layout.InstallRoot = bundle
	if err := prepareHome(layout, true); err != nil {
		t.Fatal(err)
	}
	options := host.FromLayout(layout, platform.Windows, version, build)
	if err := initializeHome(layout, platform.Windows); err != nil {
		t.Fatal(err)
	}
	if err := host.CheckService(t.Context(), options); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(layout.SingBox()); err != nil {
		t.Fatal(err)
	}
}

func TestUpgradeUsesProgramDirectory(t *testing.T) {
	layout := paths.New(t.TempDir())
	layout.InstallRoot = t.TempDir()
	options := host.FromLayout(layout, platform.Windows, "v9.0.0-test", "42")
	if options.Version != "v9.0.0-test" || options.Build != "42" || options.SingBoxPath != filepath.Join(layout.InstallRoot, "bin", "sing-box.exe") {
		t.Fatal("版本或程序目录不正确")
	}
}
