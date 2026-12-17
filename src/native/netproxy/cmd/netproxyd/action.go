package main

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"os"
	"os/exec"
	"time"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/apiconfig"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/httpapi"
	moduleapp "github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/module"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/processlock"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/service"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/worker"
)

func runModuleAction(ctx context.Context, module moduleapp.Options, host worker.Options) error {
	actionLock, err := processlock.TryAcquire(host.PIDFile + ".action.flock")
	if errors.Is(err, processlock.ErrBusy) {
		return errors.New("已有模块操作正在执行")
	}
	if err != nil {
		return err
	}
	defer actionLock.Release()

	action := "start"
	hostLock, err := processlock.TryAcquire(host.PIDFile + ".flock")
	switch {
	case err == nil:
		// 新宿主自行持有进程锁；冷启动始终请求 start，不反转可能已恢复的核心。
		if err := hostLock.Release(); err != nil {
			return err
		}
		if err := startActionHost(ctx, host); err != nil {
			return err
		}
	case errors.Is(err, processlock.ErrBusy):
		if !worker.HostReady(host, worker.HostPID(host)) {
			return errors.New("NetProxy 管理接口尚未就绪，请稍后再试或查看模块日志")
		}
		if service.ProcessRunning(module.SingBoxPath) {
			action = "stop"
		}
	default:
		return err
	}

	// 由宿主内执行启停，保证 Service API 端点和 SSE 与新核心实例一起更新。
	config, err := apiconfig.Load(host.APIConfig)
	if err != nil {
		return err
	}
	ctx, cancel := context.WithTimeout(ctx, 125*time.Second)
	defer cancel()
	if _, err := httpapi.LocalRequest(ctx, config, http.MethodPost, "/api/v1/service/"+action, "service."+action); err != nil {
		return err
	}
	if action == "stop" {
		fmt.Println("sing-box 已停止，NetProxy 后台继续运行")
	} else {
		fmt.Println("NetProxy 后台和 sing-box 已启动")
	}
	return nil
}

func startActionHost(ctx context.Context, host worker.Options) error {
	self, err := os.Executable()
	if err != nil {
		return err
	}
	cmd := exec.Command(self)
	cmd.Env = append(os.Environ(), "NETPROXY_START=idle")
	if err := worker.StartDetached(cmd); err != nil {
		return fmt.Errorf("启动 NetProxy 后台: %w", err)
	}
	done := make(chan error, 1)
	go func() { done <- cmd.Wait() }()
	ctx, cancel := context.WithTimeout(ctx, 45*time.Second)
	defer cancel()
	ticker := time.NewTicker(100 * time.Millisecond)
	defer ticker.Stop()
	for {
		select {
		case err := <-done:
			return fmt.Errorf("NetProxy 后台在就绪前退出（请查看模块日志）: %v", err)
		case <-ctx.Done():
			return errors.New("NetProxy 管理接口未就绪，未发起核心启动，请查看模块日志")
		case <-ticker.C:
			if worker.HostReady(host, cmd.Process.Pid) {
				return nil
			}
		}
	}
}
