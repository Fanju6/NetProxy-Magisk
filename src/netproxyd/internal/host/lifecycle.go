package host

import (
	"context"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/catalog"
	moduleconfig "github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/inbound"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/logfile"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/service"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
)

const (
	serviceReadyTimeout = 30 * time.Second
	serviceStopTimeout  = 10 * time.Second
)

var (
	writeServiceState        = WriteServiceState
	terminateServiceForStart = terminateService
)

// ServiceResult 描述一次服务操作结束后的统一状态快照。
type ServiceResult struct {
	Action string         `json:"action"`
	Status service.Status `json:"status"`
}

func toggleServiceAction(state string) (string, error) {
	switch state {
	case "ready":
		return "stop", nil
	case "", "stopped", "failed":
		return "start", nil
	case "preparing", "starting", "stopping":
		return "", fmt.Errorf("服务正在切换 (%s)", state)
	default:
		return "start", nil
	}
}

// ManageService 执行 sing-box 生命周期操作。生命周期锁、状态落盘和进程管理全部在 Go 内完成。
func ManageService(ctx context.Context, options Options, action string) (ServiceResult, error) {
	action = strings.TrimSpace(action)
	if action == "status" {
		return serviceResult(ctx, options, action)
	}
	if action == "check" {
		if err := CheckService(ctx, options); err != nil {
			return ServiceResult{}, err
		}
		return serviceResult(ctx, options, action)
	}
	if action != "start" && action != "stop" && action != "restart" && action != "reload" && action != "toggle" {
		return ServiceResult{}, fmt.Errorf("未知服务操作: %s", action)
	}

	lock, err := acquireLifecycleLock(options.StateFile)
	if err != nil {
		return ServiceResult{}, err
	}
	defer lock.release()

	if action == "toggle" {
		state, stateErr := ReadServiceState(options.StateFile)
		if stateErr != nil {
			return ServiceResult{}, fmt.Errorf("读取服务状态失败: %w", stateErr)
		}
		action, err = toggleServiceAction(state.State)
		if err != nil {
			return ServiceResult{}, err
		}
	}

	switch action {
	case "start":
		err = startService(ctx, options, "manual")
	case "stop":
		transaction, markErr := markConfigApplyStopped(options)
		err = StopService(ctx, options)
		if transaction != nil && errors.Is(err, ErrForcedTermination) {
			err = errors.Join(err, transaction.markCleanupFailed())
		}
		if markErr != nil || err != nil {
			err = errors.Join(markErr, err)
		} else {
			recovery, cancel := context.WithTimeout(context.WithoutCancel(ctx), 10*time.Second)
			err = recoverConfigApply(recovery, options)
			cancel()
		}
	case "restart":
		if err = StopService(ctx, options); err == nil {
			err = startService(ctx, options, "restart")
		}
	case "reload":
		err = ReloadService(ctx, options)
	}
	if err != nil {
		return ServiceResult{}, err
	}
	return serviceResult(ctx, options, action)
}

