package host

import (
	"context"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"fmt"
	"os"
	"path/filepath"
	"strings"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
)

func writeEffectiveConfig(ctx context.Context, defaults, singBoxDir, destination string, inbounds []jsontext.Value, providers []jsontext.Value) error {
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
	for key, entries := range map[string][]jsontext.Value{
		"inbounds": inbounds, "providers": providers,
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
