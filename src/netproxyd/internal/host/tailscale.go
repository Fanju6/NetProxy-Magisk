package host

import (
	"context"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"errors"
	"os"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
)

// LoginTailscale 在生命周期锁内确认端点未登录，避免用新密钥替换已连接的账号。
func LoginTailscale(ctx context.Context, options Options, key string) error {
	options, release, err := lockConfigApply(ctx, options, options.HostConfig, false)
	if err != nil {
		return err
	}
	defer release()
	client, err := options.ServiceAPI.Client()
	if err != nil {
		return err
	}
	defer client.Close()
	status, err := client.Tailscale(ctx)
	if err != nil {
		return err
	}
	switch status.State {
	case "NeedsLogin", "Starting", "Stopped":
		return reloadTransaction(ctx, options, key)
	default:
		return errors.New("请先退出当前 Tailscale 账号")
	}
}

// Service API 仅支持交互式重新认证。密钥只供这次重载读取，不进入主配置或事务快照。
func stageTailscaleKey(path, key string) (func() error, error) {
	content, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	temporary, err := withTailscaleKey(content, key)
	if err != nil {
		return nil, err
	}
	if err := writeConfigAtomic(path, temporary, 0o600); err != nil {
		return nil, err
	}
	return func() error { return writeConfigAtomic(path, content, 0o600) }, nil
}

func withTailscaleKey(content []byte, key string) ([]byte, error) {
	doc, err := configObject(content)
	if err != nil {
		return nil, err
	}
	var endpoints []map[string]jsontext.Value
	if doc["endpoints"] != nil {
		if err := json.Unmarshal(doc["endpoints"], &endpoints); err != nil {
			return nil, err
		}
	}
	for _, ep := range endpoints {
		if string(ep["type"]) != `"tailscale"` || string(ep["tag"]) != `"`+serviceapi.TailscaleTag+`"` {
			continue
		}
		if key == "" {
			delete(ep, "auth_key")
		} else {
			if ep["control_url"] != nil || ep["auth_key"] != nil {
				return nil, errors.New("不能向自定义 Tailscale 端点提交密钥")
			}
			ep["auth_key"], err = json.Marshal(key)
			if err != nil {
				return nil, err
			}
		}
		doc["endpoints"], err = json.Marshal(endpoints, json.Deterministic(true))
		if err != nil {
			return nil, err
		}
		return json.Marshal(doc, json.Deterministic(true), jsontext.WithIndent("  "))
	}
	if key == "" {
		return content, nil
	}
	return nil, errors.New("未启用受管 Tailscale 端点")
}