// startService 生成运行时配置，启动 sing-box，并在控制面及入站就绪后记录实例身份。
func startService(ctx context.Context, options Options, trigger string) error {
	if err := validateLifecycleOptions(options); err != nil {
		return err
	}
	if err := recoverConfigApply(ctx, options); err != nil {
		return err
	}
	options, release, err := lockConfigFiles(ctx, options, options.HostConfig, options.InboundConfig, paths.SingBoxConfig(options.SingBoxDir))
	if err != nil {
		return err
	}
	defer release()
	state, stateErr := ReadServiceState(options.StateFile)
	if stateErr != nil {
		return fmt.Errorf("读取服务状态失败: %w", stateErr)
	}
	if pid := service.FindProcess(options.SingBoxPath, int(state.PID)); pid > 0 {
		if err := ensureSingBoxRootCgroup(pid); err != nil {
			message := "sing-box 无法加入 root cgroup"
			stateErr := writeServiceState(options.StateFile, "failed", int64(pid), state.StartedAt, 0, message)
			logService(options, "ERROR", "service.cgroup", "failed", "%s: %v", message, err)
			return errors.Join(fmt.Errorf("%s: %w", message, err), stateErr)
		}
		startedAt, err := serviceStartedAtMillis(ctx, options)
		if err != nil {
			failure := readyFailure(err)
			message := "已有 sing-box 进程，但" + failure.message
			stateErr := writeServiceState(options.StateFile, "failed", int64(pid), state.StartedAt, 0, message)
			logEventWithCode(options, "ERROR", "service", "service.start", "failed", failure.code, "%s (PID %d)", message, pid)
			return errors.Join(&lifecycleFailure{failure.code, message, err}, stateErr)
		}
		readyAt := state.ReadyAt
		if readyAt <= 0 {
			readyAt = time.Now().Unix()
		}
		var identity []ServiceIdentity
		if state.PID == int64(pid) && state.CoreStartedAtMillis == startedAt && state.ActiveBackend != "" {
			identity = append(identity, ServiceIdentity{state.ActiveBackend, startedAt})
		}
		if _, err := applyConfiguredNetwork(ctx, options, reloadWithTransaction); err != nil {
			return err
		}
		// 网络策略可能已经重载实例，不能再写回重载前的启动身份。
		if refreshed, _ := ReadServiceState(options.StateFile); refreshed.CoreStartedAtMillis != state.CoreStartedAtMillis && refreshed.State == "ready" {
			return nil
		}
		if err := writeServiceState(options.StateFile, "ready", int64(pid), startedAt/1000, readyAt, "", identity...); err != nil {
			return err
		}
		logService(options, "WARN", "service.start", "already-running", "sing-box 已在运行 (PID: %d)", pid)
		return nil
	}

	logService(options, "INFO", "service.start", "started", "启动 sing-box 服务")
	return startCore(ctx, options, trigger, PrepareResult{})
}

