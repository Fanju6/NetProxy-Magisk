package main

import (
	"os"
	"path/filepath"
	"testing"

	moduleconfig "github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func TestFirstRunAndDeletedDefault(t *testing.T) {
	l := paths.New(t.TempDir())
	l.InstallRoot = filepath.Join("..", "..", "..")
	if err := initializeHome(l, platform.Android); err != nil {
		t.Fatal(err)
	}
	for _, f := range []string{l.HostConfig(), l.InboundConfig(), paths.SingBoxConfig(l.SingBoxDir()), l.ConfigSchema(), filepath.Join(l.Catalog(), "default", "meta.json"), filepath.Join(l.Catalog(), "default", "provider.json")} {
		if _, err := os.Stat(f); err != nil {
			t.Fatal(err)
		}
	}
	module, err := moduleconfig.LoadModule(l.HostConfig())
	if err != nil || module.API.Listen != moduleconfig.DefaultAPIListen || module.API.Secret != moduleconfig.DefaultAPISecret {
		t.Fatalf("默认 API 未随宿主配置初始化: %+v %v", module.API, err)
	}
	if err := os.RemoveAll(filepath.Join(l.Catalog(), "default")); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(l.HostConfig(), []byte("custom"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := initializeHome(l, platform.Android); err != nil {
		t.Fatal(err)
	}
	if entries, err := os.ReadDir(l.Catalog()); err != nil || len(entries) != 0 {
		t.Fatal("重建了已删除的分组", err)
	}
	if data, err := os.ReadFile(l.HostConfig()); err != nil || string(data) != "custom" {
		t.Fatal("覆盖了用户配置", err)
	}
}

func TestActivateOnlyCompleteHome(t *testing.T) {
	root := t.TempDir()
	l := paths.New(filepath.Join(root, "user"))
	l.StateRoot = filepath.Join(root, "state")
	l.InstallRoot = filepath.Join(root, "program")
	candidate := paths.New(filepath.Join(l.InstallRoot, ".home"))
	candidate.InstallRoot = filepath.Join("..", "..", "..")
	if err := os.MkdirAll(candidate.Home, 0700); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(l.ConfigTransaction(), 0700); err != nil {
		t.Fatal(err)
	}
	if activateHome(l) == nil {
		t.Fatal("接受了不完整的候选数据")
	}
	if err := initializeHome(candidate, platform.Android); err != nil {
		t.Fatal(err)
	}
	if activateHome(l) == nil {
		t.Fatal("覆盖了未完成的事务")
	}
	if err := os.Remove(l.ConfigTransaction()); err != nil {
		t.Fatal(err)
	}
	if err := activateHome(l); err != nil {
		t.Fatal(err)
	}
	if err := activateHome(l); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(l.InboundConfig()); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(candidate.Home); !os.IsNotExist(err) {
		t.Fatal("候选数据未提交")
	}
	if backup, _ := filepath.Glob(filepath.Join(root, ".netproxy-backup-*", "home", "data")); len(backup) != 1 {
		t.Fatal("未保留原目录")
	}
}
