package inbound

import (
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"os"

	"github.com/Fanju6/NetProxy-Magisk/src/netproxyd/internal/platform"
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

func validateDesktopFields(target platform.OS, fields map[string]jsontext.Value) error {
	for field := range fields {
		if field == "auto_redirect" && target.AutoRedirect() {
			continue
		}
		switch field {
		case "type", "tag", "auto_route", "strict_route", "address", "interface_name", "mtu",
			"dns_mode", "dns_address", "udp_timeout", "route_address", "route_exclude_address":
		default:
			return validationError("tun.unsupported_field", "tun."+field, "桌面端 TUN 暂不支持字段: "+field)
		}
	}
	return nil
}
