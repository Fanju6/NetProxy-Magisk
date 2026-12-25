package main

import (
	"os"
	"path/filepath"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/host"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func TestResetChecksDefaultPort(t *testing.T) {
	_, occupied, _, _ := apiHostConfig(t)
	if listener, err := reserveResetAddress(occupied, occupied); listener != nil || err != nil {
		t.Fatal("不应重复绑定自己的地址", err)
	}
	if listener, err := reserveResetAddress(config.DefaultModule().API, occupied); err == nil {
		listener.Close()
		t.Fatal("应拒绝使用被占用的默认端口")
	}
}

func TestResetHome(t *testing.T) {
	for _, target := range []platform.OS{platform.Android, platform.Windows, platform.Linux} {
		t.Run(string(target), func(t *testing.T) {
			l := installFixture(t)
			if target == platform.Windows {
				l.StateRoot = filepath.Join(l.Runtime(), "state")
			}
			m := host.FromLayout(l, target, "dev", "0")
			m.SingBoxPath = filepath.Join(t.TempDir(), "absent")
			discard := []string{filepath.Join(l.Catalog(), "private", "provider.json"), filepath.Join(l.SingBoxData(), "cache.db"),
				filepath.Join(l.Temp(), "test"), filepath.Join(l.Logs(), "old.log"), filepath.Join(l.AndroidIcons(), "app"),
				filepath.Join(l.ProgressDir(), "progress"), l.WiFiState(), paths.RuntimeConfig(l.Runtime())}
			for _, path := range append(discard, l.WorkerPID()) {
				if err := os.MkdirAll(filepath.Dir(path), 0700); err != nil {
					t.Fatal(err)
				}
				if err := os.WriteFile(path, []byte("old"), 0600); err != nil {
					t.Fatal(err)
				}
			}
			if err := os.WriteFile(l.HostConfig(), []byte(`{"auto_start":true,"api":{"listen":"0.0.0.0:9898","secret":"old"}}`), 0600); err != nil {
				t.Fatal(err)
			}
			if err := resetHome(t.Context(), l, m); err != nil {
				t.Fatal(err)
			}
			if err := checkInstallHome(l.Home); err != nil {
				t.Fatal(err)
			}
			got, err := config.LoadModule(l.HostConfig())
			if err != nil || got.AutoStart || !got.API.Equal(config.DefaultModule().API) {
				t.Fatal("未恢复服务端默认设置", err)
			}
			for _, path := range discard {
				if _, err := os.Lstat(path); !os.IsNotExist(err) {
					t.Fatal("未清理", path, err)
				}
			}
			for _, path := range []string{l.WorkerPID(), filepath.Join(l.Catalog(), "default", "provider.json")} {
				if _, err := os.Stat(path); err != nil {
					t.Fatal(err)
				}
			}
		})
	}
}

func TestRecoverInterruptedReset(t *testing.T) {
	l := installFixture(t)
	stage := filepath.Join(l.Home, ".reset")
	if err := os.Mkdir(stage, 0700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(l.HostConfig(), []byte("old"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := os.Rename(l.Config(), filepath.Join(stage, "config")); err != nil {
		t.Fatal(err)
	}
	if err := os.Mkdir(l.Config(), 0700); err != nil {
		t.Fatal(err)
	}
	if err := recoverReset(l); err != nil {
		t.Fatal(err)
	}
	if v, err := os.ReadFile(l.HostConfig()); err != nil || string(v) != "old" {
		t.Fatal("未还原原配置", err)
	}
	if err := checkInstallHome(l.Home); err != nil {
		t.Fatal(err)
	}
}