// 恢复或重载已有快照时，不能重新生成配置或重入事务。
func startCore(ctx context.Context, options Options, trigger string, prepared PrepareResult) (err error) {
	attemptedAt := time.Now()
	stage := "state"
	defer func() {
		if options.Telemetry != nil && ctx.Err() == nil {
			_ = options.Telemetry.RecordStart(time.Now(), time.Since(attemptedAt), trigger, prepared.Backend, stage, startFailureReason(stage, err))
		}
	}()
	if prepared.Config == "" {
		if trigger != "config" {
			if err := writeServiceState(options.StateFile, "preparing", 0, 0, 0, ""); err != nil {
				return err
			}
		}
		stage = "prepare"
		prepared, err = Prepare(ctx, options)
		if err != nil {
			if trigger == "config" {
				return err
			}
			return failServiceStart(options, 0, 0, "service.prepare_failed", "运行时配置生成失败", err)
		}
		stage = "check"
		if err := checkPreparedConfiguration(ctx, options, prepared); err != nil {
			if trigger == "config" {
				return err
			}
			return failServiceStart(options, 0, 0, "service.config_invalid", "", err)
		}
	}
	options.networkEvaluation = prepared.Network
	if err := ctx.Err(); err != nil {
		return err
	}
	stage = "launch"
	command, logFile, err := newSingBoxCommand(options, prepared)
	if err != nil {
		return failServiceStart(options, 0, 0, "service.launch_failed", "无法打开内核日志", err)
	}
	checkpoint := checkpointCoreLog(logFile.Name())
	stateFile, reporter, launchedAt := options.StateFile, options.Telemetry, time.Now()
	if err := startServiceCommand(command, func(status *os.ProcessState) {
		if reporter == nil || status == nil {
			return
		}
		state, err := ReadServiceState(stateFile)
		if err != nil || !unexpectedExit(state, status.Pid()) {
			return
		}
		kind := "error"
		if status.Success() {
			kind = "clean"
		} else if !status.Exited() {
			kind = "signal"
		}
		now := time.Now()
		_ = reporter.RecordExit(now, now.Sub(launchedAt), state.ActiveBackend, kind)
	}); err != nil {
		_ = logFile.Close()
		return failServiceStart(options, 0, 0, "service.launch_failed", "sing-box 进程启动失败", err)
	}
	pid := command.Process.Pid
	stage = "cgroup"
	if err := ensureSingBoxRootCgroup(pid); err != nil {
		_ = logFile.Close()
		cause := &lifecycleFailure{"service.cgroup_failed", "sing-box 无法加入 root cgroup: " + err.Error(), err}
		return failServiceStart(options, pid, 0, cause.code, "", checkpoint.failure(logFile.Name(), cause))
	}
	_ = logFile.Close()
	startedAt := time.Now().Unix()
	stage = "state"
	if err := writeServiceState(options.StateFile, "starting", int64(pid), startedAt, 0, ""); err != nil {
		return failServiceStateWrite(options, pid, startedAt, "starting", err)
	}

	stage = "ready"
	actualStartedAt, err := waitForServiceReady(ctx, options, pid, serviceReadyTimeout, 0)
	if err != nil {
		return failServiceStart(options, pid, startedAt, "service.ready_failed", "", checkpoint.failure(logFile.Name(), err))
	}
	startedAt = actualStartedAt / 1000
	stage = "mode"
	if _, err := syncConfiguredMode(ctx, options); err != nil {
		return failServiceStart(options, pid, startedAt, "service.mode_sync_failed", "运行时出站模式同步失败", err)
	}
	readyAt := time.Now().Unix()
	stage = "state"
	if err := writeServiceState(options.StateFile, "ready", int64(pid), startedAt, readyAt, "", ServiceIdentity{prepared.Backend, actualStartedAt}); err != nil {
		return failServiceStateWrite(options, pid, startedAt, "ready", err)
	}
	logService(options, "INFO", "service.start", "success", "sing-box 已就绪，后端 %s，PID %d，耗时 %d ms", prepared.Backend, pid, time.Since(attemptedAt).Milliseconds())
	return nil
}

// 只认已就绪的当前子进程。准备、停止、重载和状态缺失不算异常退出。
func unexpectedExit(state ServiceState, pid int) bool {
	return pid > 0 && state.PID == int64(pid) && state.State == "ready" && state.ReadyAt > 0
}

// StopForReset 在数据替换结束前阻止其他入口启动核心。损坏的旧配置不能阻止重置。
func StopForReset(ctx context.Context, options Options) (func(), error) {
	lock, err := acquireLifecycleLock(options.StateFile)
	if err != nil {
		return nil, err
	}
	if err := StopService(ctx, options); err != nil {
		lock.release()
		return nil, err
	}
	return lock.release, nil
}

// StopService 终止 sing-box 并清理所有可重建运行时配置。
func StopService(_ context.Context, options Options) error {
	if err := ensureLifecycleStateDir(options); err != nil {
		return err
	}
	state, stateErr := ReadServiceState(options.StateFile)
	if stateErr != nil {
		state = ServiceState{Schema: 1, State: "stopped"}
	}
	pid := service.FindProcess(options.SingBoxPath, int(state.PID))
	logService(options, "INFO", "service.stop", "started", "停止 sing-box 服务")
	stateWriteErr := writeServiceState(options.StateFile, "stopping", int64(pid), state.StartedAt, 0, "")
	if pid > 0 {
		if err := terminateService(options, pid); err != nil {
			message := logfile.RedactMessage("sing-box 进程停止失败: " + err.Error())
			failedWriteErr := writeServiceState(options.StateFile, "failed", int64(pid), state.StartedAt, 0, message)
			logEventWithCode(options, "ERROR", "service", "service.stop", "failed", "service.stop_failed", "%s (PID %d)", message, pid)
			return errors.Join(&lifecycleFailure{"service.stop_failed", message, err}, stateErr, stateWriteErr, failedWriteErr)
		}
	}
	cleanupErr := cleanupRuntimeFiles(options)
	stoppedWriteErr := writeServiceState(options.StateFile, "stopped", 0, 0, 0, "")
	if err := errors.Join(stateErr, stateWriteErr, stoppedWriteErr); err != nil {
		logEventWithCode(options, "ERROR", "service", "service.stop", "failed", "service.state_write", "核心已退出，但无法确认服务状态已保存: %v", err)
		return fmt.Errorf("停止 sing-box 已完成，但服务状态写入失败: %w", err)
	}
	if cleanupErr != nil {
		logEventWithCode(options, "WARN", "service", "service.stop", "partial", "service.cleanup_failed", "核心已退出，但运行时配置清理失败: %v", cleanupErr)
	} else {
		logService(options, "INFO", "service.stop", "success", "sing-box 服务已停止")
	}
	return nil
}

