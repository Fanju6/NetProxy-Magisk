package host

import (
	"context"
	"errors"
	"fmt"
	"net/url"
	"strings"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/catalog"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/provider"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/service"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/subscription"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/worker"
)

// SubscriptionOptions 描述订阅业务的公共路径和 Service 适配器。
type SubscriptionOptions struct {
	Options
	Name           string
	URL            string
	UserAgent      string
	HWID           string
	Headers        map[string]string
	AutoUpdate     bool
	UpdateInterval int64
	IntervalSource string
	UpdateViaProxy string
	Include        string
	Exclude        string
	AllowInsecure  bool
	Timeout        int64
}

// AddSubscription 创建订阅并立即执行一次验证更新。
func AddSubscription(ctx context.Context, options SubscriptionOptions) (result subscription.Result, err error) {
	defer func() {
		logOperation(options.Options, "subscription", "subscription.add", "订阅添加", result.Persisted, err)
	}()
	if options.URL == "" {
		return subscription.Result{}, errors.New("订阅 URL 不能为空")
	}
	if err := subscription.ValidateSettings(options.UpdateInterval, options.UpdateViaProxy, options.Timeout); err != nil {
		return subscription.Result{}, err
	}
	groupID, err := initializeSubscription(ctx, options)
	if err != nil {
		return subscription.Result{}, err
	}
	workerOptions := WorkerOptions(options.Options)
	// 分组初始化已经提交；首次下载失败时也必须向客户端报告设置已持久化。
	workerOptions.PersistedBeforeUpdate = true
	if strings.TrimSpace(options.Name) == "" {
		workerOptions.GuardProviderCommit = ProviderCommitGuard(options.Options, true)
	}
	return worker.UpdateGroup(ctx, workerOptions, groupID, time.Now(), nil)
}

func initializeSubscription(ctx context.Context, options SubscriptionOptions) (string, error) {
	name := strings.TrimSpace(options.Name)
	if name == "" {
		name = hostName(options.URL)
	}
	return initializeGroup(ctx, options.Options, catalog.GroupOptions{Name: name, Type: "subscription", URL: options.URL, UserAgent: options.UserAgent, HWID: options.HWID, CustomHeaders: options.Headers, AutoUpdate: options.AutoUpdate, UpdateInterval: options.UpdateInterval, IntervalSource: options.IntervalSource, UpdateViaProxy: options.UpdateViaProxy, Include: options.Include, Exclude: options.Exclude, AllowInsecure: options.AllowInsecure, Timeout: options.Timeout})
}

func CreateLocalGroup(ctx context.Context, options Options, name string) (string, error) {
	name = strings.TrimSpace(name)
	if name == "" {
		return "", errors.New("本地分组名称不能为空")
	}
	return initializeGroup(ctx, options, catalog.GroupOptions{Name: name, Type: "local"})
}

func initializeGroup(ctx context.Context, options Options, group catalog.GroupOptions) (string, error) {
	base, release, err := lockCatalogChange(ctx, options)
	if err != nil {
		return "", err
	}
	defer release()
	config, err := readCatalogConfig(base)
	if err != nil {
		return "", err
	}
	names, err := nativeResourceTags(config)
	if err != nil {
		return "", err
	}
	groupID, err := catalog.NewGroupID(ctx, base.CatalogRoot)
	if err != nil {
		return "", err
	}
	group.Root, group.GroupID, group.ReservedNames = base.CatalogRoot, groupID, names
	return groupID, catalog.InitializeGroup(ctx, group)
}

// UpdateSubscription 执行指定订阅更新并处理更新后的运行时副作用。
func UpdateSubscription(ctx context.Context, options Options, query string) (result subscription.Result, err error) {
	defer func() {
		message := "订阅更新"
		switch {
		case result.NotModified:
			message = "订阅内容未变化"
		case result.Persisted:
			message = fmt.Sprintf("订阅更新：已保存 %d 个节点", result.NodeCount)
		}
		if err == nil && result.RuntimeSynced {
			message += "，已核对内核成员"
		} else if err == nil && !result.NotModified && result.RuntimeSyncState == subscription.RuntimeSyncNotRunning {
			message += "，服务未运行"
		}
		logOperation(options, "subscription", "subscription.update", message, result.Persisted, err)
	}()
	groupID, err := catalog.ResolveGroup(ctx, options.CatalogRoot, query)
	if err != nil {
		return subscription.Result{}, err
	}
	return worker.UpdateGroup(ctx, WorkerOptions(options), groupID, time.Now(), nil)
}

