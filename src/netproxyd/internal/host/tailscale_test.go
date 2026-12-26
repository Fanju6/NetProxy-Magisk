package host

import (
	"os"
	"strings"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
)

func TestTailscaleLoginOnlyStagesRuntimeKey(t *testing.T) {
	options := NewOptions(t.TempDir())
	if err := os.MkdirAll(options.RuntimeDir, 0o700); err != nil {
		t.Fatal(err)
	}
	path := paths.RuntimeConfig(options.RuntimeDir)
	const original = `{"endpoints":[{"tag":"vpn","type":"wireguard"},{"type":"tailscale","tag":"netproxy-tailscale","hostname":"desk","accept_routes":true}],"route":{"rules":[]}}`
	const key = "tskey-auth-fixture"
	if err := os.WriteFile(path, []byte(original), 0o600); err != nil {
		t.Fatal(err)
	}
	restore, err := stageTailscaleKey(path, key)
	if err != nil {
		t.Fatal(err)
	}
	temporary, err := os.ReadFile(path)
	if err != nil || strings.Count(string(temporary), key) != 1 {
		t.Fatal("运行配置未传递认证密钥")
	}
	document, err := ReadConfig(options, "runtime/"+paths.RuntimeConfigName)
	if err != nil || strings.Contains(document["content"], key) || !strings.Contains(document["content"], "desk") {
		t.Fatal("管理接口不得返回临时密钥，也不能丢失端点名称")
	}
	if err := restore(); err != nil {
		t.Fatal(err)
	}
	if actual, err := os.ReadFile(path); err != nil || string(actual) != original {
		t.Fatal("登录后未恢复运行配置")
	}
	for _, replace := range []string{`"tag":"custom"`, `"tag":"netproxy-tailscale","control_url":"https://example.org"`, `"tag":"netproxy-tailscale","auth_key":"custom"`} {
		config := strings.Replace(original, `"tag":"netproxy-tailscale"`, replace, 1)
		if _, err := withTailscaleKey([]byte(config), key); err == nil {
			t.Fatal("不应向自定义端点传递密钥")
		}
	}
}
