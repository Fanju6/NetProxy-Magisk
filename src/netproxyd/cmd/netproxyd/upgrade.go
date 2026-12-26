package main

import (
	"errors"
	"os"
	"path/filepath"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/provider"
)

// systemd 停服时会移除 /run/netproxy，交接文件必须位于持久目录的 runtime 下。
const shutdownState = "last-stop"
const upgradeStart = ".upgrade-start"

func saveShutdownState(layout paths.Layout, running bool) error {
	reason := "idle"
	if running {
		reason = "resume"
	}
	return provider.WriteAtomic(filepath.Join(layout.Runtime(), shutdownState), []byte(reason), 0600)
}

// 升级标记独立于停服记录：旧宿主可能没有生成记录，不能因此误用开机自启。
// 只在已有 Home 内创建空标记，避免安装器以 root 身份创建 Linux 服务的 runtime 目录。
func stageUpgradeStart(layout paths.Layout) error {
	root, err := os.OpenRoot(layout.Home)
	if errors.Is(err, os.ErrNotExist) {
		return nil
	}
	if err != nil {
		return err
	}
	defer root.Close()
	if err := root.Remove(upgradeStart); err != nil && !errors.Is(err, os.ErrNotExist) {
		return err
	}
	marker, err := root.OpenFile(upgradeStart, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0600)
	if err != nil {
		return err
	}
	return marker.Close()
}

// 持有宿主锁后消费一次。只恢复同一次开机内、最近停服且明确运行的代理。
func consumeUpgradeStart(layout paths.Layout, uptime time.Duration) string {
	marker := filepath.Join(layout.Home, upgradeStart)
	state := filepath.Join(layout.Runtime(), shutdownState)
	defer os.Remove(state)
	defer os.Remove(marker)
	recent := func(path string, size int64) bool {
		info, err := os.Lstat(path)
		if err != nil || !info.Mode().IsRegular() || info.Size() != size {
			return false
		}
		age := time.Since(info.ModTime())
		return age >= 0 && age < uptime && age <= 15*time.Minute
	}
	if !recent(marker, 0) {
		return "boot"
	}
	if recent(state, int64(len("resume"))) {
		if data, err := os.ReadFile(state); err == nil && string(data) == "resume" {
			return "resume"
		}
	}
	return "idle"
}