// ReloadService 原位重载已运行实例，并等待 Service API 报告新的启动时间。
func ReloadService(ctx context.Context, options Options) (err error) {
	if err := validateLifecycleOptions(options); err != nil {
		return err
	}
	if err := recoverConfigApply(ctx, options); err != nil {
		return err
	}
	options, release, err := lockConfigFiles(ctx, options, options.HostConfig, options.InboundConfig, paths.SingBoxConfig(options.SingBoxDir))
	if err != nil {
		return err
	}
	defer release()
	defer func() {
		if err != nil {
			logOperation(options, "service", "service.reload", "重新加载 sing-box", false, err)
		}
	}()
	state, stateErr := ReadServiceState(options.StateFile)
	if stateErr != nil {
		return fmt.Errorf("读取服务状态失败: %w", stateErr)
	}
	pid := service.FindProcess(options.SingBoxPath, int(state.PID))
	if pid <= 0 {
		return errors.New("sing-box 未运行，无法重新加载")
	}
	configured, err := inbound.LoadFor(options.InboundConfig, options.Platform)
	if err != nil {
		return err
	}
	if state.ActiveBackend != "" && state.ActiveBackend != configured.Backend {
		return &inbound.ValidationError{Diagnostics: []inbound.Diagnostic{{Level: "error", Code: "inbound.restart_required", Message: "运行后端与配置不同，请通过入站设置切换或重启服务"}}}
	}
	logService(options, "INFO", "service.reload", "started", "重新加载 sing-box 配置")
	return reloadWithTransaction(ctx, options)
}

// 手动重载和网络切换没有外层配置事务，校验通过后才标记运行实例可能受影响。
func reloadWithTransaction(ctx context.Context, options Options) error {
	return reloadTransaction(ctx, options, "")
}

func reloadTransaction(ctx context.Context, options Options, authKey string) error {
	transaction, err := beginConfigApply(options, options.HostConfig)
	if err != nil {
		return err
	}
	if options.networkEvaluation != nil {
		transaction.journal.Mode = options.networkEvaluation.RuntimeMode
	}
	prepared, previous, err := prepareReload(ctx, options)
	var restore func() error
	if err == nil && authKey != "" {
		restore, err = stageTailscaleKey(prepared.Config, authKey)
	}
	if err == nil {
		err = transaction.setPhase("reload_started")
	}
	if err != nil {
		return errors.Join(err, transaction.rollback())
	}
	err = reloadPreparedService(ctx, options, prepared, previous, "config")
	if restore != nil {
		err = errors.Join(err, restore())
	}
	if err != nil {
		return rollbackConfigApply(options, transaction, err)
	}
	if err := transaction.commit(); err != nil {
		return rollbackConfigApply(options, transaction, err)
	}
	return nil
}

func reloadAppliedConfig(ctx context.Context, options Options) error {
	prepared, previous, err := prepareReload(ctx, options)
	if err != nil {
		return err
	}
	return reloadPreparedService(ctx, options, prepared, previous, "config")
}

