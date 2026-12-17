package httpapi

import (
	"context"
	"net/http"
	"path/filepath"
	"strings"
	"time"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/catalog"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/contract"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/module"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/subscription"
)

func (s *Server) catalogSummaries(ctx context.Context) ([]catalog.GroupSummary, error) {
	groups, err := catalog.Scan(ctx, catalog.ScanOptions{
		Root: s.options.CatalogRoot, Type: "all", ProgressDir: s.options.ProgressDir,
	})
	if err != nil {
		return nil, err
	}
	data := make([]catalog.GroupSummary, 0, len(groups))
	for _, group := range groups {
		data = append(data, group.Group)
	}
	return data, nil
}

func (s *Server) readCatalog(ctx context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	data, err := s.catalogSummaries(ctx)
	return contract.Success("catalog.groups", "Catalog 分组快照", data), err
}

type resourceSubscriptionEdit struct {
	Name           *string            `json:"name"`
	URL            *string            `json:"url"`
	UserAgent      *string            `json:"user_agent"`
	HWID           *string            `json:"hwid"`
	CustomHeaders  *map[string]string `json:"custom_headers"`
	AutoUpdate     *bool              `json:"auto_update"`
	UpdateInterval *int64             `json:"update_interval_seconds"`
	UpdateViaProxy *string            `json:"update_via_proxy"`
	Include        *string            `json:"include"`
	Exclude        *string            `json:"exclude"`
	AllowInsecure  *bool              `json:"allow_insecure"`
	Timeout        *int64             `json:"download_timeout_seconds"`
}

func (s *Server) addLocalGroup(ctx context.Context, r *http.Request) (contract.Result, error) {
	var input struct {
		Name string `json:"name"`
	}
	if err := resourceDecode(r, &input); err != nil {
		return contract.Result{}, err
	}
	if !catalog.ValidProviderName(strings.TrimSpace(input.Name)) {
		return contract.Result{}, invalid("分组名称不能为空或包含斜线及控制字符")
	}
	id, err := module.CreateLocalGroup(ctx, s.options, input.Name)
	return contract.Success("catalog.created", "本地分组已创建", map[string]string{"id": id}), err
}

func (s *Server) addSubscription(ctx context.Context, r *http.Request) (contract.Result, error) {
	input := resourceSubscriptionEdit{}
	if err := resourceDecode(r, &input); err != nil {
		return contract.Result{}, err
	}
	if input.URL == nil || strings.TrimSpace(*input.URL) == "" {
		return contract.Result{}, invalid("订阅 URL 不能为空")
	}
	options := module.SubscriptionOptions{
		Options: s.options, AutoUpdate: true, UpdateInterval: 86400, IntervalSource: "user", UpdateViaProxy: "auto", Timeout: 60,
	}
	if input.Name != nil {
		options.Name = *input.Name
	}
	options.URL = *input.URL
	if input.UserAgent != nil {
		options.UserAgent = *input.UserAgent
	}
	if input.HWID != nil {
		options.HWID = *input.HWID
	}
	if input.CustomHeaders != nil {
		options.Headers = *input.CustomHeaders
	}
	if input.AutoUpdate != nil {
		options.AutoUpdate = *input.AutoUpdate
	}
	if input.UpdateInterval != nil {
		options.UpdateInterval = *input.UpdateInterval
	}
	if input.UpdateViaProxy != nil {
		options.UpdateViaProxy = *input.UpdateViaProxy
	}
	if input.Include != nil {
		options.Include = *input.Include
	}
	if input.Exclude != nil {
		options.Exclude = *input.Exclude
	}
	if input.AllowInsecure != nil {
		options.AllowInsecure = *input.AllowInsecure
	}
	if input.Timeout != nil {
		options.Timeout = *input.Timeout
	}
	ctx, cancel := context.WithTimeout(ctx, resourceDownloadBudget(options.Timeout))
	defer cancel()
	data, err := module.AddSubscription(ctx, options)
	return contract.Success("subscription.added", "订阅已添加", data), err
}

