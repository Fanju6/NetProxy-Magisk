package serviceapi

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestResolveEndpointDefaultAndCustom(t *testing.T) {
	t.Run("缺失配置文件回退默认 9090", func(t *testing.T) {
		ep, err := ResolveEndpoint("", "", filepath.Join(t.TempDir(), "missing.json"))
		if err != nil {
			t.Fatalf("ResolveEndpoint 意外失败: %v", err)
		}
		if ep.Address != DefaultAddress || ep.Secret != DefaultSecret {
			t.Fatalf("期望 %s/%s，实际 %+v", DefaultAddress, DefaultSecret, ep)
		}
	})

	t.Run("配置省略 services 字段回退默认 9090", func(t *testing.T) {
		path := filepath.Join(t.TempDir(), "config.json")
		if err := os.WriteFile(path, []byte(`{"log":{"disabled":true}}`), 0o600); err != nil {
			t.Fatal(err)
		}
		ep, err := ResolveEndpoint("", "", path)
		if err != nil {
			t.Fatalf("ResolveEndpoint 意外失败: %v", err)
		}
		if ep.Address != DefaultAddress || ep.Secret != DefaultSecret {
			t.Fatalf("期望 %s/%s，实际 %+v", DefaultAddress, DefaultSecret, ep)
		}
	})

	cases := []struct {
		name       string
		content    string
		wantListen string
		wantAddr   string
		wantSec    string
	}{
		{
			name:       "默认端口 9090",
			content:    `{"services":[{"type":"api","listen":"127.0.0.1","listen_port":9090,"secret":"singbox"}]}`,
			wantListen: "127.0.0.1:9090",
			wantAddr:   "127.0.0.1:9090",
			wantSec:    "singbox",
		},
		{
			name:       "自定义 IPv4 端口与密钥",
			content:    `{"services":[{"type":"api","listen":"127.0.0.1","listen_port":19090,"secret":"custom-sec"}]}`,
			wantListen: "127.0.0.1:19090",
			wantAddr:   "127.0.0.1:19090",
			wantSec:    "custom-sec",
		},
		{
			name:       "IPv6 本地回环端口",
			content:    `{"services":[{"type":"api","listen":"::1","listen_port":19091,"secret":"v6-sec"}]}`,
			wantListen: "[::1]:19091",
			wantAddr:   "[::1]:19091",
			wantSec:    "v6-sec",
		},
		{
			name:       "localhost 归一化为 127.0.0.1",
			content:    `{"services":[{"type":"api","listen":"localhost","listen_port":19092,"secret":""}]}`,
			wantListen: "127.0.0.1:19092",
			wantAddr:   "127.0.0.1:19092",
			wantSec:    "",
		},
		{
			name:       "通配 0.0.0.0 保留监听范围且仅经本地 127.0.0.1 连接",
			content:    `{"services":[{"type":"api","listen":"0.0.0.0","listen_port":19093,"secret":"sec"}]}`,
			wantListen: "0.0.0.0:19093",
			wantAddr:   "127.0.0.1:19093",
			wantSec:    "sec",
		},
		{
			name:       "通配 :: 保留监听范围且仅经本地 ::1 连接",
			content:    `{"services":[{"type":"api","listen":"::","listen_port":19094,"secret":"sec"}]}`,
			wantListen: "[::]:19094",
			wantAddr:   "[::1]:19094",
			wantSec:    "sec",
		},
		{
			name:       "省略 listen 字段默认回环 127.0.0.1",
			content:    `{"services":[{"type":"api","listen_port":19095,"secret":"sec"}]}`,
			wantListen: "127.0.0.1:19095",
			wantAddr:   "127.0.0.1:19095",
			wantSec:    "sec",
		},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			path := filepath.Join(t.TempDir(), "config.json")
			if err := os.WriteFile(path, []byte(tc.content), 0o600); err != nil {
				t.Fatal(err)
			}
			ep, err := ResolveEndpoint("", "", path)
			if err != nil {
				t.Fatalf("ResolveEndpoint 失败: %v", err)
			}
			if ep.ListenAddress != tc.wantListen || ep.Address != tc.wantAddr || ep.Secret != tc.wantSec {
				t.Fatalf("期望 listen=%s addr=%s secret=%q，实际 %+v", tc.wantListen, tc.wantAddr, tc.wantSec, ep)
			}
		})
	}
}

