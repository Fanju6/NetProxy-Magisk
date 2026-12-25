package config

import (
	"context"
	json "encoding/json/v2"
	"os"
	"os/exec"
	"path/filepath"
	"reflect"
	"runtime"
	"strings"
	"testing"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/processlock"
)

func TestModuleJSONDefaultsAndStrictValidation(t *testing.T) {
	got, err := ParseModule([]byte("{}"))
	if err != nil || !got.TrafficStatistics || !reflect.DeepEqual(got, DefaultModule()) {
		t.Fatalf("默认值不一致: %+v %v", got, err)
	}
	for _, content := range []string{
		"", "null", "[]", "true", "{}{}", "{",
		`{"traffic_statistics":1}`, `{"traffic_statistics":"false"}`, `{"traffic_statistics":null}`,
		`{"auto_start":1}`, `{"auto_start":"true"}`, `{"auto_start":null}`,
		`{"auto_start":true,"auto_start":false}`, `{"AUTO_START":true}`,
		`{"unknown":1}`, `{"selection":null}`, `{"selection":[]}`,
		`{"selection":{"group_id":1}}`, `{"selection":{"node_tag":null}}`,
		`{"selection":{"group_id":"","node_tag":"NODE"}}`,
		`{"selection":{"node_tag":" "}}`, `{"selection":{"mode":"manual"}}`,
		`{"wifi":null}`, `{"wifi":[]}`, `{"wifi":{"enabled":"false"}}`,
		`{"wifi":{"proxy_on_non_wifi":0}}`, `{"wifi":{"mode":"off"}}`,
		`{"wifi":{"ssid_list":[]}}`, `{"wifi":{"blacklist":null}}`,
		`{"wifi":{"whitelist":[1]}}`, `{"wifi":{"blacklist":[""]}}`,
		`{"wifi":{"blacklist":["same","same"]}}`,
		`{"wifi":{"blacklist":["abcdefghijklmnopqrstuvwxyz0123456"]}}`,
		`{"wifi":{"blacklist":["escaped\nname"]}}`,
		`{"wifi":{"blacklist":["escaped\u007fname"]}}`,
		`{"wifi":{"blacklist":["same"],"blacklist":[]}}`,
		"AUTO_START=0\n",
		string([]byte{'{', '"', 'x', '"', ':', '"', 0xff, '"', '}'}),
	} {
		if _, err := ParseModule([]byte(content)); err == nil {
			t.Fatalf("无效配置被接受: %q", content)
		}
	}
}

func TestAPIDefaultsAndValidation(t *testing.T) {
	module := DefaultModule()
	api := module.API
	if api.Listen != "127.0.0.1:9090" || api.Secret != "NETPROXY" || api.AllowOrigins == nil || len(api.AllowOrigins) != 0 {
		t.Fatalf("API 默认配置错误: %+v", api)
	}
	if _, err := ParseModule([]byte(`{}`)); err != nil {
		t.Fatal(err)
	}
	api.Listen = "0.0.0.0:9090"
	api.AllowOrigins = []string{"https://*.example.org"}
	if err := api.Validate(); err != nil || api.LocalURL() != "http://127.0.0.1:9090" || api.AllowedOrigin("https://panel.example.org") != "https://panel.example.org" {
		t.Fatalf("API 网络配置无效: %+v %v", api, err)
	}
	for _, invalid := range []APIConfig{
		{Listen: "8.8.8.8:9090", Secret: DefaultAPISecret},
		{Listen: DefaultAPIListen, Secret: "short"},
		{Listen: DefaultAPIListen, Secret: "bad\\nheader"},
		{Listen: DefaultAPIListen, Secret: DefaultAPISecret, AllowOrigins: []string{"https://*.*.example.org"}},
	} {
		if err := invalid.Validate(); err == nil {
			t.Fatalf("无效 API 配置被接受: %+v", invalid)
		}
	}
}

func TestModuleConfigAllowsExplicitEmptyAPISecret(t *testing.T) {
	module, err := ParseModule([]byte(`{"api":{"listen":"127.0.0.1:9090","secret":"","allow_origins":["*"]}}`))
	if err != nil || module.API.Secret != "" {
		t.Fatalf("显式空密钥应关闭鉴权: %+v %v", module.API, err)
	}
}

