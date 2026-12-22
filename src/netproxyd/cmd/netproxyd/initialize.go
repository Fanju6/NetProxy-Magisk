package main

import (
	"errors"
	"fmt"
	"os"
	"path/filepath"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/processlock"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/provider"
)

func prepareHome(layout paths.Layout, start bool) error {
	for _, dir := range []string{layout.InstallRoot, layout.Home, layout.StateRoot} {
		if !filepath.IsAbs(dir) || filepath.Dir(dir) == dir {
			return errors.New("无法确定程序、数据或状态目录")
		}
	}
	if layout.IsLive() && start {
		if err := activateHome(layout); err != nil {
			return err
		}
	}
	if err := os.Mkdir(layout.Home, 0700); err != nil && !os.IsExist(err) {
		return err
	}
	info, err := os.Lstat(layout.Home)
	if err != nil || !info.IsDir() || info.Mode()&(os.ModeSymlink|os.ModeIrregular) != 0 {
		return errors.New("数据目录不能是链接或普通文件")
	}
	return nil
}

// 仅在持有宿主锁时初始化。已存在的目录即使为空也代表用户自己的分组选择。
func initializeHome(layout paths.Layout, target platform.OS) error {
	if _, err := layout.EnsureTemp(); err != nil {
		return err
	}
	if err := os.MkdirAll(layout.SingBoxData(), 0700); err != nil {
		return err
	}
	if _, err := os.Lstat(layout.ConfigTransaction()); err == nil {
		// 交给事务恢复处理，不能用默认文件覆盖尚未回滚的配置。
		return nil
	} else if !os.IsNotExist(err) {
		return err
	}
	if err := seedCatalog(layout); err != nil {
		return err
	}
	for _, file := range []struct{ target, source string }{
		{layout.HostConfig(), "config/netproxy.json"},
		{layout.InboundConfig(), "inbound/" + string(target) + ".json"},
		{paths.SingBoxConfig(layout.SingBoxDir()), "config/singbox/config.json"},
	} {
		if info, err := os.Lstat(file.target); err == nil {
			if !info.Mode().IsRegular() {
				return fmt.Errorf("无效配置文件: %s", file.target)
			}
			continue
		} else if !errors.Is(err, os.ErrNotExist) {
			return err
		}
		content, err := os.ReadFile(filepath.Join(layout.Defaults(), file.source))
		if err != nil {
			return err
		}
		if target.Desktop() && file.source == "config/singbox/config.json" {
			content, err = desktopConfig(content)
			if err != nil {
				return err
			}
		}
		if err := provider.WriteAtomic(file.target, content, 0600); err != nil {
			return err
		}
	}
	return nil
}

func seedCatalog(layout paths.Layout) error {
	if info, err := os.Lstat(layout.Catalog()); err == nil {
		if !info.IsDir() {
			return errors.New("资源目录无效")
		}
		return nil
	} else if !os.IsNotExist(err) {
		return err
	}
	// 分组的两个文件必须一起出现，避免中断后留下半个默认分组。
	stage, err := os.MkdirTemp(layout.Data(), ".catalog-")
	if err != nil {
		return err
	}
	defer os.RemoveAll(stage)
	for _, name := range []string{"meta.json", "provider.json"} {
		data, err := os.ReadFile(filepath.Join(layout.Defaults(), "data", "catalog", "default", name))
		if err != nil {
			return err
		}
		if err := provider.WriteAtomic(filepath.Join(stage, "default", name), data, 0600); err != nil {
			return err
		}
	}
	return os.Rename(stage, layout.Catalog())
}

// 全新安装和重置使用候选目录。热切换与重启复用同一次提交。
func activateHome(layout paths.Layout) error {
	pending := filepath.Join(layout.InstallRoot, ".home")
	if _, err := os.Lstat(pending); os.IsNotExist(err) {
		return nil
	}
	guard, err := processlock.TryAcquire(layout.WorkerPID() + ".flock")
	if err != nil {
		return err
	}
	defer guard.Release()
	info, err := os.Lstat(pending)
	if os.IsNotExist(err) {
		return nil
	}
	if err != nil || !info.IsDir() {
		return errors.New("安装数据目录无效")
	}
	for _, name := range []string{"config/netproxy.json", "config/singbox/config.json", "config/singbox/inbound.json", "data/catalog"} {
		info, err := os.Lstat(filepath.Join(pending, name))
		if err != nil || (name == "data/catalog" && !info.IsDir()) || (name != "data/catalog" && !info.Mode().IsRegular()) {
			return fmt.Errorf("安装数据不完整: %s", name)
		}
	}
	var previous string
	if old, err := os.Lstat(layout.Home); err == nil {
		if !old.IsDir() {
			return errors.New("用户数据目录无效")
		}
		if _, err := os.Lstat(layout.ConfigTransaction()); !os.IsNotExist(err) {
			return errors.New("存在未完成的配置事务，拒绝替换用户目录")
		}
		previous, err = os.MkdirTemp(filepath.Dir(layout.Home), ".netproxy-backup-")
		if err != nil {
			return err
		}
		if err := os.Rename(layout.Home, filepath.Join(previous, "home")); err != nil {
			return err
		}
	} else if !os.IsNotExist(err) {
		return err
	}
	if err := os.Rename(pending, layout.Home); err != nil {
		if previous != "" {
			return errors.Join(err, os.Rename(filepath.Join(previous, "home"), layout.Home))
		}
		return err
	}
	return nil
}
