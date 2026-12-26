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
const upgradeStart = "upgrade-start"

func saveShutdownState(layout paths.Layout, running bool) error {
	reason := "idle"
	if running {
		reason = "resume"
	}
	return provider.WriteAtomic(filepath.Join(layout.Runtime(), shutdownState), []byte(reason), 0600)
}

// 只有安装器确认覆盖升级才提交交接。旧版宿主没有记录时仍按开机策略处理。
func stageUpgradeStart(layout paths.Layout) error {
	root, err := os.OpenRoot(layout.Home)
	if errors.Is(err, os.ErrNotExist) {
		return nil
	}
	if err != nil {
		return err
	}
	defer root.Close()
	err = root.Rename("runtime/"+shutdownState, "runtime/"+upgradeStart)
	if errors.Is(err, os.ErrNotExist) {
		return nil
	}
	return err
}

// 持有宿主锁后消费一次。普通重启、升级中断后跨开机或长期未启用的服务不恢复旧意图。
func consumeUpgradeStart(layout paths.Layout, uptime time.Duration) string {
	os.Remove(filepath.Join(layout.Runtime(), shutdownState))
	path := filepath.Join(layout.Runtime(), upgradeStart)
	info, err := os.Lstat(path)
	if err != nil {
		return "boot"
	}
	defer os.Remove(path)
	if age := time.Since(info.ModTime()); age < 0 || age >= uptime || age > 15*time.Minute ||
		!info.Mode().IsRegular() || info.Size() > 6 {
		return "boot"
	}
	if data, err := os.ReadFile(path); err == nil && (string(data) == "resume" || string(data) == "idle") {
		return string(data)
	}
	return "boot"
}
