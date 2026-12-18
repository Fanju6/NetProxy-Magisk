package serviceapi

import (
	"encoding/json/v2"
	"errors"
	"net"
	"net/netip"
	"os"
	"strconv"
	"strings"
	"sync"
)

// Runtime 在守护进程接管已有核心时按需读取运行配置，重载时只发布已就绪的端点。
type Runtime struct {
	Config string
	mu     sync.Mutex
	active *Endpoint
}

type Endpoint struct{ address, secret string }

func Load(path string) (*Endpoint, error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	var config struct {
		Services []struct {
			Type   string `json:"type"`
			Listen string `json:"listen"`
			Port   uint16 `json:"listen_port"`
			Secret string `json:"secret"`
			TLS    struct {
				Enabled bool `json:"enabled"`
			} `json:"tls"`
		} `json:"services"`
	}
	if json.Unmarshal(data, &config) != nil {
		return nil, errors.New("Service API 配置格式错误，请检查监听地址、端口和密钥")
	}
	var endpoint *Endpoint
	for _, s := range config.Services {
		if s.Type != "api" {
			continue
		}
		if endpoint != nil {
			return nil, errors.New("只能配置一个 Service API")
		}
		if s.TLS.Enabled {
			return nil, errors.New("Service API 仅支持本机 HTTP，请关闭 TLS")
		}
		addr, err := netip.ParseAddr(s.Listen)
		if err != nil || addr.Zone() != "" {
			return nil, errors.New("Service API 需要明确的本机监听地址")
		}
		addr = addr.Unmap()
		if addr.IsUnspecified() {
			if addr.Is4() {
				addr = netip.MustParseAddr("127.0.0.1")
			} else {
				addr = netip.IPv6Loopback()
			}
		}
		if !addr.IsLoopback() {
			return nil, errors.New("Service API 仅支持回环或通配监听地址")
		}
		if s.Port == 0 {
			return nil, errors.New("Service API 端口必须为 1–65535")
		}
		if s.Secret == "" || strings.TrimSpace(s.Secret) != s.Secret || strings.ContainsAny(s.Secret, "\r\n\x00") {
			return nil, errors.New("Service API 密钥为空或格式无效")
		}
		endpoint = &Endpoint{net.JoinHostPort(addr.String(), strconv.Itoa(int(s.Port))), s.Secret}
	}
	if endpoint == nil {
		return nil, errors.New("缺少 type 为 api 的 Service API 服务")
	}
	return endpoint, nil
}

func (r *Runtime) Activate(e *Endpoint) {
	r.mu.Lock()
	r.active = e
	r.mu.Unlock()
}

func (r *Runtime) Client() (*Client, error) {
	if r == nil {
		return nil, errors.New("Service API 运行配置不可用")
	}
	r.mu.Lock()
	defer r.mu.Unlock()
	if r.active == nil {
		endpoint, err := Load(r.Config)
		if err != nil {
			return nil, err
		}
		r.active = endpoint
	}
	return r.active.Client()
}

func (e *Endpoint) Client() (*Client, error) {
	return New(e.address, e.secret)
}