func prepareReload(ctx context.Context, options Options) (PrepareResult, int64, error) {
	// Prepare 会替换运行配置，必须先从旧实例取得身份。
	previous, err := serviceStartedAtMillis(ctx, options)
	if err != nil {
		return PrepareResult{}, 0, readyFailure(err)
	}
	prepared, err := Prepare(ctx, options)
	if err != nil {
		return PrepareResult{}, 0, fmt.Errorf("重新加载配置生成失败: %w", err)
	}
	return prepared, previous, checkPreparedConfiguration(ctx, options, prepared)
}

func startAppliedConfig(ctx context.Context, options Options) error {
	return startCore(ctx, options, "config", PrepareResult{})
}

func reloadConfigSnapshot(ctx context.Context, options Options, journal configApplyJournal) error {
	prepared := prepareFromConfigJournal(options, journal)
	if _, err := os.Stat(prepared.Config); err != nil {
		return fmt.Errorf("旧运行时配置快照不可用: %w", err)
	}
	if !service.ProcessRunning(options.SingBoxPath) {
		return startCore(ctx, options, "recovery", prepared)
	}
	previous, err := serviceStartedAtMillis(ctx, options)
	if err != nil {
		return readyFailure(err)
	}
	return reloadPreparedService(ctx, options, prepared, previous, "recovery")
}

func reloadPreparedService(ctx context.Context, options Options, prepared PrepareResult, oldStartedAtMillis int64, trigger string) error {
	options.networkEvaluation = prepared.Network
	state, _ := ReadServiceState(options.StateFile)
	pid := service.FindProcess(options.SingBoxPath, int(state.PID))
	if pid <= 0 {
		return errors.New("sing-box 未运行，无法重新加载")
	}
	if options.Platform == platform.Windows {
		if err := terminateService(options, pid); err != nil {
			return err
		}
		return startCore(ctx, options, trigger, prepared)
	}
	oldStartedAt := oldStartedAtMillis / 1000
	if err := writeServiceState(options.StateFile, "starting", int64(pid), oldStartedAt, 0, ""); err != nil {
		return err
	}
	coreLog, _ := LogFile(options, "core")
	checkpoint := checkpointCoreLog(coreLog)
	started := time.Now()
	if err := signalServiceReload(pid); err != nil {
		return restoreReloadState(options, pid, oldStartedAt, "service.reload_signal", err)
	}
	startedAt, err := waitForServiceReady(ctx, options, pid, serviceReadyTimeout, oldStartedAtMillis)
	if err != nil {
		return restoreReloadState(options, pid, oldStartedAt, "service.ready_failed", checkpoint.failure(coreLog, err))
	}
	if _, err := syncConfiguredMode(ctx, options); err != nil {
		return restoreReloadState(options, pid, startedAt/1000, "service.mode_sync_failed", err)
	}
	if err := writeServiceState(options.StateFile, "ready", int64(pid), startedAt/1000, time.Now().Unix(), "", ServiceIdentity{prepared.Backend, startedAt}); err != nil {
		return err
	}
	logService(options, "INFO", "service.reload", "success", "sing-box 已应用新配置，PID %d，耗时 %d ms", pid, time.Since(started).Milliseconds())
	return nil
}

// CheckService 在隔离运行时目录中检查完整 sing-box 配置，不影响正在运行的实例。
func CheckService(ctx context.Context, options Options) error {
	if err := validateLifecycleOptions(options); err != nil {
		return err
	}
	lock, err := acquireLifecycleLock(options.StateFile)
	if err != nil {
		return err
	}
	defer lock.release()
	if _, err := os.Stat(configTransactionPath(options)); err == nil {
		return errors.New("配置事务未完成，请先启动守护进程恢复")
	} else if !os.IsNotExist(err) {
		return err
	}
	options, release, err := lockConfigFiles(ctx, options, options.HostConfig, options.InboundConfig, paths.SingBoxConfig(options.SingBoxDir))
	if err != nil {
		return err
	}
	defer release()
	temporary, err := paths.New(options.Home).CheckDir()
	if err != nil {
		return fmt.Errorf("创建配置检查目录失败: %w", err)
	}
	defer os.RemoveAll(temporary)
	checkOptions := options
	checkOptions.RuntimeDir = temporary
	if err := upgradeCoreConfig(ctx, &checkOptions, temporary); err != nil {
		return err
	}
	prepared, err := prepareRuntime(ctx, checkOptions, true)
	if err != nil {
		return err
	}
	// 相对路径仍以持久配置目录为准。
	return checkPreparedConfiguration(ctx, options, prepared)
}

