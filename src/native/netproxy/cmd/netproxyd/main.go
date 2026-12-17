package main

import (
	"context"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"time"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/apiconfig"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/httpapi"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/logfile"
	moduleapp "github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/module"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/paths"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/processlock"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/worker"
)

func main() {
	if err := run(context.Background(), os.Args[1:]); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}

func run(ctx context.Context, args []string) error {
	layout := paths.Default()
	if !filepath.IsAbs(layout.Root()) || filepath.Dir(layout.Root()) == layout.Root() ||
		(runtime.GOOS == "android" && (!filepath.IsAbs(layout.DevRoot()) || layout.DevRoot() == "/")) {
		return errors.New("无法确定模块或状态目录")
	}
	if runtime.GOOS == "android" {
		if err := os.Setenv("TMPDIR", layout.Temp()); err != nil {
			return err
		}
	}
	m := moduleapp.NewOptions(layout.Root())
	opts := moduleapp.WorkerOptions(m)
	if len(args) == 1 {
		switch args[0] {
		case "check":
			if _, err := apiconfig.Load(opts.APIConfig); err != nil && !errors.Is(err, os.ErrNotExist) {
				return err
			}
			return moduleapp.CheckService(ctx, m)
		case "stop":
			if err := worker.Stop(opts); err != nil {
				return err
			}
			lock, err := processlock.TryAcquire(opts.PIDFile + ".flock")
			if err != nil {
				return err
			}
			defer lock.Release()
			os.Remove(opts.PIDFile)
			os.Remove(opts.PIDFile + ".ready")
			_, err = moduleapp.ManageService(ctx, m, "stop")
			return err
		}
	}
	if len(args) != 0 {
		return errors.New("usage: netproxyd [stop|check]")
	}
	reason := os.Getenv("NETPROXY_START")
	os.Unsetenv("NETPROXY_START")
	if reason == "action" {
		fmt.Println("启动模块与核心")
		if err := runModuleAction(ctx, m, opts); err != nil {
			return errors.New(logfile.RedactMessage(err.Error()))
		}
		return nil
	}
	logger, closer, err := worker.OpenLogger(opts.LogFile)
	if err != nil {
		return err
	}
	defer closer.Close()
	report := func(component, event string, err error) {
		logger.Print(logfile.FormatEntry(logfile.Entry{Level: "ERROR", Component: component, Event: event, Result: "failed", Message: err.Error()}))
	}
	opts.Initialize = func(ctx context.Context) error {
		if _, err := layout.EnsureTemp(); err != nil {
			return err
		}
		if err := os.MkdirAll(layout.SingBoxData(), 0o700); err != nil {
			return err
		}
		if _, err := apiconfig.Initialize(ctx, opts.APIConfig); err != nil {
			report("api", "api.initialize", err)
			return err
		}
		if err := moduleapp.InitializeHost(ctx, m, reason); err != nil {
			report("service", "service.initialize", err)
		}
		return ctx.Err()
	}
	opts.RunServer = func(ctx context.Context, wake <-chan struct{}) error {
		ctx, cancel := context.WithCancel(ctx)
		done := make(chan struct{})
		go func() {
			defer close(done)
			var delay time.Duration
			if reason == "boot" {
				delay = time.Minute
			}
			moduleapp.RepairGoogleConnectivity(ctx, m, delay)
		}()
		defer func() { cancel(); <-done }()
		return runAPIServer(ctx, opts.APIConfig, m, wake, func(err error) { report("api", "api.listen", err) })
	}
	return worker.RunProcess(ctx, opts, logger)
}

func runAPIServer(ctx context.Context, path string, options moduleapp.Options, wake <-chan struct{}, report func(error)) error {
	return runAPIHost(ctx, path, wake, report, func(ctx context.Context, config apiconfig.Config) error {
		server, err := httpapi.New(options, config)
		if err != nil {
			return err
		}
		return server.Serve(ctx)
	})
}

func runAPIHost(ctx context.Context, path string, wake <-chan struct{}, report func(error), serve func(context.Context, apiconfig.Config) error) error {
	const maxRetry = 30 * time.Second
	var active apiconfig.Config
	var cancel context.CancelFunc
	var done chan error
	var started time.Time
	var lastError string
	delay := time.Second
	timer := time.NewTimer(0)
	defer timer.Stop()
	var retry <-chan time.Time = timer.C
	failed := func(err error) {
		if err.Error() != lastError {
			report(err)
			lastError = err.Error()
		}
		timer.Reset(delay)
		retry = timer.C
		delay = min(delay*2, maxRetry)
	}
	exited := func(err error) {
		cancel()
		cancel, done = nil, nil
		if ctx.Err() != nil {
			return
		}
		// 启动 goroutine 不代表监听成功，短暂退出不能重置退避。
		if time.Since(started) >= maxRetry {
			delay, lastError = time.Second, ""
		}
		if err == nil {
			err = errors.New("模块管理接口意外退出")
		}
		failed(err)
	}
	for {
		select {
		case <-ctx.Done():
			if cancel != nil {
				cancel()
				return <-done
			}
			return nil
		case err := <-done:
			exited(err)
			if ctx.Err() != nil {
				return err
			}
			continue
		case _, ok := <-wake:
			if !ok {
				wake = nil
				continue
			}
		case <-retry:
		}
		timer.Stop()
		retry = nil
		if ctx.Err() != nil {
			continue
		}
		config, err := apiconfig.Load(path)
		if err != nil {
			failed(err)
			continue
		}
		// wake 与退出可同时就绪，已结束的实例不能被误判为相同配置仍在运行。
		select {
		case err := <-done:
			exited(err)
			if ctx.Err() != nil {
				return err
			}
			timer.Stop()
			retry = nil
		default:
		}
		if cancel != nil && config.Equal(active) {
			delay, lastError = time.Second, ""
			continue
		}
		if cancel != nil {
			cancel()
			// 先等待旧实例及已接受写入收尾，不把主动关停错误当作重启失败。
			err := <-done
			cancel, done = nil, nil
			if ctx.Err() != nil {
				return err
			}
			if err != nil {
				report(err)
			}
			delay, lastError = time.Second, ""
		}
		if ctx.Err() != nil {
			continue
		}
		serverContext, stop := context.WithCancel(ctx)
		active, cancel, done, started = config, stop, make(chan error, 1), time.Now()
		finished := done
		go func() { finished <- serve(serverContext, config) }()
	}
}
