package host

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"os"
	"path/filepath"
	"slices"
	"strings"

	moduleconfig "github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/inbound"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/service"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/worker"
	"github.com/sagernet/sing-box/option"
)

var (
	configProcessRunning = service.ProcessRunning
	configReload         = reloadAppliedConfig
	configRestoreReload  = reloadConfigSnapshot
	configStop           = StopService
	configStart          = startAppliedConfig
	configFindProcess    = service.FindProcess
	configStartedAt      = serviceStartedAtMillis
)

// ConfigDocument 是配置工作台可见的文件摘要。
type ConfigDocument struct {
	ID       string `json:"id"`
	Filename string `json:"filename"`
	Category string `json:"category"`
	Editable bool   `json:"editable"`
	Section  string `json:"section,omitempty"`
}

var ErrConfigConflict = errors.New("配置已被修改，请重新加载后再保存")

var configSections = []string{
	"log", "dns", "ntp", "certificate", "certificate_providers",
	"http_clients", "network_namespaces", "endpoints", "inbounds", "outbounds",
	"providers", "route", "services", "experimental",
}

func configSection(target string) string {
	if section, found := strings.CutPrefix(target, "netproxy/"); found && (section == "api" || section == "wifi" || section == "auto_start" || section == "traffic_statistics") {
		return section
	}
	if section, found := strings.CutPrefix(target, "inbound/"); found && (section == "backend" || section == "root_policy" || section == "app" || section == "ebpf" || section == "tun") {
		return section
	}
	section, hasPrefix := strings.CutPrefix(target, "singbox/")
	if hasPrefix && slices.Contains(configSections, section) {
		return section
	}
	return ""
}

// ListConfigs 返回所有可管理的配置文件，不读取运行时 JSON 内容。
func ListConfigs(options Options) ([]ConfigDocument, error) {
	if err := options.validate(); err != nil {
		return nil, err
	}
	result := make([]ConfigDocument, 0)
	result = append(result, ConfigDocument{ID: "inbound", Filename: "inbound.json", Category: "inbound", Editable: true})
	sections := []string{"backend", "root_policy", "app", "ebpf", "tun"}
	if options.Platform == platform.Linux {
		sections = []string{"backend", "app", "ebpf", "tun"}
	} else if options.Platform == platform.Windows {
		sections = []string{"app", "tun"}
	}
	for _, section := range sections {
		result = append(result, ConfigDocument{ID: "inbound/" + section, Filename: section, Category: "inbound", Editable: true, Section: section})
	}
	if _, err := os.Stat(paths.SingBoxConfig(options.SingBoxDir)); err == nil {
		result = append(result, ConfigDocument{ID: "singbox/config.json", Filename: "config.json", Category: "config", Editable: true})
		for _, section := range configSections {
			result = append(result, ConfigDocument{ID: "singbox/" + section, Filename: section, Category: "config", Editable: true, Section: section})
		}
	} else if !os.IsNotExist(err) {
		return nil, err
	}
	info, err := os.Stat(paths.RuntimeConfig(options.RuntimeDir))
	if err != nil && !os.IsNotExist(err) {
		return nil, err
	}
	if err == nil && info.Mode().IsRegular() {
		result = append(result, ConfigDocument{
			ID: "runtime/" + paths.RuntimeConfigName, Filename: paths.RuntimeConfigName, Category: "runtime", Editable: false,
		})
	}
	return result, nil
}

// ReadConfig 读取一个配置文件并保留原始文本。
func ReadConfig(options Options, target string) (map[string]string, error) {
	path, err := ResolveConfig(options, target)
	if err != nil {
		return nil, err
	}
	content, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	// 运行配置可在服务重载期间读取，不能返回本次登录的临时密钥。
	if strings.HasPrefix(target, "runtime/") && bytes.Contains(content, []byte(`"auth_key"`)) {
		content, err = withTailscaleKey(content, "")
		if err != nil {
			return nil, err
		}
	}
	if section := configSection(target); section != "" {
		object, err := configObject(content)
		if err != nil {
			return nil, err
		}
		content, err = sectionContent(object, section)
		if err != nil {
			return nil, err
		}
	}
	return map[string]string{"target": target, "content": string(content), "revision": configRevision(content)}, nil
}

func configRevision(content []byte) string {
	return fmt.Sprintf("%x", sha256.Sum256(content))
}