func (s *Server) subscriptionMetadata(ctx context.Context, r *http.Request) (catalog.Metadata, error) {
	id := r.PathValue("id")
	if err := resourceGroupID(id, false); err != nil {
		return catalog.Metadata{}, err
	}
	data, err := catalog.PrivateMetadata(ctx, s.options.CatalogRoot, id)
	if err != nil {
		return catalog.Metadata{}, err
	}
	if data.Type != "subscription" {
		return catalog.Metadata{}, &subscription.Error{Code: "subscription.read_only", Message: "目标不是 URL 订阅"}
	}
	if data.ID != id {
		return catalog.Metadata{}, &subscription.Error{Code: "subscription.metadata_read_failed", Message: "订阅元数据 ID 与分组不一致"}
	}
	return data, nil
}

// Only editor fields cross the transport boundary, never the complete on-disk metadata.
type groupSettings struct {
	ID             string            `json:"id"`
	Name           string            `json:"name"`
	URL            string            `json:"url"`
	UserAgent      string            `json:"user_agent"`
	HWID           string            `json:"hwid"`
	CustomHeaders  map[string]string `json:"custom_headers"`
	AutoUpdate     bool              `json:"auto_update"`
	UpdateInterval int64             `json:"update_interval_seconds"`
	IntervalSource string            `json:"interval_source"`
	UpdateViaProxy string            `json:"update_via_proxy"`
	Include        string            `json:"include"`
	Exclude        string            `json:"exclude"`
	AllowInsecure  bool              `json:"allow_insecure"`
	Timeout        int64             `json:"download_timeout_seconds"`
}

func (s *Server) groupSettings(ctx context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	m, err := s.subscriptionMetadata(ctx, r)
	return contract.Success("catalog.settings", "订阅设置", groupSettings{
		ID: m.ID, Name: m.Name, URL: m.URL, UserAgent: m.UserAgent, HWID: m.HWID, CustomHeaders: m.CustomHeaders,
		AutoUpdate: m.AutoUpdate, UpdateInterval: m.UpdateInterval, IntervalSource: m.IntervalSource, UpdateViaProxy: m.UpdateViaProxy,
		Include: m.Include, Exclude: m.Exclude, AllowInsecure: m.AllowInsecure, Timeout: m.Timeout,
	}), err
}

func (s *Server) showGroup(ctx context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	id := r.PathValue("id")
	if err := resourceGroupID(id, false); err != nil {
		return contract.Result{}, err
	}
	groups, err := catalog.Scan(ctx, catalog.ScanOptions{Root: s.options.CatalogRoot, GroupID: id, ProgressDir: s.options.ProgressDir, WithNodes: true})
	if err != nil {
		return contract.Result{}, err
	}
	if len(groups) == 0 {
		return contract.Result{}, &contract.Error{Code: "subscription.not_found", Message: "订阅不存在", HTTPStatus: http.StatusNotFound}
	}
	return contract.Success("catalog.group", "订阅详情", groups[0]), nil
}

func (s *Server) editSubscription(ctx context.Context, r *http.Request) (contract.Result, error) {
	var input resourceSubscriptionEdit
	if err := resourceDecode(r, &input); err != nil {
		return contract.Result{}, err
	}
	metadata, err := s.subscriptionMetadata(ctx, r)
	if err != nil {
		return contract.Result{}, err
	}
	timeout := metadata.Timeout
	if input.Timeout != nil {
		timeout = *input.Timeout
	}
	ctx, cancel := context.WithTimeout(ctx, resourceDownloadBudget(timeout))
	defer cancel()
	data, err := module.EditSubscription(ctx, s.options, metadata.ID, subscription.EditOptions{
		Name: input.Name, URL: input.URL, UserAgent: input.UserAgent, HWID: input.HWID, CustomHeaders: input.CustomHeaders,
		AutoUpdate: input.AutoUpdate, UpdateInterval: input.UpdateInterval, UpdateViaProxy: input.UpdateViaProxy,
		Include: input.Include, Exclude: input.Exclude, AllowInsecure: input.AllowInsecure, Timeout: input.Timeout,
	})
	return contract.Success("subscription.edited", "订阅设置已更新", data), err
}

