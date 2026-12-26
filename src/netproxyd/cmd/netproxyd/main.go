package main

import (
	"context"
	"errors"
	"fmt"
	"os"
	"runtime"
	"time"

	moduleconfig "github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/configschema"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/host"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/httpapi"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/logfile"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/processlock"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/service"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/worker"
)

var version, build = "dev", "0"
var target = runtime.GOOS

func main() {
	if err := runHost(os.Args[1:]); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}

func run(ctx context.Context, args []string) error {
	layout := paths.Default()
	if len(args) == 1 {
		switch args[0] {
		case "install-preserve":
			return installHome(layout, platform.OS(target), installPreserve)
		case "install-upgrade":
			if err := installHome(layout, platform.OS(target), installPreserve); err != nil {
				return err
			}
			return stageUpgradeStart(layout)
		case "install-nodes":
			return installHome(layout, platform.OS(target), installNodes)
		case "install-fresh":
			return installHome(layout, platform.OS(target), installFresh)
		case "install-stage-preserve":
			return stageInstallHome(layout, platform.OS(target), installPreserve)
		case "install-stage-nodes":
			return stageInstallHome(layout, platform.OS(target), installNodes)
		case "install-stage-fresh":
			return stageInstallHome(layout, platform.OS(target), installFresh)
		case "install-commit-stage":
			return commitInstallStage(layout)
		}
	}
	if err := prepareHome(layout, len(args) == 0); err != nil {
		return err
	}
	if runtime.GOOS == "android" {
		if err := os.Setenv("TMPDIR", layout.Temp()); err != nil {
			return err
		}
	}
	m := host.FromLayout(layout, platform.OS(target), version, build)
	opts := host.WorkerOptions(m)
	if len(args) == 1 {
		switch args[0] {
		case "check":
			if err := configschema.Check(layout); err != nil {
				return err
			}
			return host.CheckService(ctx, m)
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
			_, err = host.ManageService(ctx, m, "stop")
			return err
		}
	}
	if len(args) != 0 {
		return errors.New("usage: netproxyd [stop|check|install-preserve|install-upgrade|install-nodes|install-fresh|install-stage-preserve|install-stage-nodes|install-stage-fresh|install-commit-stage]")
	}
	reason := os.Getenv("NETPROXY_START")
	os.Unsetenv("NETPROXY_START")
	if !m.Platform.Desktop() && reason == "action" {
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
		if err := recoverReset(layout); err != nil {
			return err
		}
		if err := initializeHome(layout, m.Platform); err != nil {
			return err
		}
		if m.Platform.Desktop() {
			reason = consumeUpgradeStart(layout, systemUptime())
		}
		if err := host.InitializeHost(ctx, m, reason); err != nil {
			report("service", "service.initialize", err)
		}
		return ctx.Err()
	}
	opts.RunServer = func(ctx context.Context, wake <-chan struct{}, pauseTasks func() func()) error {
		reset := func(ctx context.Context) error {
			if current, err := moduleconfig.LoadAPI(opts.HostConfig); err == nil {
				listener, err := reserveResetAddress(current, moduleconfig.DefaultModule().API)
				if err != nil {
					return err
				}
				if listener != nil {
					defer listener.Close()
				}
			}
			resume := pauseTasks()
			defer resume()
			return resetHome(ctx, layout, m)
		}
		if m.Platform.Desktop() {
			defer func() {
				shutdown, cancel := context.WithTimeout(context.WithoutCancel(ctx), 20*time.Second)
				defer cancel()
				running := service.ProcessRunning(m.SingBoxPath)
				if _, err := host.ManageService(shutdown, m, "stop"); err != nil {
					report("service", "service.shutdown", err)
				} else if err := saveShutdownState(layout, running); err != nil {
					report("service", "service.shutdown_state", err)
				}
			}()
		} else {
			var cancel context.CancelFunc
			ctx, cancel = context.WithCancel(ctx)
			done := make(chan struct{})
			go func() {
				defer close(done)
				host.WatchGoogleConnectivity(ctx, m, reason == "boot")
			}()
			defer func() { cancel(); <-done }()
		}
		return runAPIServer(ctx, opts.HostConfig, m, wake, reset, func(err error) { report("api", "api.listen", err) })
	}
	return worker.RunProcess(ctx, opts, logger)
}

func runAPIServer(ctx context.Context, path string, options host.Options, wake <-chan struct{}, reset func(context.Context) error, report func(error)) error {
	return runAPIHost(ctx, path, wake, report, func(ctx context.Context, config moduleconfig.APIConfig) error {
		server, err := httpapi.New(options, config)
		if err != nil {
			return err
		}
		server.ResetData = reset
		return server.Serve(ctx)
	})
}

func runAPIHost(ctx context.Context, path string, wake <-chan struct{}, report func(error), serve func(context.Context, moduleconfig.APIConfig) error) error {
	const maxRetry = 30 * time.Second
	var active moduleconfig.APIConfig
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
		if errors.Is(err, httpapi.ErrReload) {
			timer.Reset(0)
			retry = timer.C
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
		config, err := moduleconfig.LoadAPI(path)
		if err != nil {
			failed(err)
			continue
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
			if err != nil && !errors.Is(err, httpapi.ErrReload) {
				report(err)
			}
			// 收尾期间可能完成配置变更或重置，重新读取最终配置。
			delay, lastError = time.Second, ""
			timer.Reset(0)
			retry = timer.C
			continue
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
