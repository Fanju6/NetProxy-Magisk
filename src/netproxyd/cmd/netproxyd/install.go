package main

import (
	"errors"
	"fmt"
	"os"
	"path/filepath"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/configschema"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

// 桌面首次安装由服务账户初始化数据，安装程序只检查已有目录。
func checkExistingHome(layout paths.Layout) error {
	exists, err := configschema.CheckExisting(layout)
	if err != nil || !exists {
		return err
	}
	return checkInstallFiles(layout.Home)
}

// Android 首装在模块暂存区生成默认数据，校验通过后才允许宿主激活。
func stageInstallHome(layout paths.Layout) error {
	candidate, err := buildInstallHome(layout, platform.Android, layout.InstallRoot)
	if err != nil {
		return err
	}
	defer os.RemoveAll(candidate)
	return os.Rename(candidate, installStagePath(layout))
}

func commitInstallStage(layout paths.Layout) error {
	pending := installStagePath(layout)
	if err := checkInstallHome(pending); err != nil {
		return err
	}
	return os.Rename(pending, filepath.Join(layout.InstallRoot, ".home"))
}

func checkInstallHome(pending string) error {
	if err := checkInstallFiles(pending); err != nil {
		return err
	}
	return configschema.Check(paths.New(pending))
}

func checkInstallFiles(pending string) error {
	info, err := os.Lstat(pending)
	if err != nil {
		return fmt.Errorf("安装候选目录不存在: %w", err)
	}
	if !info.IsDir() || info.Mode()&os.ModeSymlink != 0 {
		return errors.New("安装候选目录无效")
	}
	for _, name := range []string{"config/netproxy.json", "config/singbox/config.json", "config/singbox/inbound.json", "data/catalog"} {
		info, err := os.Lstat(filepath.Join(pending, name))
		if err != nil || (name == "data/catalog" && !info.IsDir()) || (name != "data/catalog" && !info.Mode().IsRegular()) {
			return fmt.Errorf("安装候选数据不完整: %s", name)
		}
	}
	return nil
}

func installStagePath(layout paths.Layout) string {
	return filepath.Join(layout.InstallRoot, ".home.pending")
}

func buildInstallHome(layout paths.Layout, target platform.OS, parent string) (string, error) {
	candidate, err := os.MkdirTemp(parent, ".home-stage-")
	if err != nil {
		return "", err
	}
	layout.Home = candidate
	layout.StateRoot = filepath.Join(candidate, "runtime", "state")
	if err := initializeHome(layout, target); err != nil {
		return "", errors.Join(err, os.RemoveAll(candidate))
	}
	return candidate, nil
}
