package main

import (
	"context"
	"errors"
	"path/filepath"
	"time"
	"unsafe"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/svc"
	"golang.org/x/sys/windows/svc/mgr"
)

const serviceName = "NetProxy"

func systemUptime() time.Duration { return windows.DurationSinceBoot() }

func runHost(args []string) error {
	if len(args) == 0 {
		return svc.Run(serviceName, windowsHost(startWindowsHost))
	}
	if len(args) != 1 || args[0] != "stop" {
		return run(context.Background(), args)
	}
	manager, err := mgr.Connect()
	if err != nil {
		return err
	}
	defer manager.Disconnect()
	service, err := manager.OpenService(serviceName)
	if err != nil {
		return err
	}
	defer service.Close()
	status, err := service.Control(svc.Stop)
	if errors.Is(err, windows.ERROR_SERVICE_NOT_ACTIVE) {
		return nil
	}
	deadline := time.Now().Add(11 * time.Minute)
	for err == nil && status.State != svc.Stopped {
		if time.Now().After(deadline) {
			return errors.New("等待 NetProxy 服务停止超时")
		}
		time.Sleep(250 * time.Millisecond)
		status, err = service.Query()
	}
	return err
}

func startWindowsHost(ctx context.Context) error {
	home := paths.Default().Home
	if err := secureServiceHome(home); err != nil {
		return err
	}
	// SCM 默认不分配控制台。独立控制台让子进程仍能收到定向 CTRL_BREAK。
	kernel := windows.NewLazySystemDLL("kernel32.dll")
	if cp, _, _ := kernel.NewProc("GetConsoleCP").Call(); cp == 0 {
		if ok, _, err := kernel.NewProc("AllocConsole").Call(); ok == 0 {
			return err
		}
	}
	return run(ctx, nil)
}

func secureServiceHome(home string) error {
	if !filepath.IsAbs(home) {
		return errors.New("无法定位 ProgramData")
	}
	name, err := windows.UTF16PtrFromString(home)
	if err != nil {
		return err
	}
	// 先以私有 ACL 创建目录，拒绝使用普通用户预建的目录或联接点。
	sd, err := windows.SecurityDescriptorFromString("O:SYD:P(A;OICI;FA;;;SY)(A;OICI;FA;;;BA)")
	if err != nil {
		return err
	}
	err = windows.CreateDirectory(name, &windows.SecurityAttributes{Length: uint32(unsafe.Sizeof(windows.SecurityAttributes{})), SecurityDescriptor: sd})
	if err != windows.ERROR_ALREADY_EXISTS {
		return err
	}
	attr, err := windows.GetFileAttributes(name)
	if err != nil || attr&windows.FILE_ATTRIBUTE_REPARSE_POINT != 0 || attr&windows.FILE_ATTRIBUTE_DIRECTORY == 0 {
		return errors.New("NetProxy 数据目录无效")
	}
	existing, err := windows.GetNamedSecurityInfo(home, windows.SE_FILE_OBJECT, windows.OWNER_SECURITY_INFORMATION)
	if err != nil {
		return err
	}
	owner, _, err := existing.Owner()
	if err != nil || !owner.IsWellKnown(windows.WinLocalSystemSid) {
		return errors.New("NetProxy 数据目录不属于系统服务")
	}
	return nil
}

type windowsHost func(context.Context) error

func (start windowsHost) Execute(_ []string, commands <-chan svc.ChangeRequest, changes chan<- svc.Status) (bool, uint32) {
	changes <- svc.Status{State: svc.StartPending}
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	done := make(chan error, 1)
	go func() { done <- start(ctx) }()
	status := svc.Status{State: svc.Running, Accepts: svc.AcceptStop | svc.AcceptPreShutdown}
	changes <- status
	var ticks <-chan time.Time
	for {
		select {
		case request := <-commands:
			switch request.Cmd {
			case svc.Interrogate:
				changes <- status
			case svc.Stop, svc.PreShutdown, svc.Shutdown:
				if ticks == nil {
					cancel()
					status = svc.Status{State: svc.StopPending, WaitHint: 15000, CheckPoint: 1}
					changes <- status
					timer := time.NewTicker(5 * time.Second)
					defer timer.Stop()
					ticks = timer.C
				}
			}
		case <-ticks:
			status.CheckPoint++
			changes <- status
		case err := <-done:
			if ctx.Err() == nil || (err != nil && !errors.Is(err, context.Canceled)) {
				return true, 1
			}
			return false, 0
		}
	}
}
