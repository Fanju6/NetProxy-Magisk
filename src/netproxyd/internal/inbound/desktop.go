package inbound

import (
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"os"
	"slices"
	"strings"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

// LoadFor 根据目标平台读取受管入站。
func LoadFor(path string, target platform.OS) (Config, error) {
	if !target.Desktop() {
		return Load(path)
	}
	content, err := os.ReadFile(path)
	if err != nil {
		return Config{}, err
	}
	return ParseFor(content, target)
}

func ParseFor(content []byte, target platform.OS) (Config, error) {
	if !target.Desktop() {
		return Parse(content)
	}
	var document struct {
		App     jsontext.Value `json:"app"`
		EBPF    jsontext.Value `json:"ebpf"`
		Backend string         `json:"backend"`
		TUN     jsontext.Value `json:"tun"`
	}
	if err := json.Unmarshal(content, &document, json.RejectUnknownMembers(true)); err != nil {
		return Config{}, validationError("inbound.config_invalid", "", "桌面端入站配置无效: "+err.Error())
	}
	if target == platform.Windows && document.EBPF != nil {
		return Config{}, validationError("inbound.config_invalid", "ebpf", "Windows 不支持 eBPF")
	}
	config := Config{Backend: document.Backend, TUN: document.TUN, EBPF: document.EBPF, target: target}
	if document.App != nil {
		if err := json.Unmarshal(document.App, &config.App, json.RejectUnknownMembers(true)); err != nil {
			return Config{}, validationError("inbound.config_invalid", "app", err.Error())
		}
		app := config.App
		if (app.Mode != "blacklist" && app.Mode != "whitelist") || app.ProxyApps == nil || app.BypassApps == nil {
			return Config{}, validationError("inbound.app_mode_invalid", "app", "请指定名单模式与应用列表")
		}
		for _, names := range [][]string{app.ProxyApps, app.BypassApps} {
			for _, name := range names {
				if strings.TrimSpace(name) == "" || strings.ContainsAny(name, "/\\\x00\r\n") {
					return Config{}, validationError("inbound.config_invalid", "app", "请使用可执行文件名，不要填写路径")
				}
			}
		}
	}
	if config.EBPF != nil || config.Backend == "ebpf" {
		if err := config.validateSection("ebpf"); err != nil {
			return Config{}, err
		}
	}
	if err := config.validateOuter(); err != nil {
		return Config{}, err
	}
	if err := config.validateSection("tun"); err != nil {
		return Config{}, err
	}
	return config, nil
}

// TUNFields 是受管 TUN 的附加白名单；nil 表示直接使用内核原生字段。
func TUNFields(target platform.OS) []string {
	if !target.Desktop() {
		return nil
	}
	fields := []string{"type", "tag", "auto_route", "strict_route", "address", "interface_name", "mtu",
		"dns_mode", "dns_address", "udp_timeout", "route_address", "route_exclude_address"}
	if target.AutoRedirect() {
		fields = append(fields, "auto_redirect")
	}
	return fields
}

func validateDesktopFields(target platform.OS, fields map[string]jsontext.Value) error {
	allowed := TUNFields(target)
	for field := range fields {
		if !slices.Contains(allowed, field) {
			return validationError("tun.unsupported_field", "tun."+field, "桌面端 TUN 暂不支持字段: "+field)
		}
	}
	return nil
}