func configObject(content []byte) (map[string]jsontext.Value, error) {
	var object map[string]jsontext.Value
	if err := json.Unmarshal(content, &object); err != nil {
		return nil, fmt.Errorf("配置必须是有效 JSON 对象: %w", err)
	}
	if object == nil {
		return nil, errors.New("配置必须是 JSON 对象，不能为 null")
	}
	return object, nil
}

func sectionContent(object map[string]jsontext.Value, section string) ([]byte, error) {
	fragment := make(map[string]jsontext.Value)
	if value, exists := object[section]; exists {
		fragment[section] = value
	}
	return json.Marshal(fragment, json.Deterministic(true), jsontext.WithIndent("  "))
}

func prepareConfigEdit(current, replacement []byte, section, expectedRevision string) ([]byte, string, error) {
	var object map[string]jsontext.Value
	var err error
	if section != "" {
		object, err = configObject(current)
		if err != nil {
			return nil, "", err
		}
		if expectedRevision != "" {
			current, err = sectionContent(object, section)
			if err != nil {
				return nil, "", err
			}
		}
	}
	if expectedRevision != "" && configRevision(current) != expectedRevision {
		return nil, "", ErrConfigConflict
	}
	if section == "" {
		return replacement, configRevision(replacement), nil
	}
	fragment, err := configObject(replacement)
	if err != nil {
		return nil, "", err
	}
	for key := range fragment {
		if key != section {
			return nil, "", fmt.Errorf("当前编辑器只允许修改 %s，不能包含 %s", section, key)
		}
	}
	replacement, err = json.Marshal(fragment, json.Deterministic(true), jsontext.WithIndent("  "))
	if err != nil {
		return nil, "", err
	}
	if value, exists := fragment[section]; exists {
		object[section] = value
	} else {
		delete(object, section)
	}
	merged, err := json.Marshal(object, json.Deterministic(true), jsontext.WithIndent("  "))
	return merged, configRevision(replacement), err
}

// ApplyConfig 读取调用方指定文件，再复用内容入口应用配置。
func ApplyConfig(ctx context.Context, options Options, target, source string, validateOnly bool, expectedRevision string) (revision string, err error) {
	contentEntry := false
	defer func() {
		if !contentEntry && err != nil {
			logConfigApply(options, validateOnly, err)
		}
	}()
	if _, err = ResolveConfig(options, target); err != nil {
		return "", err
	}
	if strings.HasPrefix(target, "runtime/") {
		return "", errors.New("运行时配置只读")
	}
	replacement, err := os.ReadFile(source)
	if err != nil {
		return "", fmt.Errorf("配置内容文件不存在: %w", err)
	}
	contentEntry = true
	return ApplyConfigContent(ctx, options, target, replacement, validateOnly, expectedRevision)
}

func logConfigApply(options Options, validateOnly bool, err error) {
	event := "config.apply"
	message := "配置保存"
	if validateOnly {
		event = "config.validate"
		message = "配置校验"
	}
	logOperation(options, "config", event, message, false, err)
}

// ApplyConfigContent 通过候选文件、校验和原子替换应用原始配置内容。
func ApplyConfigContent(ctx context.Context, options Options, target string, replacement []byte, validateOnly bool, expectedRevision string) (revision string, err error) {
	defer func() { logConfigApply(options, validateOnly, err) }()
	destination, err := ResolveConfig(options, target)
	if err != nil {
		return "", err
	}
	if strings.HasPrefix(target, "runtime/") {
		return "", errors.New("运行时配置只读")
	}
	if err := os.MkdirAll(filepath.Dir(destination), 0o700); err != nil {
		return "", err
	}
	if err := options.validate(); err != nil {
		return "", err
	}
	options, release, err := lockConfigApply(ctx, options, destination, validateOnly)
	if err != nil {
		return "", err
	}
	defer release()
	return applyConfigLocked(ctx, options, target, destination, replacement, validateOnly, expectedRevision)
}

func lockConfigApply(ctx context.Context, options Options, destination string, validateOnly bool) (Options, func(), error) {
	var lifecycle *lifecycleLock
	var err error
	if !validateOnly {
		lifecycle, err = waitLifecycleLock(ctx, options.StateFile)
		if err != nil {
			return options, nil, err
		}
		if err := recoverConfigApply(ctx, options); err != nil {
			lifecycle.release()
			return options, nil, err
		}
	}
	options, release, err := lockConfigFiles(ctx, options, destination, options.HostConfig, options.InboundConfig, paths.SingBoxConfig(options.SingBoxDir))
	if err != nil {
		if lifecycle != nil {
			lifecycle.release()
		}
		return options, nil, err
	}
	return options, func() {
		release()
		if lifecycle != nil {
			lifecycle.release()
		}
	}, nil
}