// InitializeHost 在开放请求和调度之前恢复事务。仅开机读取 auto_start，热更新遵循停机前的意图。
func InitializeHost(ctx context.Context, options Options, reason string) error {
	if options.Platform == platform.Android && reason == "boot" {
		if err := newBootCompletedWaitCommand(ctx).Run(); err != nil {
			return fmt.Errorf("等待系统启动完成失败: %w", err)
		}
	}
	lock, err := waitLifecycleLock(ctx, options.StateFile)
	if err != nil {
		return err
	}
	defer lock.release()
	if err := paths.New(options.Home).CleanTemp(); err != nil {
		return err
	}
	if err := catalog.Recover(ctx, options.CatalogRoot); err != nil {
		return err
	}
	if err := recoverConfigApply(ctx, options); err != nil {
		return err
	}
	if err := upgradeCoreConfig(ctx, &options, ""); err != nil {
		return err
	}
	if options.Platform == platform.Windows {
		state, err := ReadServiceState(options.StateFile)
		if err != nil {
			return err
		}
		// 上一宿主未启动核心的失败保留在日志里，不应成为新宿主的当前状态。
		if state.State == "failed" && state.PID == 0 {
			if err := writeServiceState(options.StateFile, "stopped", 0, 0, 0, ""); err != nil {
				return err
			}
		}
	}
	start := reason == "resume"
	if reason == "boot" {
		config, err := moduleconfig.LoadModule(options.HostConfig)
		if err != nil {
			return err
		}
		start = config.AutoStart
	}
	if start && !service.ProcessRunning(options.SingBoxPath) {
		if reason == "resume" {
			reason = "recovery"
		}
		return startService(ctx, options, reason)
	}
	return nil
}

func serviceResult(ctx context.Context, options Options, action string) (ServiceResult, error) {
	status, err := service.ReadStatus(ctx, networkControlOptions(options))
	if err != nil {
		return ServiceResult{}, err
	}
	return ServiceResult{Action: action, Status: status}, nil
}

func validateLifecycleOptions(options Options) error {
	if err := options.validate(); err != nil {
		return err
	}
	for name, path := range map[string]string{
		"sing-box 二进制": options.SingBoxPath,
		"sing-box 主配置": paths.SingBoxConfig(options.SingBoxDir),
		"Catalog":      options.CatalogRoot,
	} {
		info, err := os.Stat(path)
		if err != nil {
			return fmt.Errorf("%s不可用: %w", name, err)
		}
		if name == "Catalog" && !info.IsDir() {
			return fmt.Errorf("%s不是目录: %s", name, path)
		}
		if name != "Catalog" && !info.Mode().IsRegular() {
			return fmt.Errorf("%s不是普通文件: %s", name, path)
		}
	}
	if _, err := os.Stat(options.InboundConfig); err != nil {
		return fmt.Errorf("入站配置不可用: %w", err)
	}
	return ensureLifecycleStateDir(options)
}

func ensureLifecycleStateDir(options Options) error {
	if err := os.MkdirAll(filepath.Dir(options.StateFile), 0o700); err != nil {
		return err
	}
	if err := os.Chmod(filepath.Dir(options.StateFile), 0o700); err != nil {
		return err
	}
	return os.MkdirAll(options.LogDir, 0o700)
}

