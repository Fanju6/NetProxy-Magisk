package main

import (
	"context"
	"errors"
	"fmt"
	"net"
	"os"
	"path/filepath"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/host"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
)

// 自定义端口改回默认值时，先确保新地址可以监听，再执行不可逆的清除。
func reserveResetAddress(current, defaults config.APIConfig) (net.Listener, error) {
	if current.LocalURL() == defaults.LocalURL() {
		return nil, nil
	}
	listener, err := net.Listen("tcp4", defaults.Listen)
	if err != nil {
		return nil, fmt.Errorf("默认管理 API 地址 %s 不可用，未清除数据: %w", defaults.Listen, err)
	}
	return listener, nil
}

// 不替换 Home 本身：Windows 的宿主锁在 runtime/state，Linux 服务也无需写入父目录。
func resetDirs(layout paths.Layout) []string {
	return []string{layout.Config(), layout.Data(), layout.Temp(), layout.Logs(), filepath.Join(layout.Home, "cache")}
}

func resetHome(ctx context.Context, layout paths.Layout, m host.Options) (err error) {
	if err := recoverReset(layout); err != nil {
		return err
	}
	stage := filepath.Join(layout.Home, ".reset")
	if err := os.Mkdir(stage, 0700); err != nil {
		return err
	}
	var release func()
	defer func() {
		err = errors.Join(err, recoverReset(layout))
		if release != nil {
			release()
		}
	}()
	candidate, err := buildInstallHome(layout, m.Platform, installFresh, stage, "new-")
	if err != nil {
		return err
	}
	if err := checkInstallHome(candidate); err != nil {
		return err
	}
	if err := os.Mkdir(filepath.Join(candidate, "logs"), 0700); err != nil {
		return err
	}
	if err := ctx.Err(); err != nil {
		return err
	}
	release, err = host.StopForReset(ctx, m)
	if err != nil {
		return err
	}
	for _, dir := range resetDirs(layout) {
		name := filepath.Base(dir)
		if err := os.Rename(dir, filepath.Join(stage, name)); err != nil && !os.IsNotExist(err) {
			return err
		}
		if name != "cache" {
			if err := os.Rename(filepath.Join(candidate, name), dir); err != nil {
				return err
			}
		}
	}
	return os.Rename(stage, filepath.Join(layout.Home, ".reset-done"))
}

// 提交前中断则逐项还原；提交后只继续清理，不恢复已清除的用户数据。
func recoverReset(layout paths.Layout) error {
	done := filepath.Join(layout.Home, ".reset-done")
	if _, err := os.Lstat(done); err == nil {
		for _, path := range []string{layout.ProgressDir(), layout.WiFiState(), paths.RuntimeConfig(layout.Runtime()), done} {
			if err := os.RemoveAll(path); err != nil {
				return fmt.Errorf("已恢复默认配置，但旧数据清理未完成: %w", err)
			}
		}
	} else if !os.IsNotExist(err) {
		return err
	}
	stage := filepath.Join(layout.Home, ".reset")
	info, err := os.Lstat(stage)
	if os.IsNotExist(err) {
		return nil
	}
	if err != nil || !info.IsDir() {
		return errors.New("无效的重置目录")
	}
	for _, dir := range resetDirs(layout) {
		old := filepath.Join(stage, filepath.Base(dir))
		if _, err := os.Lstat(old); os.IsNotExist(err) {
			continue
		} else if err != nil {
			return err
		}
		if err := os.RemoveAll(dir); err != nil {
			return err
		}
		if err := os.Rename(old, dir); err != nil {
			return err
		}
	}
	return os.RemoveAll(stage)
}
