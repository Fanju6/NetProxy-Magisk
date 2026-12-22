package host

import (
	"context"
	"fmt"
	"os"
	"path/filepath"
	"reflect"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func TestBootCompletedWaitCommandWaitsForPropertyToLeaveZero(t *testing.T) {
	command := newBootCompletedWaitCommand(context.Background())
	want := []string{"resetprop", "-w", "sys.boot_completed", "0"}
	if !reflect.DeepEqual(command.Args, want) {
		t.Fatalf("boot wait command args = %v, want %v", command.Args, want)
	}
}

func TestInitializeHostResetsPreviousWindowsFailureWithoutCore(t *testing.T) {
	for _, test := range []struct {
		name    string
		windows bool
		pid     int64
		want    string
	}{
		{"windows previous startup failure", true, 0, "stopped"},
		{"windows previous cleanup failure", true, 42, "failed"},
		{"android previous failure", false, 0, "failed"},
	} {
		t.Run(test.name, func(t *testing.T) {
			root := t.TempDir()
			t.Setenv("NETPROXY_STATE_DIR", filepath.Join(root, "runtime", "state"))
			options := NewOptions(root)
			if test.windows {
				options.Platform = platform.Windows
			}
			if err := os.MkdirAll(options.CatalogRoot, 0700); err != nil {
				t.Fatal(err)
			}
			if err := WriteServiceState(options.StateFile, "failed", test.pid, 0, 0, "previous error"); err != nil {
				t.Fatal(err)
			}
			if err := InitializeHost(t.Context(), options, ""); err != nil {
				t.Fatal(err)
			}
			got, err := ReadServiceState(options.StateFile)
			if err != nil || got.State != test.want {
				t.Fatalf("state=%+v, err=%v; want %s", got, err, test.want)
			}
			if test.want == "stopped" && (got.Error != "" || got.PID != 0) {
				t.Fatalf("old start error survived: %+v", got)
			}
		})
	}
}

func TestDesktopBootRespectsAutoStartAfterFailure(t *testing.T) {
	for _, target := range []platform.OS{platform.Windows, platform.Linux} {
		t.Run(string(target), func(t *testing.T) {
			root := t.TempDir()
			t.Setenv("NETPROXY_STATE_DIR", filepath.Join(root, "runtime", "state"))
			options := NewOptions(root)
			options.Platform = target
			if err := os.MkdirAll(options.CatalogRoot, 0700); err != nil {
				t.Fatal(err)
			}
			if err := os.MkdirAll(filepath.Dir(options.HostConfig), 0700); err != nil {
				t.Fatal(err)
			}
			for _, enabled := range []bool{false, true} {
				if err := WriteServiceState(options.StateFile, "failed", 0, 0, 0, "previous error"); err != nil {
					t.Fatal(err)
				}
				content := fmt.Sprintf(`{"auto_start":%t}`, enabled)
				if err := os.WriteFile(options.HostConfig, []byte(content), 0600); err != nil {
					t.Fatal(err)
				}
				// 故意不提供内核和入站配置，只有启用时才应尝试启动并报告错误。
				err := InitializeHost(t.Context(), options, "boot")
				if (err != nil) != enabled {
					t.Fatalf("auto_start=%v: %v", enabled, err)
				}
			}
		})
	}
}

func TestCoreLogCommandCapturesOutputAfterParentHandleCloses(t *testing.T) {
	if os.Getenv("NETPROXY_TEST_CORE_LOG_CHILD") == "1" {
		deadline := time.Now().Add(5 * time.Second)
		for {
			if _, err := os.Stat(os.Getenv("NETPROXY_TEST_CORE_LOG_SIGNAL")); err == nil {
				break
			}
			if time.Now().After(deadline) {
				os.Exit(3)
			}
			time.Sleep(10 * time.Millisecond)
		}
		fmt.Println("fixture stdout")
		fmt.Fprintln(os.Stderr, "FATAL[0000] startup: fixture error")
		panic("fixture panic")
	}
	options := NewOptions(t.TempDir())
	options.SingBoxPath = os.Args[0]
	options.SingBoxDir = options.Home
	path, err := LogFile(options, "core")
	if err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(options.LogDir, 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, []byte("previous core\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	prepared := PrepareResult{Config: "config.json"}
	command, file, err := newSingBoxCommand(options, prepared)
	if err != nil {
		t.Fatal(err)
	}
	defer file.Close()
	want := []string{os.Args[0], "run", "--disable-color", "-c", prepared.Config}
	if !slices.Equal(command.Args, want) || command.Stdout != file || command.Stderr != file {
		t.Fatalf("核心参数或继承句柄异常: %v", command.Args)
	}
	signal := filepath.Join(options.Home, "continue")
	command.Args = []string{os.Args[0], "-test.run=^TestCoreLogCommandCapturesOutputAfterParentHandleCloses$"}
	command.Env = append(os.Environ(), "NETPROXY_TEST_CORE_LOG_CHILD=1", "NETPROXY_TEST_CORE_LOG_SIGNAL="+signal)
	if err := command.Start(); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = command.Process.Kill() })
	if err := file.Close(); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(signal, nil, 0o600); err != nil {
		t.Fatal(err)
	}
	if err := command.Wait(); err == nil {
		t.Fatal("异常核心返回成功")
	}
	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	for _, marker := range []string{"previous core", "fixture stdout", "FATAL[0000] startup: fixture error", "panic: fixture panic"} {
		if strings.Count(string(content), marker) != 1 {
			t.Fatalf("核心输出丢失或重复 %q: %s", marker, content)
		}
	}
}
