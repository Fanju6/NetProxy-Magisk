package httpapi

import (
	"context"
	"net/http"
	"strings"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/contract"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/module"
)

func (s *Server) listConfigs(_ context.Context, r *http.Request) (contract.Result, error) {
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	data, err := module.ListConfigs(s.options)
	return contract.Success("config.list", "sing-box 配置列表", data), err
}

func (s *Server) configTarget(r *http.Request) (string, error) {
	_, err := resourceQuery(r)
	if err != nil {
		return "", err
	}
	target := r.PathValue("target")
	if target == "" {
		return "", invalid("配置目标不能为空")
	}
	if _, err := module.ResolveConfig(s.options, target); err != nil {
		return "", invalid("配置目标无效")
	}
	return target, nil
}

func (s *Server) readConfig(_ context.Context, r *http.Request) (contract.Result, error) {
	target, err := s.configTarget(r)
	if err != nil {
		return contract.Result{}, err
	}
	data, err := module.ReadConfig(s.options, target)
	return contract.Success("config.read", "配置内容", data), err
}

func (s *Server) saveConfig(ctx context.Context, r *http.Request) (contract.Result, error) {
	return s.applyConfigContent(ctx, r, false)
}

func (s *Server) validateConfig(ctx context.Context, r *http.Request) (contract.Result, error) {
	return s.applyConfigContent(ctx, r, true)
}

func (s *Server) applyConfigContent(ctx context.Context, r *http.Request, validateOnly bool) (contract.Result, error) {
	target, err := s.configTarget(r)
	if err != nil {
		return contract.Result{}, err
	}
	var input struct {
		Revision string  `json:"revision"`
		Content  *string `json:"content"`
	}
	if err := decodeRequest(r, &input); err != nil {
		return contract.Result{}, err
	}
	if strings.TrimSpace(input.Revision) == "" || input.Content == nil {
		return contract.Result{}, invalid("必须提供读取时的 revision 与 content 字符串")
	}
	revision, err := module.ApplyConfigContent(ctx, s.options, target, []byte(*input.Content), validateOnly, input.Revision)
	action := "apply"
	if validateOnly {
		action = "validate"
	}
	return contract.Success("config."+action, "配置检查通过", map[string]string{"target": target, "revision": revision}), err
}