func newSingBoxCommand(options Options, prepared PrepareResult) (*exec.Cmd, *os.File, error) {
	logPath, err := LogFile(options, "core")
	if err != nil {
		return nil, nil, err
	}
	logFile, err := logfile.OpenForProcess(logPath)
	if err != nil {
		return nil, nil, err
	}
	command := exec.Command(options.SingBoxPath, "run", "--disable-color", "-c", prepared.Config)
	command.Dir = options.SingBoxDir
	command.Stdout = logFile
	command.Stderr = logFile
	detachServiceCommand(command)
	return command, logFile, nil
}

func checkPreparedConfiguration(ctx context.Context, options Options, prepared PrepareResult) error {
	command := exec.CommandContext(ctx, options.SingBoxPath, "check", "--disable-color", "-c", prepared.Config)
	command.Dir = options.SingBoxDir
	if err := runCoreCheck(ctx, command, "sing-box 配置检查失败"); err != nil {
		return err
	}
	_, err := serviceapi.Load(prepared.Config)
	return err
}

func runCoreCheck(ctx context.Context, command *exec.Cmd, message string) error {
	var output configCheckOutput
	command.Stdout, command.Stderr = &output, &output
	if err := command.Run(); err != nil {
		message += ": "
		if cause := ctx.Err(); cause != nil {
			return &lifecycleFailure{"service.config_check_cancelled", message + cause.Error(), errors.Join(cause, err)}
		}
		reason := coreFailureLine(output.buffer.Bytes())
		if reason == "" {
			reason = logfile.RedactMessage(err.Error())
		}
		return &lifecycleFailure{"service.config_invalid", message + reason, err}
	}
	return nil
}

func serviceStartedAtMillis(ctx context.Context, options Options) (int64, error) {
	client, err := options.ServiceAPI.Client()
	if err != nil {
		return 0, err
	}
	defer client.Close()
	return probeStartedAt(ctx, client)
}

func probeStartedAt(ctx context.Context, client *serviceapi.Client) (int64, error) {
	requestContext, cancel := context.WithTimeout(ctx, 2*time.Second)
	defer cancel()
	startedAt, err := client.Ready(requestContext)
	if err != nil {
		return 0, err
	}
	if startedAt.UnixMilli <= 0 {
		return 0, errors.New("Service API 返回的启动时间无效")
	}
	return startedAt.UnixMilli, nil
}

func waitForServiceReady(ctx context.Context, options Options, pid int, timeout time.Duration, previousStartedAtMillis int64) (int64, error) {
	if err := ctx.Err(); err != nil {
		return 0, readyFailure(err)
	}
	active := options.ServiceAPI
	if active == nil {
		return 0, errors.New("缺少 Service API 运行配置")
	}
	candidate, err := serviceapi.Load(active.Config)
	if err != nil {
		return 0, readyFailure(err)
	}
	client, err := candidate.Client()
	if err != nil {
		return 0, readyFailure(err)
	}
	defer client.Close()
	probe, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()
	ticker := time.NewTicker(200 * time.Millisecond)
	defer ticker.Stop()
	var lastError error
	for {
		if !serviceProcessAlive(pid) {
			return 0, &lifecycleFailure{"service.core_exit", "sing-box 进程在就绪前退出", lastError}
		}
		if startedAt, err := probeStartedAt(probe, client); err == nil {
			if previousStartedAtMillis == 0 || startedAt != previousStartedAtMillis {
				active.Activate(candidate)
				return startedAt, nil
			}
			lastError = errUnchangedCore
		} else if lastError == nil || probe.Err() == nil {
			lastError = err
		}
		select {
		case <-probe.Done():
			if err := ctx.Err(); err != nil {
				return 0, readyFailure(err)
			}
			if !serviceProcessAlive(pid) {
				return 0, &lifecycleFailure{"service.core_exit", "sing-box 进程在就绪前退出", lastError}
			}
			failure := readyFailure(lastError)
			failure.message = "等待内核就绪超时，最后一次探测：" + failure.message
			return 0, failure
		case <-ticker.C:
		}
	}
}

var ErrForcedTermination = errors.New("sing-box 已强制终止，无法确认入站及路由清理，请重启设备后重试")

