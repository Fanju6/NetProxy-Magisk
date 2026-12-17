package module

import (
	"context"
	"fmt"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"testing"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/inbound"
)

func writePassingSingBoxStub(t *testing.T, dir string) string {
	t.Helper()
	if runtime.GOOS == "windows" {
		stub := filepath.Join(dir, "sing-box.cmd")
		if err := os.WriteFile(stub, []byte("@echo off\r\nexit /b 0\r\n"), 0o755); err != nil {
			t.Fatal(err)
		}
		return stub
	}
	stub := filepath.Join(dir, "sing-box")
	if err := os.WriteFile(stub, []byte("#!/bin/sh\nexit 0\n"), 0o755); err != nil {
		t.Fatal(err)
	}
	return stub
}

func TestValidateManagedConfigRejectsInvalidServiceAPI(t *testing.T) {
	cases := []struct {
		name    string
		content string
		wantErr string
	}{
		{
			name:    "非回环监听地址",
			content: `{"services":[{"type":"api","listen":"192.168.0.1","listen_port":19090,"secret":"singbox"}]}`,
			wantErr: "本地回环或本地通配地址",
		},
		{
			name:    "非法端口",
			content: `{"services":[{"type":"api","listen":"127.0.0.1","listen_port":0,"secret":"singbox"}]}`,
			wantErr: "listen_port 无效",
		},
		{
			name:    "缺少 api 服务",
			content: `{"services":[]}`,
			wantErr: "缺少 type=api",
		},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			root := t.TempDir()
			options := newTestOptions(root)
			if err := os.MkdirAll(options.SingBoxDir, 0o700); err != nil {
				t.Fatal(err)
			}
			if err := os.WriteFile(filepath.Join(options.SingBoxDir, "config.json"), []byte(tc.content), 0o600); err != nil {
				t.Fatal(err)
			}
			cfg, err := inbound.Parse([]byte(testInboundConfig))
			if err != nil {
				t.Fatal(err)
			}
			err = validateManagedConfig(options, cfg)
			if err == nil || !strings.Contains(err.Error(), tc.wantErr) {
				t.Fatalf("期望包含 %q 的错误，实际: %v", tc.wantErr, err)
			}
		})
	}
}

func TestApplyConfigRestartsCoreWhenServiceAPIPortChanges(t *testing.T) {
	root := t.TempDir()
	options := newTestOptions(root)
	options.ServiceAddress = ""
	options.ServiceSecret = ""
	options.SingBoxPath = writePassingSingBoxStub(t, root)
	options.StateFile = filepath.Join(root, "state", "service.json")

	for _, dir := range []string{options.SingBoxDir, options.CatalogRoot, filepath.Dir(options.InboundConfig), filepath.Dir(options.StateFile), options.RuntimeDir} {
		if err := os.MkdirAll(dir, 0o700); err != nil {
			t.Fatal(err)
		}
	}
	if err := os.WriteFile(options.ModuleConfig, []byte(`{"auto_start":false,"wifi":{"enabled":false,"mode":"blacklist","blacklist":[],"whitelist":[],"proxy_on_non_wifi":true}}`), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(options.InboundConfig, []byte(testInboundConfig), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(options.StateFile, []byte(`{"schema":1,"state":"ready","pid":999,"started_at":1700000000,"ready_at":1700000001,"active_backend":"tun","core_started_at_millis":1700000000123}`), 0o600); err != nil {
		t.Fatal(err)
	}

	newServer := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusOK)
	}))
	defer newServer.Close()
	_, newPortText, err := net.SplitHostPort(newServer.Listener.Addr().String())
	if err != nil {
		t.Fatal(err)
	}
	newPort, _ := strconv.Atoi(newPortText)

	initialConfig := `{"route":{"auto_detect_interface":true},"services":[{"type":"api","listen":"127.0.0.1","listen_port":9090,"secret":"singbox"}]}`
	if err := os.WriteFile(filepath.Join(options.SingBoxDir, "config.json"), []byte(initialConfig), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(options.RuntimeDir, "config.json"), []byte(initialConfig), 0o600); err != nil {
		t.Fatal(err)
	}

	// 拦截生命周期动作，验证变更 Service API 端口时触发 stop + start 重启而非 SIGHUP reload。
	origRunning := configProcessRunning
	origStop := configStop
	origStart := configStart
	origReload := configReload
	defer func() {
		configProcessRunning = origRunning
		configStop = origStop
		configStart = origStart
		configReload = origReload
	}()

	var events []string
	configProcessRunning = func(string) bool { return true }
	configStop = func(context.Context, Options) error {
		events = append(events, "stop")
		return nil
	}
	configStart = func(_ context.Context, opts Options) error {
		events = append(events, "start")
		content, readErr := os.ReadFile(filepath.Join(opts.SingBoxDir, "config.json"))
		if readErr != nil {
			return readErr
		}
		if !strings.Contains(string(content), fmt.Sprintf(`"listen_port": %d`, newPort)) &&
			!strings.Contains(string(content), fmt.Sprintf(`"listen_port":%d`, newPort)) {
			return fmt.Errorf("新端口 %d 未写入配置", newPort)
		}
		return nil
	}
	configReload = func(context.Context, Options) error {
		events = append(events, "reload")
		return nil
	}

	read, err := ReadConfig(options, "singbox/services")
	if err != nil {
		t.Fatal(err)
	}
	replacement := fmt.Sprintf(`{"services":[{"type":"api","listen":"127.0.0.1","listen_port":%d,"secret":"next-secret"}]}`, newPort)
	if _, err := ApplyConfigContent(context.Background(), options, "singbox/services", []byte(replacement), false, read["revision"]); err != nil {
		t.Fatalf("ApplyConfigContent 失败: %v", err)
	}
	if len(events) != 2 || events[0] != "stop" || events[1] != "start" {
		t.Fatalf("期望变更 Service API 端口后触发 [stop start] 重启，实际: %v", events)
	}
}