func applyConfigLocked(ctx context.Context, options Options, target, destination string, replacement []byte, validateOnly bool, expectedRevision string) (string, error) {
	// 锁内读取最新主配置后只替换目标分区，不能把客户端的整份旧快照写回。
	section := configSection(target)
	var current []byte
	inboundTarget := target == "inbound" || strings.HasPrefix(target, "inbound/")
	hostTarget := target == "netproxy" || strings.HasPrefix(target, "netproxy/")
	if section != "" || expectedRevision != "" || inboundTarget {
		var err error
		current, err = os.ReadFile(destination)
		if err != nil {
			return "", err
		}
	}
	if (inboundTarget || hostTarget) && section != "" {
		fragment, err := configObject(replacement)
		if err != nil {
			return "", err
		}
		value, found := fragment[section]
		if !found || bytes.Equal(bytes.TrimSpace(value), []byte("null")) {
			return "", errors.New("配置分区必需，不能删除或设置为 null")
		}
	}
	content, revision, err := prepareConfigEdit(current, replacement, section, expectedRevision)
	if err != nil {
		return "", err
	}
	if target == "singbox/outbounds" {
		if err := validateRemovedRouteGroups(current, content); err != nil {
			return "", err
		}
	}
	candidate, err := os.CreateTemp(filepath.Dir(destination), ".config-candidate-")
	if err != nil {
		return "", err
	}
	candidatePath := candidate.Name()
	defer os.Remove(candidatePath)
	_, err = candidate.Write(content)
	if err == nil && !validateOnly {
		err = candidate.Sync()
	}
	if err := errors.Join(err, candidate.Close()); err != nil {
		return "", err
	}
	var moduleConfig moduleconfig.HostConfig
	if inboundTarget {
		err = validateInboundTree(ctx, options, candidatePath, content, section)
	} else if hostTarget {
		moduleConfig, err = moduleconfig.ParseModule(content)
	} else {
		if section == "" {
			if _, err := configObject(content); err != nil {
				return "", err
			}
		}
		err = validateSingBoxTree(ctx, options, candidatePath)
	}
	if err != nil {
		return "", err
	}
	if validateOnly {
		return revision, nil
	}
	applyRuntime := true
	switchBackend := false
	transactionOptions := options
	var repairedBackend string
	if hostTarget {
		previous, previousErr := moduleconfig.LoadModule(destination)
		if previousErr == nil {
			applyRuntime = !previous.WiFi.Equal(moduleConfig.WiFi)
		}
	}
	if inboundTarget {
		previous, previousErr := inbound.ParseFor(current, options.Platform)
		if previousErr != nil && section != "" {
			return "", previousErr
		}
		next, parseErr := inbound.ParseFor(content, options.Platform)
		if parseErr != nil {
			return "", parseErr
		}
		if previousErr == nil {
			oldEffective, effectiveErr := previous.EffectiveContent()
			if effectiveErr != nil {
				return "", effectiveErr
			}
			newEffective, effectiveErr := next.EffectiveContent()
			if effectiveErr != nil {
				return "", effectiveErr
			}
			applyRuntime = !bytes.Equal(oldEffective, newEffective)
			switchBackend = previous.Backend != next.Backend
		} else {
			// 事务仍备份原目标；候选仅提供已校验结构，不能从损坏模板猜测旧后端。
			transactionOptions.InboundConfig = candidatePath
			if configProcessRunning(options.SingBoxPath) {
				repairedBackend, err = confirmedConfigBackend(ctx, options)
				if err != nil {
					return "", err
				}
				switchBackend = repairedBackend != next.Backend
			}
		}
		if previousErr == nil && configProcessRunning(options.SingBoxPath) {
			state, stateErr := ReadServiceState(options.StateFile)
			if stateErr != nil {
				return "", stateErr
			}
			if state.ActiveBackend != "" {
				switchBackend = state.ActiveBackend != next.Backend
				applyRuntime = applyRuntime || switchBackend
			}
		}
	}
	transaction, err := beginConfigApply(transactionOptions, destination)
	if err != nil {
		return "", err
	}
	if transactionOptions.InboundConfig != options.InboundConfig && transaction.journal.WasRunning {
		if repairedBackend == "" || transaction.journal.Backend != repairedBackend {
			return "", errors.Join(errors.New("无法确认旧 sing-box 实例，拒绝修复运行中的入站配置"), transaction.rollback())
		}
	}
	if !applyRuntime {
		transaction.journal.Action = "none"
	}
	if switchBackend && transaction.journal.WasRunning {
		transaction.journal.Action = "switch"
	}
	if err := transaction.writeJournal(); err != nil {
		return "", errors.Join(err, transaction.rollback())
	}
	if transaction.journal.Action == "switch" {
		if err := transaction.setPhase("switch_started"); err != nil {
			return "", errors.Join(err, transaction.rollback())
		}
		if err := configStop(ctx, options); err != nil {
			return "", rollbackConfigApply(options, transaction, err)
		}
	}
	if err := os.Rename(candidatePath, destination); err != nil {
		return "", rollbackConfigApply(options, transaction, err)
	}
	if err := transaction.setPhase("static_replaced"); err != nil {
		return "", rollbackConfigApply(options, transaction, fmt.Errorf("记录配置应用阶段失败: %w", err))
	}
	if !transaction.journal.WasRunning || !applyRuntime {
		if err := transaction.commit(); err != nil {
			return "", errors.Join(fmt.Errorf("提交配置事务失败: %w", err), transaction.rollback())
		}
		if hostTarget {
			options.moduleApplied(moduleConfig)
		}
		return revision, nil
	}
	apply := configReload
	if transaction.journal.Action == "switch" {
		apply = configStart
	}
	reload := func(applyContext context.Context, applyOptions Options) error {
		if transaction.journal.Action == "mode" {
			transaction.journal.Action = "reload"
		}
		if applyOptions.networkEvaluation != nil {
			transaction.journal.Mode = applyOptions.networkEvaluation.RuntimeMode
		}
		if err := transaction.setPhase("reload_started"); err != nil {
			return err
		}
		return apply(applyContext, applyOptions)
	}
	var applyErr error
	if hostTarget {
		previousMode, modeErr := service.ReadRuntimeMode(ctx, networkControlOptions(options))
		if modeErr != nil {
			return "", rollbackConfigApply(options, transaction, modeErr)
		}
		transaction.journal.Mode, transaction.journal.Action = previousMode, "mode"
		if err := transaction.setPhase("mode_started"); err != nil {
			return "", rollbackConfigApply(options, transaction, err)
		}
		_, applyErr = applyConfiguredNetwork(ctx, options, reload)
	} else {
		applyErr = reload(ctx, options)
	}
	if applyErr != nil {
		return "", rollbackConfigApply(options, transaction, fmt.Errorf("配置应用失败: %w", applyErr))
	}
	if hostTarget {
		// revision 对应锁内最终内容。
		applied, err := ReadConfig(options, target)
		if err != nil {
			return "", rollbackAfterCommitFailure(ctx, options, transaction, err)
		}
		revision = applied["revision"]
	}
	if err := transaction.commit(); err != nil {
		return "", rollbackAfterCommitFailure(ctx, options, transaction, err)
	}
	if hostTarget {
		options.moduleApplied(moduleConfig)
	}
	return revision, nil
}

