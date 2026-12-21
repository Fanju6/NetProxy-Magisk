package service

import (
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"syscall"
	"unsafe"

	"golang.org/x/sys/windows"
)

var ownedCore struct {
	sync.Mutex
	process  *os.Process
	path     string
	job      windows.Handle
	stopping bool
}

// StartOwnedCore keeps the process handle and couples the adapter's lifetime to netproxyd.
func StartOwnedCore(command *exec.Cmd, exited func(*os.ProcessState)) error {
	if !windows.GetCurrentProcessToken().IsElevated() {
		return errors.New("Windows TUN 需要由 NetProxy 系统服务运行")
	}
	return startOwnedCore(command, exited)
}

func startOwnedCore(command *exec.Cmd, exited func(*os.ProcessState)) error {
	ownedCore.Lock()
	defer ownedCore.Unlock()
	if ownedCore.process != nil {
		return errors.New("sing-box 已运行")
	}
	job, err := windows.CreateJobObject(nil, nil)
	if err != nil {
		return err
	}
	info := windows.JOBOBJECT_EXTENDED_LIMIT_INFORMATION{
		BasicLimitInformation: windows.JOBOBJECT_BASIC_LIMIT_INFORMATION{LimitFlags: windows.JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE},
	}
	if _, err := windows.SetInformationJobObject(job, windows.JobObjectExtendedLimitInformation, uintptr(unsafe.Pointer(&info)), uint32(unsafe.Sizeof(info))); err != nil {
		windows.CloseHandle(job)
		return err
	}
	command.SysProcAttr = &syscall.SysProcAttr{CreationFlags: windows.CREATE_NEW_PROCESS_GROUP}
	if err := command.Start(); err != nil {
		windows.CloseHandle(job)
		return err
	}
	handle, err := windows.OpenProcess(windows.PROCESS_SET_QUOTA|windows.PROCESS_TERMINATE, false, uint32(command.Process.Pid))
	if err == nil {
		err = windows.AssignProcessToJobObject(job, handle)
		windows.CloseHandle(handle)
	}
	if err != nil {
		_ = command.Process.Kill()
		_ = command.Wait()
		windows.CloseHandle(job)
		return err
	}
	ownedCore.process, ownedCore.path, ownedCore.job = command.Process, filepath.Clean(command.Path), job
	go func() {
		_ = command.Wait()
		ownedCore.Lock()
		_ = windows.CloseHandle(job)
		ownedCore.process, ownedCore.path, ownedCore.job = nil, "", 0
		stopping := ownedCore.stopping
		ownedCore.stopping = false
		ownedCore.Unlock()
		if !stopping && exited != nil {
			exited(command.ProcessState)
		}
	}()
	return nil
}

func findOwnedCore(executable string, pid int) int {
	ownedCore.Lock()
	defer ownedCore.Unlock()
	if ownedCore.process != nil && (pid == 0 || ownedCore.process.Pid == pid) &&
		(executable == "" || strings.EqualFold(ownedCore.path, filepath.Clean(executable))) {
		return ownedCore.process.Pid
	}
	return 0
}

func SignalOwnedCore(pid int, force bool) error {
	ownedCore.Lock()
	defer ownedCore.Unlock()
	if ownedCore.process == nil || ownedCore.process.Pid != pid {
		return nil
	}
	var err error
	if force {
		err = windows.TerminateJobObject(ownedCore.job, 1)
	} else {
		err = windows.GenerateConsoleCtrlEvent(windows.CTRL_BREAK_EVENT, uint32(pid))
	}
	if err == nil {
		ownedCore.stopping = true
	}
	return err
}
