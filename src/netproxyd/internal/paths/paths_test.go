package paths

import (
	"os"
	"path/filepath"
	"testing"
)

func TestWorkspaceIsolation(t *testing.T) {
	layout := New(t.TempDir())
	check, err := layout.CheckDir()
	if err != nil {
		t.Fatal(err)
	}
	if layout.ConfigTransaction() != filepath.Join(layout.Data(), "transactions", "config") {
		t.Fatal("配置事务路径错误")
	}
	for _, dir := range []string{layout.ConfigTransaction(), layout.Runtime(), filepath.Join(layout.Temp(), "unrelated")} {
		if err := os.MkdirAll(dir, 0o700); err != nil {
			t.Fatal(err)
		}
	}
	report := filepath.Join(layout.Temp(), "diagnostics-test")
	if err := os.WriteFile(report, nil, 0o600); err != nil {
		t.Fatal(err)
	}
	if err := layout.CleanTemp(); err != nil {
		t.Fatal(err)
	}
	for _, path := range []string{check, report} {
		if _, err := os.Stat(path); !os.IsNotExist(err) {
			t.Fatalf("残留: %s", path)
		}
	}
	for _, path := range []string{layout.ConfigTransaction(), layout.Runtime(), filepath.Join(layout.Temp(), "unrelated")} {
		if _, err := os.Stat(path); err != nil {
			t.Fatal(err)
		}
	}
}

func TestRejectLinkedWorkspace(t *testing.T) {
	layout := New(t.TempDir())
	if err := os.Symlink(t.TempDir(), layout.Temp()); err != nil {
		t.Skip(err)
	}
	if _, err := layout.CheckDir(); err == nil {
		t.Fatal("不应跟随工作区符号链接")
	}
}

func TestLayout(t *testing.T) {
	t.Setenv("NETPROXY_STATE_DIR", "")
	layout := New(filepath.Join("module", "netproxy"))
	root := filepath.Join("module", "netproxy")
	expected := map[string]string{
		"root":           root,
		"catalog":        filepath.Join(root, "data", "catalog"),
		"android icons":  filepath.Join(root, "cache", "android-icons"),
		"module config":  filepath.Join(root, "config", "netproxy.json"),
		"inbound config": filepath.Join(root, "config", "singbox", "inbound.json"),
		"sing-box":       filepath.Join(root, "bin", "sing-box"+exeSuffix),
		"executable":     filepath.Join(root, "bin", "netproxyd"+exeSuffix),
		"config.json":    filepath.Join(root, "config", "singbox", "config.json"),
		"remote rules":   filepath.Join(root, "config", "singbox", "rules", "remote"),
		"runtime":        filepath.Join(root, "runtime"),
		"logs":           filepath.Join(root, "logs"),
		"service state":  filepath.Join(stateDir(root), "service.json"),
		"worker pid":     filepath.Join(stateDir(root), "daemon.pid"),
		"progress":       filepath.Join(stateDir(root), "subscriptions"),
		"wifi state":     filepath.Join(stateDir(root), "wifi_state"),
	}
	actual := map[string]string{
		"root":           layout.Home,
		"catalog":        layout.Catalog(),
		"android icons":  layout.AndroidIcons(),
		"module config":  layout.HostConfig(),
		"inbound config": layout.InboundConfig(),
		"sing-box":       layout.SingBox(),
		"executable":     layout.Executable(),
		"config.json":    SingBoxConfig(layout.SingBoxDir()),
		"remote rules":   SingBoxRemoteRulesDir(layout.SingBoxDir()),
		"runtime":        layout.Runtime(),
		"logs":           layout.Logs(),
		"service state":  layout.ServiceState(),
		"worker pid":     layout.WorkerPID(),
		"progress":       layout.ProgressDir(),
		"wifi state":     layout.WiFiState(),
	}
	for name, want := range expected {
		if got := actual[name]; got != want {
			t.Fatalf("%s 路径错误: got %q, want %q", name, got, want)
		}
	}
}

func TestLayoutCleansRoot(t *testing.T) {
	if got, want := New(filepath.Join("module", "netproxy", "..", "netproxy")).Home, filepath.Join("module", "netproxy"); got != want {
		t.Fatalf("模块根目录未规范化: got %q, want %q", got, want)
	}
}

func TestLayoutIsolatesAllTransientState(t *testing.T) {
	root := t.TempDir()
	devRoot := filepath.Join(t.TempDir(), "state", "..", "dev")
	layout := New(root)
	layout.StateRoot = filepath.Clean(devRoot)
	wantRoot := filepath.Clean(devRoot)
	for _, path := range []struct {
		got  string
		name string
	}{
		{layout.StateRoot, ""},
		{layout.ServiceState(), "service.json"},
		{layout.WorkerPID(), "daemon.pid"},
		{layout.ProgressDir(), "subscriptions"},
		{layout.WiFiState(), "wifi_state"},
		{layout.TelemetryLock(), "telemetry.lock.flock"},
	} {
		if want := filepath.Join(wantRoot, path.name); path.got != want {
			t.Fatalf("瞬态路径未隔离: got %q, want %q", path.got, want)
		}
	}
	if layout.Home != root || layout.HostConfig() != filepath.Join(root, "config", "netproxy.json") {
		t.Fatal("状态目录覆盖改变了模块持久路径")
	}
}