// 在配置锁内按提交顺序更新宿主，不因统计开关变更重载内核。
func (options Options) moduleApplied(config moduleconfig.HostConfig) {
	if options.SetTrafficStatistics != nil {
		options.SetTrafficStatistics(config.TrafficStatistics)
	}
	_ = worker.Wake(WorkerOptions(options))
}

func confirmedConfigBackend(ctx context.Context, options Options) (string, error) {
	state, err := ReadServiceState(options.StateFile)
	if err != nil {
		return "", err
	}
	if state.State != "ready" || state.PID <= 0 || state.CoreStartedAtMillis <= 0 ||
		(state.ActiveBackend != "ebpf" && state.ActiveBackend != "tun") ||
		configFindProcess(options.SingBoxPath, int(state.PID)) != int(state.PID) {
		return "", errors.New("无法确认旧 sing-box 实例，拒绝修复运行中的入站配置")
	}
	startedAt, err := configStartedAt(ctx, options)
	if err != nil {
		return "", fmt.Errorf("确认旧 sing-box 实例失败: %w", err)
	}
	if startedAt != state.CoreStartedAtMillis {
		return "", errors.New("sing-box 启动身份与记录不一致，拒绝修复运行中的入站配置")
	}
	return state.ActiveBackend, nil
}

func rollbackAfterCommitFailure(ctx context.Context, options Options, transaction *configApplyTransaction, commitErr error) error {
	return rollbackConfigApply(options, transaction, fmt.Errorf("提交配置事务失败: %w", commitErr))
}

