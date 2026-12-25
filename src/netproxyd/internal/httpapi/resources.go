package httpapi

import (
	"context"
	"net/http"
	"net/url"
	"slices"
	"strconv"
	"strings"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/contract"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/host"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/worker"
)

const (
	resourceReadTimeout         = 30 * time.Second
	resourceWriteTimeout        = 120 * time.Second
	resourceSubscriptionTimeout = 10 * time.Minute
	resourceMaxLogLines         = 2000
)

func (s *Server) registerResources() {
	s.route("GET /api/v1/updates/latest", resourceReadTimeout, true, s.latestRelease)
	s.route("GET /api/v1/service", resourceReadTimeout, false, s.readService)
	for _, action := range []string{"start", "stop", "restart", "reload", "check"} {
		s.route("POST /api/v1/service/"+action, resourceWriteTimeout, action != "stop", func(ctx context.Context, r *http.Request) (contract.Result, error) {
			if err := resourceEmptyRequest(r); err != nil {
				return contract.Result{}, err
			}
			data, err := host.ManageService(ctx, s.options, action)
			return contract.Success("service."+action, "服务操作完成", data), err
		})
	}
	s.route("POST /api/v1/catalog/local-groups", resourceWriteTimeout, true, s.addLocalGroup)
	s.route("GET /api/v1/catalog/groups", resourceReadTimeout, false, s.readCatalog)
	s.route("GET /api/v1/policy-groups", resourceReadTimeout, false, s.readPolicyGroups)
	s.route("POST /api/v1/policy-groups/select", resourceWriteTimeout, false, s.selectPolicyGroup)
	s.route("POST /api/v1/policy-groups/delay", resourceWriteTimeout, true, s.requestPolicyDelay)
	s.route("GET /api/v1/nodes", resourceReadTimeout, false, s.readNodes)
	s.route("GET /api/v1/nodes/detail", resourceReadTimeout, false, s.readNode)
	s.route("GET /api/v1/nodes/export", resourceReadTimeout, false, s.exportNode)
	s.route("POST /api/v1/nodes", resourceWriteTimeout, true, s.addNode)
	s.route("PUT /api/v1/nodes", resourceWriteTimeout, true, s.editNode)
	s.route("DELETE /api/v1/nodes", resourceWriteTimeout, true, s.removeNode)
	s.route("POST /api/v1/nodes/import", resourceWriteTimeout, true, s.importNodes)
	s.route("GET /api/v1/mode", resourceReadTimeout, false, s.readMode)
	s.route("PUT /api/v1/mode", resourceWriteTimeout, true, s.saveMode)
	s.route("POST /api/v1/catalog/groups", resourceSubscriptionTimeout, true, s.addSubscription)
	s.route("GET /api/v1/catalog/groups/{id}", resourceReadTimeout, false, s.showGroup)
	s.route("GET /api/v1/catalog/groups/{id}/settings", resourceReadTimeout, false, s.groupSettings)
	s.route("PATCH /api/v1/catalog/groups/{id}", resourceSubscriptionTimeout, true, s.editSubscription)
	s.route("DELETE /api/v1/catalog/groups/{id}", resourceWriteTimeout, true, s.removeGroup)
	s.route("POST /api/v1/catalog/groups/{id}/update", resourceSubscriptionTimeout, true, s.updateSubscription)
	s.route("POST /api/v1/catalog/update", resourceSubscriptionTimeout, true, s.updateAllSubscriptions)
	s.route("GET /api/v1/catalog/groups/{id}/progress", resourceReadTimeout, false, s.subscriptionProgress)
	s.route("POST /api/v1/catalog/groups/{id}/cancel", resourceReadTimeout, false, s.cancelSubscription)
	s.route("GET /api/v1/configs", resourceReadTimeout, false, s.listConfigs)
	s.route("GET /api/v1/configs/{target}", resourceReadTimeout, false, s.readConfig)
	s.route("PUT /api/v1/configs/{target}", resourceWriteTimeout, true, s.saveConfig)
	s.route("POST /api/v1/configs/{target}/validate", resourceWriteTimeout, true, s.validateConfig)
	if s.options.Platform == platform.Android || s.options.Platform == platform.Windows {
		s.route("GET /api/v1/network/wifi", resourceReadTimeout, false, s.listWiFi)
	}
	if s.options.Platform == platform.Android {
		s.route("GET /api/v1/app-policy", resourceReadTimeout, false, s.readAppPolicy)
	}
	if s.options.Platform.Desktop() {
		s.route("GET /api/v1/desktop/apps", resourceReadTimeout, false, s.listDesktopApps)
	}
	if s.options.Platform != platform.Windows {
		s.route("POST /api/v1/diagnostics/ebpf", resourceWriteTimeout, true, s.probeEBPF)
	}
	s.route("GET /api/v1/logs", resourceReadTimeout, false, s.readLogs)
	s.route("DELETE /api/v1/logs", resourceReadTimeout, false, s.clearLogs)
}

