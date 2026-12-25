package host

import (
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
	if id == "netproxy/wifi" {
		obj, err := configObject(data)
		if err != nil {
			return nil, err
		}
		return sectionContent(obj, "wifi")
	}
	return data, nil
}