func validateInboundTree(ctx context.Context, options Options, candidate string, content []byte, section string) error {
	if options.Platform.Desktop() || section == "backend" || section == "root_policy" || section == "app" {
		if _, err := inbound.ParseFor(content, options.Platform); err != nil {
			return err
		}
	} else if err := inbound.Validate(content, section); err != nil {
		return err
	}
	temporary, err := paths.New(options.Home).CheckDir()
	if err != nil {
		return err
	}
	defer os.RemoveAll(temporary)
	checkOptions := options
	checkOptions.RuntimeDir = temporary
	checkOptions.InboundConfig = candidate
	prepared, err := Prepare(ctx, checkOptions)
	if err != nil {
		return err
	}
	return checkPreparedConfiguration(ctx, checkOptions, prepared)
}

func prepareManagedConfig(options Options, config *inbound.Config) error {
	content, err := os.ReadFile(paths.SingBoxConfig(options.SingBoxDir))
	if err != nil {
		return err
	}
	object, err := configObject(content)
	if err != nil {
		return err
	}
	if raw, exists := object["log"]; exists {
		var log option.LogOptions
		if err := json.Unmarshal(raw, &log); err != nil {
			return fmt.Errorf("日志配置无效: %w", err)
		}
		if log.Output != "" && log.Output != "stderr" {
			return errors.New(`log.output 必须为 "stderr"；核心日志由模块统一写入 logs/sing-box.log`)
		}
	}
	var configured []struct {
		Type string `json:"type"`
		Tag  string `json:"tag"`
	}
	if raw, exists := object["inbounds"]; exists {
		if err := json.Unmarshal(raw, &configured); err != nil {
			return err
		}
	}
	for _, entry := range configured {
		if entry.Type == "ebpf" || entry.Type == "tun" || entry.Tag == inbound.Tag {
			return &inbound.ValidationError{Diagnostics: []inbound.Diagnostic{{Level: "error", Code: "inbound.static_conflict", Field: "inbounds", Message: "主配置不能重复定义受管 eBPF/TUN 入站或占用 netproxy-in 标签"}}}
		}
	}
	if config.Backend == "ebpf" && object["endpoints"] != nil {
		var endpoints []struct {
			Type         string `json:"type"`
			Tag          string `json:"tag"`
			AcceptRoutes bool   `json:"accept_routes"`
		}
		if err := json.Unmarshal(object["endpoints"], &endpoints); err != nil {
			return err
		}
		for _, endpoint := range endpoints {
			if endpoint.Type == "tailscale" && endpoint.Tag == serviceapi.TailscaleTag {
				return config.CaptureTailnet(endpoint.AcceptRoutes)
			}
		}
	}
	if config.Backend != "tun" {
		return nil
	}
	var route struct {
		AutoDetectInterface bool          `json:"auto_detect_interface"`
		DefaultInterface    string        `json:"default_interface"`
		DefaultMark         option.FwMark `json:"default_mark"`
	}
	if raw, exists := object["route"]; exists {
		if err := json.Unmarshal(raw, &route); err != nil {
			return err
		}
	}
	if !route.AutoDetectInterface && route.DefaultInterface == "" {
		return &inbound.ValidationError{Diagnostics: []inbound.Diagnostic{{Level: "error", Code: "tun.interface_required", Field: "route", Message: "TUN 需要 route.auto_detect_interface 或 route.default_interface 防止出口回环"}}}
	}
	if !config.RedirectEnabled() {
		return nil
	}
	if route.DefaultMark != 0 {
		return tunRoutingMarkConflict("route.default_mark")
	}
	for _, key := range []string{"outbounds", "endpoints", "http_clients"} {
		if raw, exists := object[key]; exists {
			var entries []jsontext.Value
			if err := json.Unmarshal(raw, &entries); err != nil {
				return err
			}
			for _, entry := range entries {
				if err := validateTUNDialerMark(entry, key+".routing_mark"); err != nil {
					return err
				}
			}
		}
	}
	if raw, exists := object["dns"]; exists {
		var dns struct {
			Servers []jsontext.Value `json:"servers"`
		}
		if err := json.Unmarshal(raw, &dns); err != nil {
			return err
		}
		for _, entry := range dns.Servers {
			if err := validateTUNDialerMark(entry, "dns.servers.routing_mark"); err != nil {
				return err
			}
		}
	}
	if raw, exists := object["ntp"]; exists {
		if err := validateTUNDialerMark(raw, "ntp.routing_mark"); err != nil {
			return err
		}
	}
	return nil
}