func TestModuleConfigProtectsAPISecret(t *testing.T) {
	path := filepath.Join(t.TempDir(), "netproxy.json")
	if err := os.WriteFile(path, []byte(`{"api":{"listen":"127.0.0.1:9090","secret":"NETPROXY","allow_origins":[]}}`), 0o600); err != nil {
		t.Fatal(err)
	}
	if _, err := LoadModule(path); err != nil {
		t.Fatal(err)
	}
	if runtime.GOOS == "windows" {
		return
	}
	if err := os.Chmod(path, 0o644); err != nil {
		t.Fatal(err)
	}
	if _, err := LoadModule(path); err == nil || !strings.Contains(err.Error(), "仅所有者可读写") {
		t.Fatalf("权限过宽的模块配置被接受: %v", err)
	}
}

func TestLoadAPIAllowsRepairingOtherInvalidSettings(t *testing.T) {
	path := filepath.Join(t.TempDir(), "netproxy.json")
	content := `{"api":{"listen":"127.0.0.1:9090","secret":"NETPROXY","allow_origins":[]},"wifi":{"mode":"invalid"}}`
	if err := os.WriteFile(path, []byte(content), 0o600); err != nil {
		t.Fatal(err)
	}
	if _, err := LoadModule(path); err == nil {
		t.Fatal("完整模块配置应拒绝无效 Wi-Fi 设置")
	}
	api, err := LoadAPI(path)
	if err != nil || api.Secret != DefaultAPISecret {
		t.Fatalf("无效 Wi-Fi 设置不应阻断 API 修复入口: %+v %v", api, err)
	}
}

func TestWiFiListsStrictAndLossless(t *testing.T) {
	names := []string{" Home ", "home", "办公,Wi-Fi", "Quote\"Wifi", "null"}
	module := DefaultModule()
	module.WiFi.Blacklist = names
	module.WiFi.Whitelist = []string{"independent"}
	content, err := json.Marshal(module, json.Deterministic(true))
	if err != nil {
		t.Fatal(err)
	}
	got, err := ParseModule(content)
	if err != nil || !reflect.DeepEqual(got, module) {
		t.Fatalf("Wi-Fi 名称未原样保留: %+v %v", got, err)
	}
}

func TestConfigLockHelper(t *testing.T) {
	if os.Getenv("NETPROXY_CONFIG_LOCK_HELPER") != "1" {
		return
	}
	lock, err := processlock.Acquire(context.Background(), os.Getenv("NETPROXY_CONFIG_LOCK_PATH"))
	if err != nil {
		t.Fatal(err)
	}
	defer lock.Release()
	if err := os.WriteFile(os.Getenv("NETPROXY_CONFIG_LOCK_READY"), []byte("ready\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	for {
		time.Sleep(time.Hour)
	}
}

func TestConfigLockRecoversAfterHolderExit(t *testing.T) {
	root := t.TempDir()
	lockPath := filepath.Join(root, "netproxy.json.lock")
	ready := filepath.Join(root, "ready")
	command := exec.Command(os.Args[0], "-test.run=^TestConfigLockHelper$")
	command.Env = append(os.Environ(),
		"NETPROXY_CONFIG_LOCK_HELPER=1",
		"NETPROXY_CONFIG_LOCK_PATH="+lockPath,
		"NETPROXY_CONFIG_LOCK_READY="+ready,
	)
	if err := command.Start(); err != nil {
		t.Fatal(err)
	}
	waited := false
	t.Cleanup(func() {
		if command.Process != nil {
			_ = command.Process.Kill()
		}
		if !waited {
			_ = command.Wait()
		}
	})
	deadline := time.Now().Add(5 * time.Second)
	for {
		if _, err := os.Stat(ready); err == nil {
			break
		}
		if time.Now().After(deadline) {
			t.Fatal("等待配置锁持有进程超时")
		}
		time.Sleep(10 * time.Millisecond)
	}
	if err := command.Process.Kill(); err != nil {
		t.Fatal(err)
	}
	if err := command.Wait(); err == nil {
		t.Fatal("被终止的配置锁持有进程意外成功退出")
	}
	waited = true

	lock, err := processlock.Acquire(context.Background(), lockPath)
	if err != nil {
		t.Fatalf("持锁进程退出后配置锁未恢复: %v", err)
	}
	if err := lock.Release(); err != nil {
		t.Fatal(err)
	}
}