func (s *Server) removeGroup(ctx context.Context, r *http.Request) (contract.Result, error) {
	if err := resourceEmptyRequest(r); err != nil {
		return contract.Result{}, err
	}
	id := r.PathValue("id")
	if err := resourceGroupID(id, false); err != nil {
		return contract.Result{}, err
	}
	kind, err := module.RemoveGroup(ctx, s.options, id)
	if kind == "subscription" {
		return contract.Success("subscription.removed", "订阅已删除", map[string]string{"id": id}), err
	}
	return contract.Success("catalog.removed", "资源分组已删除", map[string]string{"id": id}), err
}

func (s *Server) updateSubscription(ctx context.Context, r *http.Request) (contract.Result, error) {
	if err := resourceEmptyRequest(r); err != nil {
		return contract.Result{}, err
	}
	metadata, err := s.subscriptionMetadata(ctx, r)
	if err != nil {
		return contract.Result{}, err
	}
	ctx, cancel := context.WithTimeout(ctx, resourceDownloadBudget(metadata.Timeout))
	defer cancel()
	data, err := module.UpdateSubscription(ctx, s.options, metadata.ID)
	return contract.Success("subscription.updated", "订阅更新完成", data), err
}

func (s *Server) updateAllSubscriptions(ctx context.Context, r *http.Request) (contract.Result, error) {
	if err := resourceEmptyRequest(r); err != nil {
		return contract.Result{}, err
	}
	data, err := module.UpdateAllSubscriptions(ctx, s.options)
	return contract.Success("subscription.updated_all", "全部订阅更新完成", data), err
}

func (s *Server) subscriptionHistory(ctx context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	metadata, err := s.subscriptionMetadata(ctx, r)
	if err != nil {
		return contract.Result{}, err
	}
	data, err := subscription.LoadHistory(filepath.Join(s.options.CatalogRoot, metadata.ID, "history.jsonl"))
	return contract.Success("subscription.history", "订阅更新历史", data), err
}

func (s *Server) subscriptionProgress(ctx context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	metadata, err := s.subscriptionMetadata(ctx, r)
	if err != nil {
		return contract.Result{}, err
	}
	summary, err := catalog.ReadGroupSummary(ctx, s.options.CatalogRoot, metadata.ID, s.options.ProgressDir)
	return contract.Success("subscription.progress", "订阅更新进度", map[string]any{"id": metadata.ID, "progress": summary.Progress}), err
}

func (s *Server) cancelSubscription(ctx context.Context, r *http.Request) (contract.Result, error) {
	if err := resourceEmptyRequest(r); err != nil {
		return contract.Result{}, err
	}
	metadata, err := s.subscriptionMetadata(ctx, r)
	if err != nil {
		return contract.Result{}, err
	}
	requested, err := subscription.RequestCancel(s.options.CatalogRoot, metadata.ID, s.options.ProgressDir)
	return contract.Success("subscription.cancel_requested", subscription.CancelMessage(requested), map[string]any{"id": metadata.ID, "requested": requested}), err
}

// 代理下载失败可再直连一次，随后仍需给校验与事务收尾保留预算。
func resourceDownloadBudget(seconds int64) time.Duration {
	if seconds <= 0 {
		seconds = 60
	}
	if seconds >= int64((resourceSubscriptionTimeout-resourceWriteTimeout)/(2*time.Second)) {
		return resourceSubscriptionTimeout
	}
	return 2*time.Duration(seconds)*time.Second + resourceWriteTimeout
}
