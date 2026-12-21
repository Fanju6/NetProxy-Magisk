//go:build windows

package host

import (
	"errors"
	"os/exec"

	"github.com/Fanju6/NetProxy-Magisk/src/netproxyd/internal/service"
)

func detachServiceCommand(_ *exec.Cmd)            {}
func startServiceCommand(command *exec.Cmd) error { return service.StartOwnedCore(command) }
func releaseServiceCommand(_ *exec.Cmd)           {}

func signalServiceReload(_ int) error {
	return errors.New("Windows 不支持 SIGHUP，必须重启受管内核以重新加载")
}

func signalServiceStop(pid int) error { return service.SignalOwnedCore(pid, false) }
func signalServiceKill(pid int) error { return service.SignalOwnedCore(pid, true) }

func serviceProcessAlive(pid int) bool { return pid > 0 && service.FindProcess("", pid) == pid }
