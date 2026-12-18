//go:build !windows

package worker

import (
	"os"
	"os/exec"

	"strconv"
	"strings"
	"syscall"
	"time"
)

// StartDetached 启动独立会话，避免 Root 管理器关闭操作窗口时终止后台。
func StartDetached(command *exec.Cmd) error {
	command.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
	return command.Start()
}

func isProcessRunningPID(pid int) bool {
	if pid <= 0 {
		return false
	}
	if _, err := os.Stat("/proc/" + itoa(pid)); err != nil {
		return false
	}
	return true
}

func isWorkerProcessPID(pid int) bool {
	self, err := os.Stat("/proc/self/exe")
	if err != nil {
		return false
	}
	root := "/proc/" + itoa(pid)
	other, err := os.Stat(root + "/exe")
	if err != nil || !os.SameFile(self, other) {
		return false
	}
	cmd, err := os.ReadFile(root + "/cmdline")
	return err == nil && strings.Count(string(cmd), "\x00") == 1
}

func isProcessRunning(binary string) bool {
	if binary == "" {
		return false
	}
	entries, err := os.ReadDir("/proc")
	if err != nil {
		return false
	}
	for _, entry := range entries {
		if !entry.IsDir() {
			continue
		}
		pid := entry.Name()
		if !allDigits(pid) {
			continue
		}
		content, err := os.ReadFile("/proc/" + pid + "/cmdline")
		if err != nil {
			continue
		}
		if len(content) > 0 && string(strings.Split(string(content), "\x00")[0]) == binary {
			return true
		}
	}
	return false
}

func terminateProcess(pid int) error {
	process, err := os.FindProcess(pid)
	if err != nil {
		return err
	}
	return process.Signal(syscall.SIGTERM)
}

func waitProcessStop(pid int, timeout time.Duration) bool {
	deadline := time.Now().Add(timeout)
	for time.Now().Before(deadline) {
		if !isProcessRunningPID(pid) {
			return true
		}
		time.Sleep(100 * time.Millisecond)
	}
	return !isProcessRunningPID(pid)
}

func allDigits(value string) bool {
	return value != "" && strings.IndexFunc(value, func(r rune) bool { return r < '0' || r > '9' }) == -1
}

func itoa(value int) string {
	return strconv.Itoa(value)
}
