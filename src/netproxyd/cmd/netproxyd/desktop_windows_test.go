package main

import (
	"context"
	"errors"
	"path/filepath"
	"testing"
	"time"

	"golang.org/x/sys/windows/svc"
)

func TestServiceStopsAfterCleanup(t *testing.T) {
	for _, cmd := range []svc.Cmd{svc.Stop, svc.PreShutdown} {
		commands := make(chan svc.ChangeRequest, 2)
		states := make(chan svc.Status, 5)
		exit := make(chan uint32, 1)
		release := make(chan struct{})
		start := windowsHost(func(ctx context.Context) error {
			<-ctx.Done()
			<-release
			return ctx.Err()
		})
		go func() {
			_, code := start.Execute(nil, commands, states)
			exit <- code
		}()
		commands <- svc.ChangeRequest{Cmd: svc.Interrogate}
		commands <- svc.ChangeRequest{Cmd: cmd}
		for _, want := range []svc.State{svc.StartPending, svc.Running, svc.Running, svc.StopPending} {
			select {
			case got := <-states:
				if got.State != want {
					t.Fatalf("state=%v, want %v", got, want)
				}
			case <-time.After(time.Second):
				t.Fatal("服务未响应")
			}
		}
		select {
		case <-exit:
			t.Fatal("服务早于清理完成退出")
		default:
		}
		close(release)
		select {
		case code := <-exit:
			if code != 0 {
				t.Fatal(code)
			}
		case <-time.After(time.Second):
			t.Fatal("服务未退出")
		}
	}
}

func TestServiceFailure(t *testing.T) {
	start := windowsHost(func(context.Context) error { return errors.New("启动失败") })
	if _, code := start.Execute(nil, nil, make(chan svc.Status, 2)); code == 0 {
		t.Fatal("未向系统报告启动失败")
	}
}

func TestServiceRejectsUntrustedHome(t *testing.T) {
	if secureServiceHome(filepath.Join("relative", "home")) == nil {
		t.Fatal("接受了相对目录")
	}
}
