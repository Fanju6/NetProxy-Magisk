package inbound

import (
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"os"
	"slices"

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
		Backend string         `json:"backend"`
		TUN     jsontext.Value `json:"tun"`
	}
	if err := json.Unmarshal(content, &document, json.RejectUnknownMembers(true)); err != nil {
		return Config{}, validationError("inbound.config_invalid", "", "桌面端入站配置仅支持 backend 和 tun: "+err.Error())
	}
	config := Config{Backend: document.Backend, TUN: document.TUN, target: target}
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
