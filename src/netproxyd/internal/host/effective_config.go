package host

import (
	"context"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"fmt"
	"os"
	"path/filepath"
	"strings"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/inbound"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
)

func writeEffectiveConfig(ctx context.Context, defaults, singBoxDir, destination string, runtime inbound.Runtime, providers []jsontext.Value) error {
	content, err := os.ReadFile(paths.SingBoxConfig(singBoxDir))
	if err != nil {
		return err
	}
	document, err := configObject(content)
	if err != nil {
		return err
	}
	if err := resolveBundledRules(document, defaults); err != nil {
		return err
	}
	if err := validateConfiguredCatalogProviders(document, providers); err != nil {
		return err
	}
	if runtime.ProcessPolicy != nil {
		if err := applyProcessPolicy(document, *runtime.ProcessPolicy); err != nil {
			return err
		}
	}
	for key, entries := range map[string][]jsontext.Value{
		"inbounds": runtime.Inbounds, "providers": providers,
	} {
		if err := appendConfigEntries(document, key, entries); err != nil {
			return err
		}
	}
	content, err = json.Marshal(document, json.Deterministic(true), jsontext.WithIndent("  "))
	if err != nil {
		return err
	}
	if err := ctx.Err(); err != nil {
		return err
	}
	return writeConfigAtomic(destination, append(content, '\n'), 0o600)
}

// 仅映射内置远程规则的预置路径，不改写用户的其他相对路径或静态 JSON。
func resolveBundledRules(document map[string]jsontext.Value, defaults string) error {
	if defaults == "" || document["route"] == nil {
		return nil
	}
	route, err := configObject(document["route"])
	if err != nil || route["rule_set"] == nil {
		return err
	}
	var rules []map[string]jsontext.Value
	if err := json.Unmarshal(route["rule_set"], &rules); err != nil {
		return err
	}
	changed := false
	for _, rule := range rules {
		var path string
		if rule["initial_path"] == nil || json.Unmarshal(rule["initial_path"], &path) != nil || !strings.HasPrefix(path, "./rules/remote/") {
			continue
		}
		if !filepath.IsLocal(strings.TrimPrefix(path, "./rules/remote/")) || !bundledRuleExists(defaults, path, rule["tag"]) {
			continue
		}
		rule["initial_path"], err = json.Marshal(filepath.Join(defaults, path))
		if err != nil {
			return err
		}
		changed = true
	}
	if !changed {
		return nil
	}
	route["rule_set"], err = json.Marshal(rules, json.Deterministic(true))
	if err != nil {
		return err
	}
	document["route"], err = json.Marshal(route, json.Deterministic(true))
	return err
}

// 仅改运行时副本：名单外的流量直连，保留受管 DNS 与用户自建入站的路由。
func applyProcessPolicy(document map[string]jsontext.Value, policy inbound.AppPolicy) error {
	whitelist := policy.Mode == "whitelist"
	names := policy.BypassApps
	if whitelist {
		names = policy.ProxyApps
	} else if len(names) == 0 {
		return nil
	}
	var outbounds []struct {
		Type string `json:"type"`
		Tag  string `json:"tag"`
	}
	if err := json.Unmarshal(document["outbounds"], &outbounds); err != nil {
		return err
	}
	var direct string
	for _, outbound := range outbounds {
		if outbound.Type == "direct" && outbound.Tag != "" {
			direct = outbound.Tag
			if direct == "direct" {
				break
			}
		}
	}
	if direct == "" {
		return fmt.Errorf("桌面应用代理需要一个有标签的 direct 出站")
	}
	conditions := []map[string]any{{"inbound": inbound.Tag}, {"port": 53, "invert": true}}
	if len(names) != 0 {
		conditions = append(conditions, map[string]any{"process_name": names, "invert": whitelist})
	}
	rule, err := json.Marshal(map[string]any{"type": "logical", "mode": "and", "rules": conditions,
		"action": "route", "outbound": direct}, json.Deterministic(true))
	if err != nil {
		return err
	}
	route := make(map[string]jsontext.Value)
	if raw, ok := document["route"]; ok {
		if err = json.Unmarshal(raw, &route); err != nil {
			return err
		}
	}
	if route == nil {
		return fmt.Errorf("route 必须是 JSON 对象")
	}
	var rules []jsontext.Value
	if raw, ok := route["rules"]; ok {
		if err = json.Unmarshal(raw, &rules); err != nil {
			return err
		}
	}
	route["rules"], err = json.Marshal(append([]jsontext.Value{rule}, rules...))
	if err != nil {
		return err
	}
	document["route"], err = json.Marshal(route, json.Deterministic(true))
	return err
}

func bundledRuleExists(defaults, path string, tag jsontext.Value) bool {
	tags := []string{""}
	if strings.Contains(path, "{tag}") {
		if json.Unmarshal(tag, &tags) != nil {
			var single string
			if json.Unmarshal(tag, &single) != nil {
				return false
			}
			tags = []string{single}
		}
	}
	for _, name := range tags {
		if name != "" && !filepath.IsLocal(name) {
			return false
		}
		info, err := os.Stat(filepath.Join(defaults, strings.ReplaceAll(path, "{tag}", name)))
		if err != nil || !info.Mode().IsRegular() {
			return false
		}
	}
	return len(tags) > 0
}

// 只追加受管数组，保留原生配置及其顺序。
func appendConfigEntries(document map[string]jsontext.Value, key string, managed []jsontext.Value) error {
	if len(managed) == 0 {
		return nil
	}
	var entries []jsontext.Value
	if raw, ok := document[key]; ok {
		if err := json.Unmarshal(raw, &entries); err != nil {
			return fmt.Errorf("invalid %s: %w", key, err)
		}
	}
	content, err := json.Marshal(append(entries, managed...))
	if err != nil {
		return err
	}
	document[key] = content
	return nil
}
