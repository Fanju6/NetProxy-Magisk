// Package paths 提供 NetProxy 生产目录的统一布局。
package paths

import (
	"fmt"
	"os"
	"path/filepath"
	"strings"
)

const defaultDevRoot = "/dev/netproxy"

// Layout 描述一个 NetProxy 模块实例的固定目录布局。
type Layout struct {
	moduleRoot string
	devRoot    string
}

// New 根据模块根目录创建路径布局。
func New(root string) Layout {
	if strings.TrimSpace(root) == "" {
		root = "."
	}
	devRoot := os.Getenv("NETPROXY_DEV_ROOT")
	if devRoot == "" {
		devRoot = defaultDevRoot
	}
	return Layout{moduleRoot: filepath.Clean(root), devRoot: filepath.Clean(devRoot)}
}

// Default 返回当前模块的默认路径布局。
func Default() Layout { return New(Root()) }

// Root 返回模块根目录。
func Root() string {
	if root := os.Getenv("NETPROXY_MODULE_DIR"); root != "" {
		return filepath.Clean(root)
	}
	executable, err := os.Executable()
	if err != nil {
		return ""
	}
	return filepath.Dir(filepath.Dir(executable))
}

// Root 返回模块根目录。
func (l Layout) Root() string { return l.moduleRoot }

// Config 返回用户配置目录。
func (l Layout) Config() string { return filepath.Join(l.moduleRoot, "config") }

// Data 返回持久化数据目录。
func (l Layout) Data() string { return filepath.Join(l.moduleRoot, "data") }

// Catalog 返回 Catalog 持久化目录。
func (l Layout) Catalog() string { return filepath.Join(l.Data(), "catalog") }

// ModuleConfig 返回模块配置文件路径。
func (l Layout) ModuleConfig() string { return filepath.Join(l.Config(), "module.json") }

func (l Layout) APIConfig() string { return filepath.Join(l.Config(), "api.json") }

func (l Layout) ConfigTransaction() string { return filepath.Join(l.Data(), "transactions", "config") }

func (l Layout) SingBoxData() string { return filepath.Join(l.Data(), "singbox") }

func (l Layout) Temp() string { return filepath.Join(l.Root(), "tmp") }

// EnsureTemp 拒绝将含有凭据的临时文件写入链接指向的外部目录。
func (l Layout) EnsureTemp() (string, error) {
	dir := l.Temp()
	if err := os.Mkdir(dir, 0o700); err != nil && !os.IsExist(err) {
		return "", err
	}
	info, err := os.Lstat(dir)
	if err != nil {
		return "", err
	}
	if !info.IsDir() {
		return "", fmt.Errorf("无效的模块临时目录: %s", dir)
	}
	if info.Mode().Perm() != 0o700 {
		if err := os.Chmod(dir, 0o700); err != nil {
			return "", err
		}
	}
	return dir, nil
}

func (l Layout) CheckDir() (string, error) {
	dir, err := l.EnsureTemp()
	if err != nil {
		return "", err
	}
	return os.MkdirTemp(dir, "check-")
}

// 仅在宿主持有 PID 锁和生命周期锁、HTTP 尚未开放时调用。
func (l Layout) CleanTemp() error {
	dir, err := l.EnsureTemp()
	if err != nil {
		return err
	}
	entries, err := os.ReadDir(dir)
	if err != nil {
		return err
	}
	for _, entry := range entries {
		name := entry.Name()
		if strings.HasPrefix(name, "check-") || strings.HasPrefix(name, "diagnostics-") {
			if err := os.RemoveAll(filepath.Join(dir, name)); err != nil {
				return err
			}
		}
	}
	return nil
}

func (l Layout) AndroidPlatformDEX() string { return filepath.Join(l.Bin(), "android-platform.dex") }

func (l Layout) AndroidIcons() string { return filepath.Join(l.moduleRoot, "cache", "android-icons") }

// InboundConfig 返回受管入站配置文件路径。
func (l Layout) InboundConfig() string { return filepath.Join(l.Config(), "singbox", "inbound.json") }

// SingBoxDir 返回 sing-box 静态配置根目录。
func (l Layout) SingBoxDir() string { return filepath.Join(l.Config(), "singbox") }

// Runtime 返回运行时生成目录。
func (l Layout) Runtime() string { return filepath.Join(l.moduleRoot, "runtime") }

// Logs 返回日志目录。
func (l Layout) Logs() string { return filepath.Join(l.moduleRoot, "logs") }

// ModuleProp 返回模块元信息文件路径。
func (l Layout) ModuleProp() string { return filepath.Join(l.moduleRoot, "module.prop") }

// IsLive 判断当前目录是否为安装后的正式模块，而非安装器暂存目录。
func (l Layout) IsLive() bool { return l.moduleRoot == "/data/adb/modules/netproxy" }

// TelemetryState 返回不参与配置编辑与日志导出的设备统计状态。
func (l Layout) TelemetryState() string { return filepath.Join(l.Data(), "telemetry", "state.json") }

// TelemetryLock 返回目录热切换期间仍保持同一 inode 的统计锁。
func (l Layout) TelemetryLock() string { return filepath.Join(l.DevRoot(), "telemetry.lock.flock") }

// Bin 返回原生二进制目录。
func (l Layout) Bin() string { return filepath.Join(l.moduleRoot, "bin") }

// SingBox 返回 sing-box 二进制路径。
func (l Layout) SingBox() string { return filepath.Join(l.Bin(), "sing-box") }

// Executable 返回模块唯一 Go 可执行文件路径。
func (l Layout) Executable() string { return filepath.Join(l.Bin(), "netproxyd") }

// ServiceLog 返回统一服务日志路径。
func (l Layout) ServiceLog() string { return filepath.Join(l.Logs(), "service.log") }

// DevRoot 返回运行时状态目录。
func (l Layout) DevRoot() string { return l.devRoot }

// ServiceState 返回服务状态文件路径。
func (l Layout) ServiceState() string { return filepath.Join(l.DevRoot(), "service.json") }

// WorkerPID 返回后台 Worker PID 文件路径。
func (l Layout) WorkerPID() string { return filepath.Join(l.DevRoot(), "daemon.pid") }

// ProgressDir 返回订阅进度目录。
func (l Layout) ProgressDir() string { return filepath.Join(l.DevRoot(), "subscriptions") }

// WiFiState 返回 Wi-Fi 自动策略状态文件路径。
func (l Layout) WiFiState() string { return filepath.Join(l.DevRoot(), "wifi_state") }

// SingBoxConfig 返回给定 sing-box 配置根目录下的静态主配置。
func SingBoxConfig(singBoxDir string) string { return filepath.Join(singBoxDir, "config.json") }

const RuntimeConfigName = "config.json"

func RuntimeConfig(runtimeDir string) string { return filepath.Join(runtimeDir, RuntimeConfigName) }

// SingBoxRulesDir 返回给定 sing-box 配置根目录下的规则资源目录。
func SingBoxRulesDir(singBoxDir string) string { return filepath.Join(singBoxDir, "rules") }

// SingBoxRemoteRulesDir 返回给定 sing-box 配置根目录下的远程规则目录。
func SingBoxRemoteRulesDir(singBoxDir string) string {
	return filepath.Join(SingBoxRulesDir(singBoxDir), "remote")
}