func TestApplyConfigRollsBackServiceAPIPortWhenNewStartFails(t *testing.T) {
	root := t.TempDir()
	options := newTestOptions(root)
	options.ServiceAddress = ""
	options.ServiceSecret = ""
	options.SingBoxPath = writePassingSingBoxStub(t, root)
	options.StateFile = filepath.Join(root, "state", "service.json")

	for _, dir := range []string{options.SingBoxDir, options.CatalogRoot, filepath.Dir(options.InboundConfig), filepath.Dir(options.StateFile), options.RuntimeDir} {
		if err := os.MkdirAll(dir, 0o700); err != nil {
			t.Fatal(err)
		}
	}
	if err := os.WriteFile(options.ModuleConfig, []byte(`{"auto_start":false,"wifi":{"enabled":false,"mode":"blacklist","blacklist":[],"whitelist":[],"proxy_on_non_wifi":true}}`), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(options.InboundConfig, []byte(testInboundConfig), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(options.StateFile, []byte(`{"schema":1,"state":"ready","pid":999,"started_at":1700000000,"ready_at":1700000001,"active_backend":"tun","core_started_at_millis":1700000000123}`), 0o600); err != nil {
		t.Fatal(err)
	}

	initialConfig := `{"route":{"auto_detect_interface":true},"services":[{"type":"api","listen":"127.0.0.1","listen_port":9090,"secret":"singbox"}]}`
	staticPath := filepath.Join(options.SingBoxDir, "config.json")
	if err := os.WriteFile(staticPath, []byte(initialConfig), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(options.RuntimeDir, "config.json"), []byte(initialConfig), 0o600); err != nil {
		t.Fatal(err)
	}

	origRunning := configProcessRunning
	origStop := configStop
	origStart := configStart
	origRestore := configRestoreReload
	defer func() {
		configProcessRunning = origRunning
		configStop = origStop
		configStart = origStart
		configRestoreReload = origRestore
	}()

	var events []string
	var restoredConfig string
	configProcessRunning = func(string) bool { return true }
	configStop = func(context.Context, Options) error {
		events = append(events, "stop")
		return nil
	}
	configStart = func(context.Context, Options) error {
		events = append(events, "start-fail")
		return fmt.Errorf("listen tcp 127.0.0.1:19099: bind: address already in use")
	}
	configRestoreReload = func(_ context.Context, opts Options, _ configApplyJournal) error {
		events = append(events, "restore")
		raw, err := os.ReadFile(filepath.Join(opts.SingBoxDir, "config.json"))
		if err != nil {
			return err
		}
		restoredConfig = string(raw)
		return nil
	}

	read, err := ReadConfig(options, "singbox/services")
	if err != nil {
		t.Fatal(err)
	}
	replacement := `{"services":[{"type":"api","listen":"127.0.0.1","listen_port":19099,"secret":"next-secret"}]}`
	_, applyErr := ApplyConfigContent(context.Background(), options, "singbox/services", []byte(replacement), false, read["revision"])
	if applyErr == nil || !strings.Contains(applyErr.Error(), "address already in use") {
		t.Fatalf("期望返回新端口启动失败错误，实际: %v", applyErr)
	}
	// rollbackConfigApply 在恢复旧配置前会防御性再次执行 configStop，避免残留半启动实例。
	if len(events) != 4 || events[0] != "stop" || events[1] != "start-fail" || events[2] != "stop" || events[3] != "restore" {
		t.Fatalf("期望完整回滚顺序 [stop start-fail stop restore]，实际: %v", events)
	}
	onDisk, err := os.ReadFile(staticPath)
	if err != nil {
		t.Fatal(err)
	}
	if string(onDisk) != initialConfig {
		t.Fatalf("磁盘配置未回滚至原 9090 配置，实际: %s", string(onDisk))
	}
	if restoredConfig != initialConfig {
		t.Fatalf("恢复核心时读取的配置不是原 9090 配置，实际: %s", restoredConfig)
	}
	if _, statErr := os.Stat(filepath.Join(options.RuntimeDir, ".config-apply")); !os.IsNotExist(statErr) {
		t.Fatalf("回滚完成后不应残留 .config-apply journal，实际: %v", statErr)
	}
}

func TestApplyConfigRestartsCoreWhenServiceAPIListenScopeChanges(t *testing.T) {
	root := t.TempDir()
	options := newTestOptions(root)
	options.ServiceAddress = ""
	options.ServiceSecret = ""
	options.SingBoxPath = writePassingSingBoxStub(t, root)
	options.StateFile = filepath.Join(root, "state", "service.json")

	for _, dir := range []string{options.SingBoxDir, options.CatalogRoot, filepath.Dir(options.InboundConfig), filepath.Dir(options.StateFile), options.RuntimeDir} {
		if err := os.MkdirAll(dir, 0o700); err != nil {
			t.Fatal(err)
		}
	}
	if err := os.WriteFile(options.ModuleConfig, []byte(`{"auto_start":false,"wifi":{"enabled":false,"mode":"blacklist","blacklist":[],"whitelist":[],"proxy_on_non_wifi":true}}`), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(options.InboundConfig, []byte(testInboundConfig), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(options.StateFile, []byte(`{"schema":1,"state":"ready","pid":999,"started_at":1700000000,"ready_at":1700000001,"active_backend":"tun","core_started_at_millis":1700000000123}`), 0o600); err != nil {
		t.Fatal(err)
	}

	// 同端口同密钥，仅将 listen 从 127.0.0.1 改为 0.0.0.0（客户端连接地址仍归一化为 127.0.0.1:9090）。
	initialConfig := `{"route":{"auto_detect_interface":true},"services":[{"type":"api","listen":"127.0.0.1","listen_port":9090,"secret":"singbox"}]}`
	if err := os.WriteFile(filepath.Join(options.SingBoxDir, "config.json"), []byte(initialConfig), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(options.RuntimeDir, "config.json"), []byte(initialConfig), 0o600); err != nil {
		t.Fatal(err)
	}

	origRunning := configProcessRunning
	origStop := configStop
	origStart := configStart
	origReload := configReload
	defer func() {
		configProcessRunning = origRunning
		configStop = origStop
		configStart = origStart
		configReload = origReload
	}()

	var events []string
	configProcessRunning = func(string) bool { return true }
	configStop = func(context.Context, Options) error {
		events = append(events, "stop")
		return nil
	}
	configStart = func(_ context.Context, opts Options) error {
		events = append(events, "start")
		content, readErr := os.ReadFile(filepath.Join(opts.SingBoxDir, "config.json"))
		if readErr != nil {
			return readErr
		}
		if !strings.Contains(string(content), `"0.0.0.0"`) {
			return fmt.Errorf("新监听地址 0.0.0.0 未写入配置: %s", string(content))
		}
		return nil
	}
	configReload = func(context.Context, Options) error {
		events = append(events, "reload")
		return nil
	}

	read, err := ReadConfig(options, "singbox/services")
	if err != nil {
		t.Fatal(err)
	}
	replacement := `{"services":[{"type":"api","listen":"0.0.0.0","listen_port":9090,"secret":"singbox"}]}`
	if _, err := ApplyConfigContent(context.Background(), options, "singbox/services", []byte(replacement), false, read["revision"]); err != nil {
		t.Fatalf("ApplyConfigContent 失败: %v", err)
	}
	if len(events) != 2 || events[0] != "stop" || events[1] != "start" {
		t.Fatalf("期望仅变更监听范围（127.0.0.1 -> 0.0.0.0）时触发 [stop start] 重启，实际: %v", events)
	}
}