func validateTUNDialerMark(content []byte, field string) error {
	var dialer struct {
		RoutingMark option.FwMark `json:"routing_mark"`
	}
	if err := json.Unmarshal(content, &dialer); err != nil {
		return err
	}
	if dialer.RoutingMark != 0 {
		return tunRoutingMarkConflict(field)
	}
	return nil
}

func tunRoutingMarkConflict(field string) error {
	// 上游在首次拨号才执行冲突检查，check 通过不能证明此组合可运行。
	return &inbound.ValidationError{Diagnostics: []inbound.Diagnostic{{Level: "error", Code: "tun.routing_mark_conflict", Field: field, Message: "TUN auto_redirect 不能与 default_mark 或 routing_mark 同时使用"}}}
}

// validateSingBoxTree 在临时配置树中检查候选静态配置，避免直接覆盖用户正在使用的文件。
func validateSingBoxTree(ctx context.Context, options Options, candidate string) error {
	temporary, err := paths.New(options.Home).CheckDir()
	if err != nil {
		return err
	}
	defer os.RemoveAll(temporary)
	if err := copyDirectory(paths.SingBoxRulesDir(options.SingBoxDir), paths.SingBoxRulesDir(temporary)); err != nil {
		return err
	}
	candidatePath := paths.SingBoxConfig(temporary)
	if err := copyFile(candidatePath, candidate, 0o600); err != nil {
		return err
	}
	checkOptions := options
	checkOptions.RuntimeDir = filepath.Join(temporary, "runtime")
	checkOptions.SingBoxDir = temporary
	prepared, err := Prepare(ctx, checkOptions)
	if err != nil {
		return err
	}
	return checkPreparedConfiguration(ctx, checkOptions, prepared)
}

func copyDirectory(source, destination string) error {
	info, err := os.Stat(source)
	if os.IsNotExist(err) {
		return nil
	}
	if err != nil {
		return err
	}
	if !info.IsDir() {
		return fmt.Errorf("不是配置目录: %s", source)
	}
	return filepath.WalkDir(source, func(path string, entry fs.DirEntry, walkErr error) error {
		if walkErr != nil {
			return walkErr
		}
		relative, err := filepath.Rel(source, path)
		if err != nil {
			return err
		}
		target := filepath.Join(destination, relative)
		if entry.IsDir() {
			return os.MkdirAll(target, 0o700)
		}
		if !entry.Type().IsRegular() {
			return fmt.Errorf("规则资源不是普通文件: %s", path)
		}
		return copyFile(target, path, 0o600)
	})
}

// ResolveConfig 将客户端配置 ID 安全解析为模块内文件。
func ResolveConfig(options Options, target string) (string, error) {
	if options.Platform.Desktop() {
		switch target {
		case "inbound/backend", "inbound/ebpf":
			if options.Platform == platform.Windows {
				return "", errors.New("Windows 仅支持 TUN")
			}
		case "inbound/root_policy":
			return "", errors.New("桌面端不支持此配置分区")
		}
	}
	switch target {
	case "netproxy", "netproxy/api", "netproxy/wifi", "netproxy/auto_start", "netproxy/traffic_statistics":
		return options.HostConfig, nil
	case "inbound", "inbound/backend", "inbound/root_policy", "inbound/app", "inbound/ebpf", "inbound/tun":
		return options.InboundConfig, nil
	case "singbox/config.json":
		return paths.SingBoxConfig(options.SingBoxDir), nil
	}
	if configSection(target) != "" {
		return paths.SingBoxConfig(options.SingBoxDir), nil
	}
	if target == "runtime/"+paths.RuntimeConfigName {
		return paths.RuntimeConfig(options.RuntimeDir), nil
	}
	return "", errors.New("不支持的配置目标")
}

func copyFile(destination, source string, mode fs.FileMode) error {
	in, err := os.Open(source)
	if err != nil {
		return err
	}
	defer in.Close()
	out, err := os.OpenFile(destination, os.O_WRONLY|os.O_CREATE|os.O_TRUNC, mode)
	if err != nil {
		return err
	}
	_, err = io.Copy(out, in)
	return errors.Join(err, out.Chmod(mode), out.Close())
}
