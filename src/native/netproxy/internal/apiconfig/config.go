package apiconfig

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	json "encoding/json/v2"
	"errors"
	"fmt"
	"net/netip"
	"net/url"
	"os"
	"path/filepath"
	"runtime"
	"slices"
	"strings"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/processlock"
)

const DefaultListen = "127.0.0.1:9091"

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
	secret, err := hex.DecodeString(config.Secret)
	if err != nil || len(secret) != 32 || config.Secret != strings.ToLower(config.Secret) {
		return errors.New("API secret 必须为 32 字节随机值的十六进制编码")
	}
	for _, origin := range config.AllowOrigins {
		u, err := url.Parse(origin)
		if err != nil || (u.Scheme != "https" && u.Scheme != "http") || u.Hostname() == "" || strings.Contains(origin, "*") || origin != u.Scheme+"://"+u.Host {
			return errors.New("allow_origins 必须为精确的 HTTP(S) 来源")
		}
	}
	return nil
}

func (c Config) Equal(other Config) bool {
	return c.Listen == other.Listen && c.Secret == other.Secret && slices.Equal(c.AllowOrigins, other.AllowOrigins)
}

type Connection struct {
	Address string `json:"address"`
	Secret  string `json:"secret"`
}

func (c Config) Connection() Connection {
	return Connection{"http://" + strings.Replace(c.Listen, "0.0.0.0:", "127.0.0.1:", 1), c.Secret}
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
	var config Config
	if err := json.Unmarshal(content, &config, json.RejectUnknownMembers(true)); err != nil {
		return Config{}, errors.New("API 配置格式无效")
	}
	return config, config.Validate()
}

// Initialize 只创建新凭据；已有配置即使损坏也不能被初始化操作覆盖。
func Initialize(ctx context.Context, path string) (Config, error) {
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
	var random [32]byte
	if _, err := rand.Read(random[:]); err != nil {
		return Config{}, err
	}
	config := Config{Listen: DefaultListen, Secret: hex.EncodeToString(random[:])}
	config.AllowOrigins = []string{}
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
