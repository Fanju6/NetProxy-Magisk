package host

import (
	"bytes"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"os"
	"os/exec"
	"path/filepath"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/inbound"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func TestDesktopAppPolicy(t *testing.T) {
	for _, mode := range []string{"blacklist", "whitelist"} {
		t.Run(mode, func(t *testing.T) {
			dir := t.TempDir()
			main := []byte(`{"outbounds":[{"type":"direct","tag":"local"}],"route":{"auto_detect_interface":true,"rules":[{"action":"sniff"}]}}`)
			if err := os.WriteFile(paths.SingBoxConfig(dir), main, 0600); err != nil {
				t.Fatal(err)
			}
			config, err := inbound.ParseFor([]byte(`{"backend":"tun","tun":{"type":"tun","tag":"netproxy-in","auto_route":true,"address":"172.19.0.1/30"},"app":{"enabled":true,"mode":"`+mode+`","proxy_apps":["browser.exe"],"bypass_apps":["music.exe"]}}`), platform.Windows)
			if err != nil {
				t.Fatal(err)
			}
			if _, err := config.EffectiveContent(); err != nil {
				t.Fatal(err)
			}
			built, err := config.BuildWithResolver(nil)
			if err != nil {
				t.Fatal(err)
			}
			dest := filepath.Join(dir, "runtime.json")
			if err := writeEffectiveConfig(t.Context(), "", dir, dest, built.Runtime, nil); err != nil {
				t.Fatal(err)
			}
			raw, err := os.ReadFile(dest)
			if err != nil {
				t.Fatal(err)
			}
			var runtime struct {
				Route struct {
					Rules jsontext.Value `json:"rules"`
				} `json:"route"`
			}
			if err := json.Unmarshal(raw, &runtime); err != nil {
				t.Fatal(err)
			}
			rules := runtime.Route.Rules
			wanted := map[string]string{"blacklist": `"process_name":["music.exe"],"invert":false`, "whitelist": `"process_name":["browser.exe"],"invert":true`}[mode]
			expected := jsontext.Value(`[{"type":"logical","mode":"and","outbound":"local","action":"route","rules":[{"inbound":"netproxy-in"},{"port":53,"invert":true},{` + wanted + `}]},{"action":"sniff"}]`)
			if rules.Canonicalize() != nil || expected.Canonicalize() != nil || !bytes.Equal(rules, expected) {
				t.Fatal(string(raw))
			}
			saved, err := os.ReadFile(paths.SingBoxConfig(dir))
			if err != nil || !bytes.Equal(saved, main) {
				t.Fatal("修改了用户主配置", err)
			}
			if os.Getenv(targetCoreEnvironment) != "" {
				if out, err := exec.CommandContext(t.Context(), targetCoreBinary(t), "check", "-c", dest).CombinedOutput(); err != nil {
					t.Fatalf("%v: %s", err, out)
				}
			}
		})
	}
}

func TestDesktopEmptyLists(t *testing.T) {
	document := map[string]jsontext.Value{"outbounds": jsontext.Value(`[{"type":"direct","tag":"direct"}]`)}
	if err := applyProcessPolicy(document, inbound.AppPolicy{Mode: "blacklist"}); err != nil || document["route"] != nil {
		t.Fatal(err)
	}
	if err := applyProcessPolicy(document, inbound.AppPolicy{Mode: "whitelist"}); err != nil || !bytes.Contains(document["route"], []byte("netproxy-in")) || bytes.Contains(document["route"], []byte("process_name")) {
		t.Fatal(err)
	}
}
