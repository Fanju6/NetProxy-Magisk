package serviceapi

import (
	"cmp"
	json "encoding/json/v2"
	"errors"
	"fmt"
	"net"
	"net/netip"
	"os"
	"strconv"
	"strings"
)

const (
	// DefaultAddress 是未配置自定义服务时的默认 Service API 回环地址。
	DefaultAddress = "127.0.0.1:9090"
	// DefaultSecret 是未配置自定义密钥时的默认 Service API 密钥。
	DefaultSecret = "singbox"
)

// Endpoint 表示解析后的 Service API 监听地址、本机回环连接地址与密钥。
type Endpoint struct {
	ListenAddress string
	Address       string
	Secret        string
}

type configDocument struct {
	Services *[]serviceEntry `json:"services"`
}

type serviceEntry struct {
	Type       string `json:"type"`
	Listen     string `json:"listen"`
	ListenPort int    `json:"listen_port"`
	Secret     string `json:"secret"`
}

// ResolveEndpoint 按显式覆盖、候选配置文件（优先运行时再静态）和默认值的顺序解析 Service API 地址。
// 若仅传入 explicitSecret 而未传入 explicitAddress，仍从配置解析地址并覆盖密钥。
func ResolveEndpoint(explicitAddress, explicitSecret string, configPaths ...string) (Endpoint, error) {
	if address := strings.TrimSpace(explicitAddress); address != "" {
		return Endpoint{
			ListenAddress: address,
			Address:       address,
			Secret:        cmp.Or(explicitSecret, DefaultSecret),
		}, nil
	}
	for _, path := range configPaths {
		path = strings.TrimSpace(path)
		if path == "" {
			continue
		}
		content, err := os.ReadFile(path)
		if errors.Is(err, os.ErrNotExist) {
			continue
		}
		if err != nil {
			return Endpoint{}, fmt.Errorf("读取 sing-box 配置失败: %w", err)
		}
		endpoint, found, err := ParseConfigEndpoint(content)
		if err != nil {
			return Endpoint{}, err
		}
		if !found {
			// 当前候选配置未声明 services 字段时继续尝试后续候选文件（如静态主配置）。
			continue
		}
		if explicitSecret != "" {
			endpoint.Secret = explicitSecret
		}
		return endpoint, nil
	}
	return Endpoint{
		ListenAddress: DefaultAddress,
		Address:       DefaultAddress,
		Secret:        cmp.Or(explicitSecret, DefaultSecret),
	}, nil
}

// ParseConfigEndpoint 从 sing-box 配置内容中解析 Service API 的本地回环连接地址与密钥。
// 语义边界：
//   - listen 为回环地址（127.0.0.1、::1、localhost 或其他 loopback IP，空值默认 127.0.0.1）时，客户端直连该回环地址；
//   - listen 为通配地址（0.0.0.0 / ::，用户显式开放 LAN 控制场景）时，sing-box 监听全部接口，但本机控制端仍严格仅通过本地回环（127.0.0.1 / ::1）连接；
//   - listen 为非回环单播 IP 或远端主机名时拒绝，避免本机控制端连接远端或丢失 loopback 可达性。
//
// 当配置未声明 services 字段时返回 found=false，调用方可继续检查后续候选或回退到默认 127.0.0.1:9090。
func ParseConfigEndpoint(content []byte) (Endpoint, bool, error) {
	var doc configDocument
	if err := json.Unmarshal(content, &doc); err != nil {
		return Endpoint{}, false, fmt.Errorf("解析 sing-box 配置失败: %w", err)
	}
	if doc.Services == nil {
		return Endpoint{}, false, nil
	}
	var matched *serviceEntry
	for i := range *doc.Services {
		entry := &(*doc.Services)[i]
		if entry.Type != "api" {
			continue
		}
		if matched != nil {
			return Endpoint{}, false, errors.New("sing-box 配置包含多个 type=api 的 Service API 服务")
		}
		matched = entry
	}
	if matched == nil {
		return Endpoint{}, false, errors.New("sing-box 配置的 services 中缺少 type=api 的 Service API 服务")
	}
	if matched.ListenPort < 1 || matched.ListenPort > 65535 {
		return Endpoint{}, false, fmt.Errorf("Service API listen_port 无效: %d", matched.ListenPort)
	}
	listenHost, connectHost, err := normalizeLocalHost(matched.Listen)
	if err != nil {
		return Endpoint{}, false, err
	}
	portText := strconv.Itoa(matched.ListenPort)
	return Endpoint{
		ListenAddress: net.JoinHostPort(listenHost, portText),
		Address:       net.JoinHostPort(connectHost, portText),
		Secret:        matched.Secret,
	}, true, nil
}

func normalizeLocalHost(listen string) (listenHost, connectHost string, err error) {
	host := strings.TrimSpace(listen)
	if host == "" {
		return "127.0.0.1", "127.0.0.1", nil
	}
	if strings.EqualFold(host, "localhost") {
		return "127.0.0.1", "127.0.0.1", nil
	}
	addr, err := netip.ParseAddr(host)
	if err != nil {
		return "", "", fmt.Errorf("Service API listen 地址无效，仅允许本地回环或本地通配地址: %q", listen)
	}
	addr = addr.Unmap()
	if addr.IsLoopback() {
		ip := addr.String()
		return ip, ip, nil
	}
	if addr.IsUnspecified() {
		if addr.Is6() {
			return "::", "::1", nil
		}
		return "0.0.0.0", "127.0.0.1", nil
	}
	return "", "", fmt.Errorf("Service API listen 地址必须为本地回环或本地通配地址，拒绝非回环单播或远端地址: %q", listen)
}
