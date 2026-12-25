package main

import (
	"os"
	"path/filepath"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/host"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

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
