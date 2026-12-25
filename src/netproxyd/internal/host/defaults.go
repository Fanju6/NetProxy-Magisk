package host

import (
	"crypto/rand"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"errors"
	"os"
	"path/filepath"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

// DefaultConfig 仅从安装目录加载已知模板，首次安装和管理页重置使用同一份默认值。
func DefaultConfig(defaults string, target platform.OS, id string) ([]byte, error) {
	var path string
	switch id {
	case "netproxy", "netproxy/wifi":
		path = "config/netproxy.json"
	case "inbound":
		path = "inbound/" + string(target) + ".json"
	case "singbox/config.json":
		path = "config/singbox/config.json"
	default:
		return nil, errors.New("无此默认配置")
	}
	data, err := os.ReadFile(filepath.Join(defaults, path))
	if err != nil {
		return nil, err
	}
	if id == "singbox/config.json" && target.Desktop() {
		return DesktopMainConfig(data, rand.Text())
	}
	if id == "netproxy/wifi" {
		obj, err := configObject(data)
		if err != nil {
			return nil, err
		}
		return sectionContent(obj, "wifi")
	}
	return data, nil
}

// DesktopMainConfig 为桌面内核的两个控制接口设置同一随机密钥。
func DesktopMainConfig(content []byte, secret string) ([]byte, error) {
	var root map[string]jsontext.Value
	if err := json.Unmarshal(content, &root); err != nil {
		return nil, err
	}
	var experimental map[string]any
	if err := json.Unmarshal(root["experimental"], &experimental); err != nil {
		return nil, err
	}
	clash, ok := experimental["clash_api"].(map[string]any)
	if !ok {
		return nil, errors.New("缺少默认 Clash API 配置")
	}
	clash["secret"] = secret
	var services []map[string]any
	if err := json.Unmarshal(root["services"], &services); err != nil {
		return nil, err
	}
	for _, service := range services {
		if service["type"] == "api" {
			service["secret"] = secret
		}
	}
	var err error
	root["experimental"], err = json.Marshal(experimental, json.Deterministic(true))
	if err != nil {
		return nil, err
	}
	root["services"], err = json.Marshal(services, json.Deterministic(true))
	if err != nil {
		return nil, err
	}
	return json.Marshal(root, json.Deterministic(true), jsontext.WithIndent("  "))
}
