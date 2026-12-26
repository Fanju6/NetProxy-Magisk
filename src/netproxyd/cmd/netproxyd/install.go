package main

import (
	"errors"
	"fmt"
	"io/fs"
	"os"
	"path/filepath"
	"strings"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/configschema"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/processlock"
)

type installMode uint8

const (
	installPreserve installMode = iota
	installNodes
	installFresh
)

func installHome(layout paths.Layout, target platform.OS, mode installMode) error {
	if mode == installPreserve {
		exists, err := configschema.CheckExisting(layout)
		if err != nil || !exists {
			return err
		}
		return checkInstallFiles(layout.Home)
	}
	// 安装会替换整个 Home，锁必须放在 Home 外，否则 Windows 无法重命名锁文件所在目录。
	lock, err := processlock.TryAcquire(layout.Home + ".install.flock")
	if err != nil {
		return fmt.Errorf("NetProxy 后台仍在运行，无法更改安装数据: %w", err)
	}
	defer lock.Release()
	if info, err := os.Lstat(layout.Home); err == nil {
		if !info.IsDir() || info.Mode()&os.ModeSymlink != 0 {
			return errors.New("用户数据目录无效")
		}
		if err := setInstallOwner(layout.Home, target); err != nil {
			return fmt.Errorf("修复现有数据目录权限失败: %w", err)
		}
	} else if !errors.Is(err, os.ErrNotExist) {
		return err
	}
	parent := filepath.Dir(layout.Home)
	if err := os.MkdirAll(parent, 0700); err != nil {
		return fmt.Errorf("准备安装目录失败: %w", err)
	}
	if err := prepareInstallHome(layout, target, mode, parent, ".netproxy-install-", layout.Home); err != nil {
		return fmt.Errorf("替换安装数据失败: %w", err)
	}
	return nil
}

func stageInstallHome(layout paths.Layout, target platform.OS, mode installMode) error {
	pending := installStagePath(layout)
	if mode == installPreserve {
		if _, err := os.Lstat(pending); err == nil {
			return errors.New("保留安装模式下不应存在候选数据")
		} else if !errors.Is(err, os.ErrNotExist) {
			return err
		}
		return checkInstallHome(layout.Home)
	}
	if mode != installFresh {
		if _, err := os.Lstat(layout.ConfigTransaction()); err == nil {
			return errors.New("存在未完成的配置事务，无法重置配置")
		} else if !errors.Is(err, os.ErrNotExist) {
			return err
		}
	}
	return prepareInstallHome(layout, target, mode, layout.InstallRoot, ".home-stage-", pending)
}

func prepareInstallHome(layout paths.Layout, target platform.OS, mode installMode, parent, prefix, destination string) error {
	candidate, err := buildInstallHome(layout, target, mode, parent, prefix)
	if err != nil {
		return fmt.Errorf("构建安装候选目录失败: %w", err)
	}
	defer os.RemoveAll(candidate)
	if err := setInstallOwner(candidate, target); err != nil {
		return fmt.Errorf("设置候选目录权限失败: %w", err)
	}
	if err := replaceHome(destination, candidate); err != nil {
		return fmt.Errorf("提交安装候选目录失败: %w", err)
	}
	return nil
}