func TestResolveEndpointPriority(t *testing.T) {
	dir := t.TempDir()
	runtimePath := filepath.Join(dir, "runtime.json")
	staticPath := filepath.Join(dir, "static.json")
	if err := os.WriteFile(runtimePath, []byte(`{"services":[{"type":"api","listen":"127.0.0.1","listen_port":19100,"secret":"rt"}]}`), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(staticPath, []byte(`{"services":[{"type":"api","listen":"127.0.0.1","listen_port":19200,"secret":"st"}]}`), 0o600); err != nil {
		t.Fatal(err)
	}

	// 运行时配置优先于静态配置。
	ep, err := ResolveEndpoint("", "", runtimePath, staticPath)
	if err != nil {
		t.Fatalf("ResolveEndpoint 失败: %v", err)
	}
	if ep.Address != "127.0.0.1:19100" || ep.Secret != "rt" {
		t.Fatalf("期望优先读取 runtime 配置，实际 %+v", ep)
	}

	// 显式覆写优先于配置文件。
	ep, err = ResolveEndpoint("http://127.0.0.1:29999", "override", runtimePath, staticPath)
	if err != nil {
		t.Fatalf("ResolveEndpoint 失败: %v", err)
	}
	if ep.Address != "http://127.0.0.1:29999" || ep.Secret != "override" {
		t.Fatalf("期望优先使用显式覆写，实际 %+v", ep)
	}

	// 仅显式覆写 secret 且未覆写 address 时，保留配置端口并应用显式密钥。
	ep, err = ResolveEndpoint("", "override-secret", runtimePath, staticPath)
	if err != nil {
		t.Fatalf("ResolveEndpoint 失败: %v", err)
	}
	if ep.Address != "127.0.0.1:19100" || ep.Secret != "override-secret" {
		t.Fatalf("期望保留配置地址并应用显式密钥，实际 %+v", ep)
	}

	// runtime 配置存在但省略 services 字段时，应继续回退读取静态配置而非直接返回默认 9090。
	runtimeNoServices := filepath.Join(dir, "runtime-no-services.json")
	if err := os.WriteFile(runtimeNoServices, []byte(`{"log":{"disabled":true}}`), 0o600); err != nil {
		t.Fatal(err)
	}
	ep, err = ResolveEndpoint("", "", runtimeNoServices, staticPath)
	if err != nil {
		t.Fatalf("ResolveEndpoint 失败: %v", err)
	}
	if ep.Address != "127.0.0.1:19200" || ep.Secret != "st" {
		t.Fatalf("期望 runtime 缺少 services 时继续读取静态配置 19200，实际 %+v", ep)
	}
}

func TestParseConfigEndpointRejectsInvalid(t *testing.T) {
	cases := []struct {
		name    string
		content string
		wantErr string
	}{
		{
			name:    "损坏 JSON",
			content: `{"services":[`,
			wantErr: "解析 sing-box 配置失败",
		},
		{
			name:    "空 services 数组",
			content: `{"services":[]}`,
			wantErr: "缺少 type=api",
		},
		{
			name:    "仅含其他类型服务",
			content: `{"services":[{"type":"derp","listen":"127.0.0.1","listen_port":19090}]}`,
			wantErr: "缺少 type=api",
		},
		{
			name:    "多个 api 服务",
			content: `{"services":[{"type":"api","listen":"127.0.0.1","listen_port":9090},{"type":"api","listen":"127.0.0.1","listen_port":19090}]}`,
			wantErr: "多个 type=api",
		},
		{
			name:    "端口为 0",
			content: `{"services":[{"type":"api","listen":"127.0.0.1","listen_port":0}]}`,
			wantErr: "listen_port 无效",
		},
		{
			name:    "端口超范围",
			content: `{"services":[{"type":"api","listen":"127.0.0.1","listen_port":70000}]}`,
			wantErr: "listen_port 无效",
		},
		{
			name:    "拒绝局域网非回环 IP",
			content: `{"services":[{"type":"api","listen":"192.168.0.1","listen_port":19090}]}`,
			wantErr: "本地回环或本地通配地址",
		},
		{
			name:    "拒绝公网 IP",
			content: `{"services":[{"type":"api","listen":"8.8.8.8","listen_port":19090}]}`,
			wantErr: "本地回环或本地通配地址",
		},
		{
			name:    "拒绝远端主机名",
			content: `{"services":[{"type":"api","listen":"example.com","listen_port":19090}]}`,
			wantErr: "仅允许本地回环或本地通配地址",
		},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			_, _, err := ParseConfigEndpoint([]byte(tc.content))
			if err == nil || !strings.Contains(err.Error(), tc.wantErr) {
				t.Fatalf("期望包含 %q 的错误，实际: %v", tc.wantErr, err)
			}
		})
	}
}
