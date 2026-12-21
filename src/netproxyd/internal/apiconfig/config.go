package apiconfig

import (
	"context"
	json "encoding/json/v2"
	"errors"
	"fmt"
	"net/netip"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"runtime"
	"slices"
	"strings"

	"github.com/Fanju6/NetProxy-Magisk/src/netproxyd/internal/processlock"
)

const PanelOrigin = "https://www.netproxy.store"

const DefaultListen = "127.0.0.1:9090"

const DefaultSecret = "NETPROXY"

var secretPattern = regexp.MustCompile(`^[A-Za-z0-9._~+/-]{8,256}$`)

type Config struct {
	Listen       string   `json:"listen"`
	Secret       string   `json:"secret"`
	AllowOrigins []string `json:"allow_origins"`
}

func (config Config) Validate() error {
	address, err := netip.ParseAddrPort(config.Listen)
	if err != nil || !slices.Contains([]string{"127.0.0.1", "::1", "0.0.0.0"}, address.Addr().String()) || address.String() != config.Listen || address.Port() == 0 {
		return errors.New("API 监听地址必须为带有效端口的回环地址或 0.0.0.0")
	}
	if config.Secret != "" && !secretPattern.MatchString(config.Secret) {
		return errors.New("API secret 必须为空或为 8–256 位字母、数字或 ._~+/-")
	}
	for _, origin := range config.AllowOrigins {
		if origin == "*" {
			continue
		}
		u, err := url.Parse(origin)
		if err != nil || (u.Scheme != "https" && u.Scheme != "http") || u.Hostname() == "" || strings.Count(origin, "*") > 1 || origin != u.Scheme+"://"+u.Host {
			return errors.New("allow_origins 必须为 * 或至多含一个通配符的 HTTP(S) 来源")
		}
	}
	return nil
}

func (c Config) AllowedOrigin(origin string) string {
	if len(c.AllowOrigins) == 0 || slices.Contains(c.AllowOrigins, "*") {
		return "*"
	}
	for _, pattern := range c.AllowOrigins {
		prefix, suffix, wild := strings.Cut(pattern, "*")
		if !wild && origin == pattern || wild && len(origin) >= len(prefix)+len(suffix) && strings.HasPrefix(origin, prefix) && strings.HasSuffix(origin, suffix) {
			return origin
		}
	}
	return ""
}

func (c Config) Equal(other Config) bool {
	return c.Listen == other.Listen && c.Secret == other.Secret && slices.Equal(c.AllowOrigins, other.AllowOrigins)
}

func (c Config) LocalURL() string {
	return "http://" + strings.Replace(c.Listen, "0.0.0.0:", "127.0.0.1:", 1)
}

func Load(path string) (Config, error) {
	info, err := os.Lstat(path)
	if err != nil {
		return Config{}, fmt.Errorf("读取 API 配置失败: %w", err)
	}
	if !info.Mode().IsRegular() || runtime.GOOS != "windows" && info.Mode().Perm()&0o077 != 0 {
		return Config{}, errors.New("API 配置必须为仅所有者可读写的普通文件")
	}
	content, err := os.ReadFile(path)
	if err != nil {
		return Config{}, fmt.Errorf("读取 API 配置失败: %w", err)
	}
	// 仅显式空字符串关闭鉴权，缺失或 null 不能静默降级。
	var config Config
	input := struct {
		*Config
		Secret *string `json:"secret"`
	}{Config: &config}
	if err := json.Unmarshal(content, &input, json.RejectUnknownMembers(true)); err != nil || input.Secret == nil {
		return Config{}, errors.New("API 配置格式无效")
	}
	config.Secret = *input.Secret
	return config, config.Validate()
}

// Initialize 只创建新凭据；已有配置即使损坏也不能被初始化操作覆盖。
func Initialize(ctx context.Context, path string) (Config, error) {
	return InitializeWithDefault(ctx, path, Config{Listen: DefaultListen, Secret: DefaultSecret})
}

func InitializeWithDefault(ctx context.Context, path string, config Config) (Config, error) {
	if err := config.Validate(); err != nil {
		return Config{}, err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return Config{}, err
	}
	lock, err := processlock.Acquire(ctx, path+".lock")
	if err != nil {
		return Config{}, err
	}
	defer lock.Release()
	if _, err := os.Lstat(path); !errors.Is(err, os.ErrNotExist) {
		return Load(path)
	}
	if config.AllowOrigins == nil {
		config.AllowOrigins = []string{}
	}
	content, err := json.Marshal(config, json.Deterministic(true))
	if err != nil {
		return Config{}, err
	}
	file, err := os.CreateTemp(filepath.Dir(path), ".api-")
	if err != nil {
		return Config{}, err
	}
	defer os.Remove(file.Name())
	_, writeErr := file.Write(append(content, '\n'))
	if err := errors.Join(writeErr, file.Sync(), file.Close()); err != nil {
		return Config{}, err
	}
	if err := os.Rename(file.Name(), path); err != nil {
		return Config{}, err
	}
	return config, nil
}
