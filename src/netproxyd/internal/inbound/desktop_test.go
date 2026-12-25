package inbound

import (
	"bytes"
	"context"
	json "encoding/json/v2"
	"strings"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

const windowsTUNFixture = `{"backend":"tun","tun":{"type":"tun","tag":"netproxy-in","auto_route":true,"address":["172.19.0.1/30"],"dns_mode":"hijack"}}`

func TestWindowsManagedTUN(t *testing.T) {
	config, err := ParseFor([]byte(windowsTUNFixture), platform.Windows)
	if err != nil {
		t.Fatal(err)
	}
	config, err = config.WithDNSBypass(true)
	if err != nil {
		t.Fatal(err)
	}
	built, err := config.Build(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	content, err := json.Marshal(built.Runtime)
	if err != nil {
		t.Fatal(err)
	}
	if len(built.Runtime.Inbounds) != 1 || built.Backend != "tun" ||
		bytes.Contains(content, []byte("auto_redirect")) || bytes.Contains(content, []byte("include_uid")) {
		t.Fatalf("unexpected Windows runtime: %s", content)
	}
	if mode, err := RuntimeDNSState(content, platform.Windows); err != nil || mode != "tun:disabled" {
		t.Fatalf("mode=%s err=%v", mode, err)
	}
}

func TestLinuxManagedTUN(t *testing.T) {
	if _, err := ParseFor([]byte(windowsTUNFixture), platform.Linux); err != nil {
		t.Fatalf("Linux 可不启用 auto_redirect: %v", err)
	}
	linux := strings.Replace(windowsTUNFixture, `"auto_route":true`, `"auto_route":true,"auto_redirect":true`, 1)
	config, err := ParseFor([]byte(linux), platform.Linux)
	if err != nil {
		t.Fatal(err)
	}
	runtime, err := config.Build(t.Context())
	if err != nil || !bytes.Contains(runtime.Runtime.Inbounds[0], []byte(`"auto_redirect":true`)) {
		t.Fatalf("Linux TUN 构建失败: %v", err)
	}
	for _, invalid := range []string{strings.Replace(linux, `"backend":"tun"`, `"backend":"ebpf"`, 1), strings.Replace(linux, `"tun":{`, `"tun":{"include_package":["test.app"],`, 1)} {
		if _, err := ParseFor([]byte(invalid), platform.Linux); err == nil {
			t.Fatal("错误接受 Android 专属字段")
		}
	}
}

func TestWindowsRejectsUnsupportedInbound(t *testing.T) {
	for _, candidate := range []string{
		strings.Replace(windowsTUNFixture, `"backend":"tun"`, `"backend":"ebpf"`, 1),
		strings.Replace(windowsTUNFixture, `"backend":"tun"`, `"backend":"mixed"`, 1),
		strings.Replace(windowsTUNFixture, `"tun":{`, `"app":{},"tun":{`, 1),
		strings.Replace(windowsTUNFixture, `"auto_route":true`, `"auto_route":true,"auto_redirect":true`, 1),
		strings.Replace(windowsTUNFixture, `"auto_route":true`, `"auto_route":true,"include_package":["test.app"]`, 1),
		strings.Replace(windowsTUNFixture, `"auto_route":true`, `"auto_route":false`, 1),
	} {
		if _, err := ParseFor([]byte(candidate), platform.Windows); err == nil {
			t.Errorf("accepted unsupported inbound: %s", candidate)
		}
	}
}