func terminateService(options Options, pid int) error {
	if pid <= 0 || !serviceProcessAlive(pid) {
		return nil
	}
	if err := signalServiceStop(pid); err != nil {
		return err
	}
	deadline := time.NewTimer(serviceStopTimeout)
	defer deadline.Stop()
	ticker := time.NewTicker(100 * time.Millisecond)
	defer ticker.Stop()
	for serviceProcessAlive(pid) {
		select {
		case <-deadline.C:
			logService(options, "WARN", "service.stop", "forced", "sing-box 未在限定时间内退出，改为强制终止")
			if err := signalServiceKill(pid); err != nil {
				return err
			}
			return errors.Join(ErrForcedTermination, waitServiceExit(pid, time.Second))
		case <-ticker.C:
		}
	}
	return nil
}

func waitServiceExit(pid int, timeout time.Duration) error {
	deadline := time.NewTimer(timeout)
	defer deadline.Stop()
	ticker := time.NewTicker(100 * time.Millisecond)
	defer ticker.Stop()
	for serviceProcessAlive(pid) {
		select {
		case <-deadline.C:
			return fmt.Errorf("sing-box 未在限定时间内退出: %d", pid)
		case <-ticker.C:
		}
	}
	return nil
}

func failServiceStart(options Options, pid int, startedAt int64, code, message string, cause error) error {
	if failure, ok := errors.AsType[*lifecycleFailure](cause); ok {
		code = failure.code
	}
	if message != "" {
		message += ": "
	}
	message = logfile.RedactMessage(message + cause.Error())
	var stopErr error
	if pid > 0 {
		stopErr = terminateServiceForStart(options, pid)
	}
	runtimeCleanupErr := cleanupRuntimeFiles(options)
	stateErr := writeServiceState(options.StateFile, "failed", int64(pid), startedAt, 0, message)
	var convergeErr error
	if stateErr != nil {
		if err := os.Remove(options.StateFile); err != nil && !os.IsNotExist(err) {
			convergeErr = fmt.Errorf("清理未收敛的服务状态失败: %w", err)
		}
	}
	logEventWithCode(options, "ERROR", "service", "service.start", "failed", code, "%s", message)
	if cleanupErr := errors.Join(stopErr, runtimeCleanupErr, stateErr, convergeErr); cleanupErr != nil {
		logEventWithCode(options, "WARN", "service", "service.start", "failed", "service.cleanup_failed", "启动失败后清理未完成: %v", cleanupErr)
	}
	return errors.Join(&lifecycleFailure{code, message, cause}, stopErr, stateErr, convergeErr)
}

func failServiceStateWrite(options Options, pid int, startedAt int64, state string, cause error) error {
	return failServiceStart(options, pid, startedAt, "service.state_write", fmt.Sprintf("写入 sing-box %s 状态失败", state), cause)
}

func restoreReloadState(options Options, pid int, startedAt int64, code string, cause error) error {
	if failure, ok := errors.AsType[*lifecycleFailure](cause); ok {
		code = failure.code
	}
	message := logfile.RedactMessage(cause.Error())
	stateErr := writeServiceState(options.StateFile, "failed", int64(pid), startedAt, 0, message)
	return errors.Join(&lifecycleFailure{code, "原位重载未完成: " + message, cause}, stateErr)
}

func cleanupRuntimeFiles(options Options) error {
	if options.ServiceAPI != nil {
		options.ServiceAPI.Activate(nil)
	}
	err := os.Remove(paths.RuntimeConfig(options.RuntimeDir))
	if os.IsNotExist(err) {
		return nil
	}
	return err
}

func logService(options Options, level, event, result, format string, args ...any) {
	logEvent(options, level, "service", event, result, format, args...)
}

func newBootCompletedWaitCommand(ctx context.Context) *exec.Cmd {
	return exec.CommandContext(ctx, "resetprop", "-w", "sys.boot_completed", "0")
}