// EditSubscription 保存订阅编辑，并将需要变更的运行时状态交给 Worker 应用。
func EditSubscription(ctx context.Context, options Options, query string, edit subscription.EditOptions) (result subscription.EditResult, err error) {
	defer func() {
		logOperation(options, "subscription", "subscription.edit", "订阅编辑", result.Persisted, err)
	}()
	groupID, err := catalog.ResolveGroup(ctx, options.CatalogRoot, query)
	if err != nil {
		return subscription.EditResult{}, err
	}
	edit.Root = options.CatalogRoot
	edit.GroupID = groupID
	edit.ProgressDir = options.ProgressDir
	edit.DeferUpdate = true
	if edit.Now.IsZero() {
		edit.Now = time.Now()
	}
	edited, err := editSubscriptionSettings(ctx, options, edit)
	if err != nil {
		return edited, err
	}
	if !edited.RequiresUpdate {
		if !configProcessRunning(options.SingBoxPath) {
			if err := subscription.RecordRuntimeSyncNotRunning(ctx, options.CatalogRoot, groupID, edit.Now); err != nil {
				return edited, err
			}
			edited.RuntimeSynced = false
			edited.RuntimeSyncState = subscription.RuntimeSyncNotRunning
		}
		return edited, nil
	}

	workerOpts := WorkerOptions(options)
	workerOpts.ProxyURL = edit.ProxyURL
	workerOpts.FallbackDirect = edit.FallbackDirect
	workerOpts.PersistedBeforeUpdate = true
	updated, err := worker.UpdateGroup(ctx, workerOpts, groupID, edit.Now, nil)
	// 更新失败不撤销已保存的订阅设置，未提交候选时沿用旧节点信息。
	if err != nil && !updated.Persisted {
		edited.Persisted = true
		return edited, err
	}
	edited.NodeCount = updated.NodeCount
	if updated.Revision != 0 {
		edited.Revision = updated.Revision
	}
	edited.StructureChanged = updated.StructureChanged
	edited.NotModified = updated.NotModified
	edited.Persisted = updated.Persisted
	edited.RuntimeSynced = updated.RuntimeSynced
	edited.RuntimeSyncState = updated.RuntimeSyncState
	edited.RuntimeSyncPending = updated.RuntimeSyncPending
	return edited, err
}

func editSubscriptionSettings(ctx context.Context, options Options, edit subscription.EditOptions) (subscription.EditResult, error) {
	if edit.Name == nil {
		return subscription.Edit(ctx, edit)
	}
	options, release, err := lockCatalogChange(ctx, options)
	if err != nil {
		return subscription.EditResult{}, err
	}
	defer release()
	config, err := readCatalogConfig(options)
	if err != nil {
		return subscription.EditResult{}, err
	}
	edit.ReservedNames, err = nativeResourceTags(config)
	if err != nil {
		return subscription.EditResult{}, err
	}
	groups, err := readPolicyReferences(config)
	if err != nil {
		return subscription.EditResult{}, err
	}
	change := resourceChange{options: options, id: edit.GroupID}
	edit.BeforeRename = func(old catalog.Metadata) error {
		if err := validateProviderReferences(config, groups, old.Name, nil); err != nil {
			return err
		}
		if old.NodeCount == 0 {
			return nil
		}
		return change.begin()
	}
	result, editErr := subscription.Edit(ctx, edit)
	_, err = change.finish(ctx, "subscription", catalog.MutationResult{}, editErr)
	if change.transaction != nil {
		if err != nil && change.transaction.journal.Phase == "rolled_back" {
			return subscription.EditResult{}, err
		}
		if err == nil {
			result.RuntimeSynced = true
			result.RuntimeSyncState = subscription.RuntimeSyncApplied
			result.RuntimeSyncPending = false
		}
	}
	return result, err
}