func (s *Server) readService(ctx context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	data, err := host.ManageService(ctx, s.options, "status")
	return contract.Success("service.status", "服务状态", data.Status), err
}

func (s *Server) readMode(ctx context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	data, err := host.ReadMode(ctx, s.options)
	return contract.Success("mode.current", "当前出站模式", data), err
}

func (s *Server) saveMode(ctx context.Context, r *http.Request) (contract.Result, error) {
	var input struct {
		Mode string `json:"mode"`
	}
	if err := resourceDecode(r, &input); err != nil {
		return contract.Result{}, err
	}
	if strings.TrimSpace(input.Mode) == "" {
		return contract.Result{}, invalid("出站模式不能为空")
	}
	data, err := host.ApplyMode(ctx, s.options, input.Mode)
	return contract.Success("mode.changed", "默认出站模式已保存", data), err
}

func (s *Server) listDesktopApps(ctx context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	names, err := s.processes(ctx)
	return contract.Success("desktop.apps", "可选应用", names), err
}

func (s *Server) listWiFi(ctx context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	data, err := worker.SavedWiFiNetworks(ctx)
	return contract.Success("network.wifi_list", "已保存 Wi-Fi", map[string]any{"ssids": data}), err
}

func (s *Server) readAppPolicy(_ context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	data, err := host.LoadAppPolicy(s.options.InboundConfig)
	return contract.Success("app.list", "分应用代理配置", data), err
}

func (s *Server) probeEBPF(ctx context.Context, r *http.Request) (contract.Result, error) {
	input := struct {
		Mode string `json:"mode"`
		Raw  bool   `json:"raw"`
	}{Mode: "configured"}
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	if r.Body != nil && r.Body != http.NoBody {
		if err := decodeRequest(r, &input); err != nil {
			return contract.Result{}, err
		}
	}
	if !slices.Contains([]string{"configured", "all", "local", "shared"}, input.Mode) {
		return contract.Result{}, invalid("eBPF 检查模式应为 configured、all、local 或 shared")
	}
	data, err := host.ProbeEBPF(ctx, s.options, input.Mode, input.Raw)
	return contract.Success("ebpf.status", "eBPF 能力检查完成", data), err
}

func (s *Server) readLogs(_ context.Context, r *http.Request) (contract.Result, error) {
	query, err := resourceQuery(r, "kind", "lines")
	if err != nil {
		return contract.Result{}, err
	}
	kind, err := resourceLogKind(query)
	if err != nil {
		return contract.Result{}, err
	}
	lines := 200
	if query.Has("lines") {
		lines, err = strconv.Atoi(query.Get("lines"))
		if err != nil || lines <= 0 || lines > resourceMaxLogLines {
			return contract.Result{}, invalid("日志行数必须在 1 到 2000 之间")
		}
	}
	data, err := host.ReadLog(s.options, kind, lines)
	return contract.Success("logs.show", "日志内容", data), err
}

func (s *Server) clearLogs(_ context.Context, r *http.Request) (contract.Result, error) {
	if err := resourceEmptyBody(r); err != nil {
		return contract.Result{}, err
	}
	query, err := resourceQuery(r, "kind")
	if err != nil {
		return contract.Result{}, err
	}
	kind, err := resourceLogKind(query)
	if err != nil {
		return contract.Result{}, err
	}
	err = host.ClearLog(s.options, kind)
	return contract.Success("logs.cleared", "日志已清空", map[string]string{"kind": kind}), err
}

func resourceLogKind(query url.Values) (string, error) {
	kind := "service"
	if query.Has("kind") {
		kind = query.Get("kind")
	}
	if kind != "service" && kind != "core" {
		return "", invalid("日志类型应为 service 或 core")
	}
	return kind, nil
}
