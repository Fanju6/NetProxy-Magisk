package service

import (
	"context"
	"fmt"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"testing"
	"time"

	"google.golang.org/protobuf/encoding/protowire"
)

func TestReadStatusUsesCustomServicePortFromConfig(t *testing.T) {
	temp := t.TempDir()
	moduleConfig := filepath.Join(temp, "module.json")
	stateFile := filepath.Join(temp, "service.json")
	singBoxConfig := filepath.Join(temp, "config.json")
	if err := os.WriteFile(moduleConfig, []byte("{}"), 0o600); err != nil {
		t.Fatal(err)
	}
	writeReadyServiceState(t, stateFile, 456)

	var gotAuth string
	server := httptest.NewServer(http.HandlerFunc(func(writer http.ResponseWriter, request *http.Request) {
		gotAuth = request.Header.Get("Authorization")
		switch request.URL.Path {
		case "/daemon.StartedService/GetClashModeStatus":
			var payload []byte
			payload = protowire.AppendTag(payload, 2, protowire.BytesType)
			payload = protowire.AppendBytes(payload, []byte("Proxy"))
			writeServiceAPIFrame(t, writer, payload)
		default:
			writeServiceAPIFrame(t, writer, nil)
		}
	}))
	defer server.Close()
	_, portText, err := net.SplitHostPort(server.Listener.Addr().String())
	if err != nil {
		t.Fatal(err)
	}
	port, err := strconv.Atoi(portText)
	if err != nil {
		t.Fatal(err)
	}

	configContent := fmt.Sprintf(`{
  "experimental": {"clash_api": {"default_mode": "Rule"}},
  "services": [{"type": "api", "listen": "127.0.0.1", "listen_port": %d, "secret": "custom-secret"}]
}`, port)
	if err := os.WriteFile(singBoxConfig, []byte(configContent), 0o600); err != nil {
		t.Fatal(err)
	}
	withServiceProcess(t, 456)

	// ServiceAddress 留空时应从 sing-box 配置读取自定义端口与密钥，而不是硬编码 9090。
	status, err := ReadStatus(context.Background(), Options{
		SingBoxConfig:  singBoxConfig,
		ModuleConfig:   moduleConfig,
		StateFile:      stateFile,
		RequestTimeout: time.Second,
	})
	if err != nil {
		t.Fatalf("ReadStatus 失败: %v", err)
	}
	if status.OutboundMode != "Proxy" {
		t.Fatalf("期望自定义端口返回 Proxy 模式，实际: %#v", status)
	}
	if gotAuth != "Bearer custom-secret" {
		t.Fatalf("期望发送自定义密钥，实际 Authorization=%q", gotAuth)
	}
}

func TestReadRuntimeModeRejectsInvalidServiceAPIConfig(t *testing.T) {
	temp := t.TempDir()
	singBoxConfig := filepath.Join(temp, "config.json")
	if err := os.WriteFile(singBoxConfig, []byte(`{"services":[{"type":"api","listen":"192.168.1.2","listen_port":19090}]}`), 0o600); err != nil {
		t.Fatal(err)
	}
	_, err := ReadRuntimeMode(context.Background(), Options{
		SingBoxConfig:  singBoxConfig,
		RequestTimeout: time.Second,
	})
	if err == nil || !strings.Contains(err.Error(), "本地回环或本地通配地址") {
		t.Fatalf("期望拒绝非回环 Service API 地址，实际: %v", err)
	}
}
