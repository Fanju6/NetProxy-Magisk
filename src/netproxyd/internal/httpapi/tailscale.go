package httpapi

import (
	"context"
	"net/http"
	"strings"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/contract"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/host"
)

func (s *Server) tailscale(ctx context.Context, r *http.Request) (contract.Result, error) {
	unavailable := &contract.Error{Code: "tailscale.unavailable", Message: "无法访问 Tailscale，请确认已启用组网并启动服务"}
	if r.Method == http.MethodPost && r.Body != nil && r.Body != http.NoBody {
		var input struct {
			Key *string `json:"auth_key"`
		}
		if err := resourceDecode(r, &input); err != nil {
			return contract.Result{}, err
		}
		if input.Key != nil {
			key := strings.TrimSpace(*input.Key)
			if !strings.HasPrefix(key, "tskey-auth-") || len(key) <= len("tskey-auth-") || len(key) > 4096 || strings.ContainsAny(key, " \r\n\t") {
				return contract.Result{}, invalid("请填写有效的 Tailscale 认证密钥")
			}
			if err := host.LoginTailscale(ctx, s.options, key); err != nil {
				return contract.Result{}, unavailable
			}
			return tailscaleAccepted(), nil
		}
	} else if err := resourceEmptyRequest(r); err != nil {
		return contract.Result{}, err
	}
	client, err := s.activity.Connect(ctx)
	if err != nil {
		return contract.Result{}, unavailable
	}
	defer client.Close()
	if r.Method == http.MethodGet {
		status, err := client.Tailscale(ctx)
		if err != nil {
			return contract.Result{}, unavailable
		}
		return contract.Success("tailscale.status", "组网状态", status), nil
	}
	login := r.Method == http.MethodPost
	if err := client.TailscaleSession(ctx, login); err != nil {
		return contract.Result{}, unavailable
	}
	return tailscaleAccepted(), nil
}

func tailscaleAccepted() contract.Result {
	return contract.Success("tailscale.session", "已提交组网会话操作", map[string]bool{"accepted": true})
}
