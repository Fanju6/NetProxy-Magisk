//go:build windows

package worker

import (
	"errors"
	"os"
	"os/exec"

	"time"
)

func StartDetached(_ *exec.Cmd) error { return errors.New("Windows 不支持模块后台启动") }

func isWorkerProcessPID(pid int) bool                     { return pid == os.Getpid() }
func isProcessRunning(binary string) bool                 { return false }
func terminateProcess(pid int) error                      { return errors.New("Windows 不支持 Worker 进程信号") }
func waitProcessStop(pid int, timeout time.Duration) bool { return true }
