package httpapi

import (
	"os"
	"path/filepath"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func TestWindowsAppIcon(t *testing.T) {
	path := filepath.Join(os.Getenv("SystemRoot"), "explorer.exe")
	if _, err := os.Stat(path); err != nil {
		t.Skip("未安装 Windows 资源管理器")
	}
	if !localExecutable(path, "Explorer.EXE") || localExecutable(`\\share\dir\test.exe`, "test.exe") || fileDescription(path) == "" || !hasIcon(path) {
		t.Fatal("本机程序识别失败")
	}
	checkDesktopIcon(t, platform.Windows, path)
}