func commitInstallStage(layout paths.Layout) error {
	pending := installStagePath(layout)
	if err := checkInstallHome(pending); err != nil {
		return err
	}
	return replaceHome(filepath.Join(layout.InstallRoot, ".home"), pending)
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

func buildInstallHome(layout paths.Layout, target platform.OS, mode installMode, parent, prefix string) (string, error) {
	candidate, err := os.MkdirTemp(parent, prefix)
	if err != nil {
		return "", err
	}
	cleanup := func(err error) (string, error) {
		return "", errors.Join(err, os.RemoveAll(candidate))
	}
	next := layout
	next.Home = candidate
	next.StateRoot = filepath.Join(candidate, "runtime", "state")
	if err := initializeHome(next, target); err != nil {
		return cleanup(fmt.Errorf("初始化默认数据失败: %w", err))
	}
	if mode == installNodes {
		catalog := filepath.Join(layout.Catalog())
		info, err := os.Lstat(catalog)
		if err != nil {
			return cleanup(fmt.Errorf("无法保留节点与订阅: %w", err))
		}
		if !info.IsDir() || info.Mode()&os.ModeSymlink != 0 {
			return cleanup(errors.New("节点与订阅目录无效"))
		}
		if err := os.RemoveAll(next.Catalog()); err != nil {
			return cleanup(err)
		}
		if err := copyCatalog(catalog, next.Catalog()); err != nil {
			return cleanup(fmt.Errorf("复制节点与订阅失败: %w", err))
		}
		logs := layout.Logs()
		if info, err := os.Lstat(logs); err == nil {
			if !info.IsDir() || info.Mode()&os.ModeSymlink != 0 {
				return cleanup(errors.New("日志目录无效"))
			}
			if err := copyTree(logs, next.Logs()); err != nil {
				return cleanup(fmt.Errorf("复制日志失败: %w", err))
			}
		} else if !errors.Is(err, os.ErrNotExist) {
			return cleanup(err)
		}
	}
	return candidate, nil
}

func copyCatalog(source, destination string) error {
	entries, err := os.ReadDir(source)
	if err != nil {
		return err
	}
	if err := os.MkdirAll(destination, 0700); err != nil {
		return err
	}
	for _, entry := range entries {
		if entry.Name() == "staging" {
			staged, err := os.ReadDir(filepath.Join(source, entry.Name()))
			if err != nil {
				return err
			}
			for _, item := range staged {
				if strings.HasPrefix(item.Name(), "catalog-") && item.IsDir() {
					return errors.New("资源更新事务尚未完成，无法重置配置")
				}
			}
			continue
		}
		if !entry.IsDir() || entry.Type()&os.ModeSymlink != 0 {
			return fmt.Errorf("资源分组无效: %s", entry.Name())
		}
		group := filepath.Join(source, entry.Name())
		for _, name := range []string{"meta.json", "provider.json"} {
			info, err := os.Lstat(filepath.Join(group, name))
			if err != nil || !info.Mode().IsRegular() {
				return fmt.Errorf("资源分组不完整: %s", entry.Name())
			}
		}
		if err := copyTree(group, filepath.Join(destination, entry.Name())); err != nil {
			return err
		}
	}
	return nil
}

func copyTree(source, destination string) error {
	return filepath.WalkDir(source, func(path string, entry fs.DirEntry, walkErr error) error {
		if walkErr != nil {
			return walkErr
		}
		info, err := entry.Info()
		if err != nil {
			return err
		}
		if info.Mode()&os.ModeSymlink != 0 || !info.IsDir() && !info.Mode().IsRegular() {
			return fmt.Errorf("拒绝复制非普通文件: %s", path)
		}
		relative, err := filepath.Rel(source, path)
		if err != nil {
			return err
		}
		target := filepath.Join(destination, relative)
		if info.IsDir() {
			return os.MkdirAll(target, 0700)
		}
		content, err := os.ReadFile(path)
		if err != nil {
			return err
		}
		return os.WriteFile(target, content, info.Mode().Perm()&0600)
	})
}

func replaceHome(home, candidate string) error {
	backup := home + ".install-backup"
	if _, err := os.Lstat(backup); err == nil {
		return errors.New("发现未清理的安装备份，拒绝覆盖")
	} else if !errors.Is(err, os.ErrNotExist) {
		return err
	}
	hadHome := false
	if info, err := os.Lstat(home); err == nil {
		if !info.IsDir() || info.Mode()&os.ModeSymlink != 0 {
			return errors.New("用户数据目录无效")
		}
		if err := os.Rename(home, backup); err != nil {
			return fmt.Errorf("移动旧数据目录失败: %w", err)
		}
		hadHome = true
	} else if !errors.Is(err, os.ErrNotExist) {
		return err
	}
	if err := os.Rename(candidate, home); err != nil {
		if hadHome {
			return errors.Join(fmt.Errorf("移动新数据目录失败: %w", err), fmt.Errorf("恢复旧数据目录失败: %w", os.Rename(backup, home)))
		}
		return fmt.Errorf("移动新数据目录失败: %w", err)
	}
	if hadHome {
		if err := os.RemoveAll(backup); err != nil {
			return fmt.Errorf("清理旧数据备份失败: %w", err)
		}
	}
	return nil
}