// UpdateAllSubscriptions 按 Catalog 顺序更新全部订阅。
func UpdateAllSubscriptions(ctx context.Context, options Options) (result worker.Summary, err error) {
	defer func() {
		if len(result.Updated)+len(result.Failed) == 0 {
			logOperation(options, "subscription", "subscription.update-all", "全部订阅更新", false, err)
			return
		}
		message := fmt.Sprintf("已完成 %d 个，失败 %d 个", len(result.Updated), len(result.Failed))
		if err == nil {
			logEvent(options, "INFO", "subscription", "subscription.update-all", "success", "%s", message)
		} else {
			level, outcome := "ERROR", "failed"
			if len(result.Updated) > 0 {
				level, outcome = "WARN", "partial"
			}
			code, reason := operationFailure(err)
			logEventWithCode(options, level, "subscription", "subscription.update-all", outcome, code, "%s；首个错误：%s", message, reason)
		}
	}()
	ids, err := catalog.GroupIDs(ctx, options.CatalogRoot, "subscription")
	if err != nil {
		return worker.Summary{}, err
	}
	summary := worker.Summary{Updated: []string{}, Failed: []string{}}
	var firstUpdateErr error
	persistedFailed := []string{}
	for _, id := range ids {
		if item, updateErr := worker.UpdateGroup(ctx, WorkerOptions(options), id, time.Now(), nil); updateErr != nil {
			if item.Persisted {
				persistedFailed = append(persistedFailed, id)
			}
			summary.Failed = append(summary.Failed, id)
			if firstUpdateErr == nil {
				firstUpdateErr = updateErr
			}
		} else {
			summary.Updated = append(summary.Updated, id)
		}
	}
	if firstUpdateErr == nil {
		return summary, nil
	}
	data := map[string]any{"updated": summary.Updated, "failed": summary.Failed, "persisted_failed": persistedFailed}
	code, reason := "subscription.update_failed", "订阅更新失败"
	if problem, ok := errors.AsType[*subscription.Error](firstUpdateErr); ok {
		code, reason = problem.Code, problem.Message
		if details, ok := problem.Data.(map[string]any); ok {
			for _, key := range []string{"stage", "status_code"} {
				if v, ok := details[key]; ok {
					data[key] = v
				}
			}
		}
	}
	if len(summary.Updated) == 0 && len(persistedFailed) == 0 {
		data["persisted"] = false
	}
	return summary, &subscription.Error{Code: code, Message: fmt.Sprintf("订阅更新：成功 %d 个，失败 %d 个；%s", len(summary.Updated), len(summary.Failed), reason), Data: data}
}

func WorkerOptions(options Options) worker.Options {
	workerOptions := worker.Options{
		Root:                options.CatalogRoot,
		ProgressDir:         options.ProgressDir,
		TransferContext:     options.TransferContext,
		PIDFile:             options.WorkerPIDFile,
		LogFile:             options.WorkerLogFile,
		HostConfig:          options.HostConfig,
		APIConfig:           paths.New(options.Home).APIConfig(),
		SingBoxPath:         options.SingBoxPath,
		ServiceAPI:          options.ServiceAPI,
		NetworkWatchEnabled: options.Platform == platform.Android,
		GuardProviderCommit: ProviderCommitGuard(options, false),
		SyncCatalog: func(ctx context.Context, groupID string, structureChanged bool) (string, bool, error) {
			return SyncCatalog(ctx, options, groupID, structureChanged)
		},
		Now: time.Now,
		NetworkEvaluate: func(ctx context.Context, networkType, ssid string) error {
			_, err := EvaluateNetwork(ctx, options, networkType, ssid)
			return err
		},
	}
	if options.Telemetry != nil {
		workerOptions.Telemetry = options.Telemetry
		workerOptions.CoreRunning = func() bool {
			state, err := ReadServiceState(options.StateFile)
			return err == nil && state.State == "ready" && state.PID > 0 && service.FindProcess(options.SingBoxPath, int(state.PID)) == int(state.PID)
		}
	}
	return workerOptions
}

// RemoveGroup 仅在原生引用仍有效时删除资源分组。
func RemoveGroup(ctx context.Context, options Options, groupID string) (kind string, err error) {
	deleted := false
	defer func() { logOperation(options, "catalog", "catalog.remove", "资源分组删除", deleted, err) }()
	options, release, err := lockCatalogChange(ctx, options)
	if err != nil {
		return "", err
	}
	defer release()
	meta, err := catalog.PrivateMetadata(ctx, options.CatalogRoot, groupID)
	if err != nil {
		return "", err
	}
	if meta.ID != groupID || (meta.Type != "local" && meta.Type != "subscription") {
		return "", errors.New("资源分组无效")
	}
	change := resourceChange{options: options, id: groupID}
	mutationErr := catalog.DeleteGroupWithGuard(ctx, options.CatalogRoot, groupID, func() error {
		return change.validate(provider.Document{}, true)
	})
	component := meta.Type
	if component == "local" {
		component = "node"
	}
	_, err = change.finish(ctx, component, catalog.MutationResult{}, mutationErr)
	deleted = mutationErr == nil && (change.transaction == nil || change.transaction.journal.Phase != "rolled_back")
	return meta.Type, err
}

func hostName(rawURL string) string {
	parsed, err := url.Parse(rawURL)
	if err != nil {
		return ""
	}
	return parsed.Hostname()
}
