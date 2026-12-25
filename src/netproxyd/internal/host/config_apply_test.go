package host

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"testing"
	"time"

	moduleconfig "github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
)

const (
	testAPIField  = `"services":[{"type":"api","listen":"127.0.0.1","listen_port":12345,"secret":"fixture"}]`
	oldTestConfig = `{"version":1,"old":true,` + testAPIField + "}\n"
	newTestConfig = `{"version":1,"new":true,` + testAPIField + "}\n"
)

var fakeSingBoxBuild struct {
	sync.Once
	path string
	err  error
}

func fakeSingBox(t *testing.T) string {
	t.Helper()
	fakeSingBoxBuild.Do(func() {
		_, file, _, callerOK := runtime.Caller(0)
		if !callerOK {
			fakeSingBoxBuild.err = errors.New("无法定位配置事务测试目录")
			return
		}
		directory, directoryErr := os.MkdirTemp("", "netproxy-fake-sing-box-")
		if directoryErr != nil {
			fakeSingBoxBuild.err = directoryErr
			return
		}
		output, outputErr := os.CreateTemp(directory, "fake-sing-box-")
		if outputErr != nil {
			fakeSingBoxBuild.err = outputErr
			return
		}
		fakeSingBoxBuild.path = output.Name()
		if err := output.Close(); err != nil {
			fakeSingBoxBuild.err = err
			return
		}
		if runtime.GOOS == "windows" {
			fakeSingBoxBuild.path += ".exe"
		}
		command := exec.Command("go", "build", "-o", fakeSingBoxBuild.path, "./testdata/fake-sing-box")
		command.Dir = filepath.Dir(file)
		if output, err := command.CombinedOutput(); err != nil {
			fakeSingBoxBuild.err = errors.New(string(output))
		}
	})
	if fakeSingBoxBuild.err != nil {
		t.Fatal(fakeSingBoxBuild.err)
	}
	return fakeSingBoxBuild.path
}

func fakeAndroidPackages(t *testing.T) {
	t.Helper()
	directory := t.TempDir()
	binary := filepath.Join(directory, "cmd")
	if runtime.GOOS == "windows" {
		binary += ".exe"
	}
	command := exec.Command("go", "build", "-o", binary, "../inbound/testdata/fake-package")
	if output, err := command.CombinedOutput(); err != nil {
		t.Fatalf("构建应用查询桩: %v %s", err, output)
	}
	t.Setenv("PATH", directory+string(os.PathListSeparator)+os.Getenv("PATH"))
	t.Setenv("NETPROXY_TEST_COMMAND_MODE", "packages")
}

func withFakeSingBoxResult(t *testing.T, failed bool, run func()) {
	t.Helper()
	old, present := os.LookupEnv("NETPROXY_FAKE_SING_BOX_FAIL")
	value := "0"
	if failed {
		value = "1"
	}
	if err := os.Setenv("NETPROXY_FAKE_SING_BOX_FAIL", value); err != nil {
		t.Fatal(err)
	}
	defer func() {
		if present {
			_ = os.Setenv("NETPROXY_FAKE_SING_BOX_FAIL", old)
		} else {
			_ = os.Unsetenv("NETPROXY_FAKE_SING_BOX_FAIL")
		}
	}()
	run()
}

func configApplyOptions(t *testing.T) (Options, string, string, map[string]string) {
	t.Helper()
	root := t.TempDir()
	options := newTestOptions(root)
	options.StateFile = filepath.Join(root, "state", "service.json")
	options.LogDir = filepath.Join(root, "logs")
	options.SingBoxPath = fakeSingBox(t)
	if err := os.MkdirAll(options.SingBoxDir, 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(options.CatalogRoot, 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(filepath.Dir(options.HostConfig), 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(options.HostConfig, []byte("{}"), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(filepath.Dir(options.InboundConfig), 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(options.InboundConfig, []byte(testInboundConfig), 0o600); err != nil {
		t.Fatal(err)
	}
	destination := filepath.Join(options.SingBoxDir, "config.json")
	oldStatic := oldTestConfig
	newStatic := newTestConfig
	if err := os.WriteFile(destination, []byte(oldStatic), 0o600); err != nil {
		t.Fatal(err)
	}
	source := filepath.Join(root, "new-config.json")
	if err := os.WriteFile(source, []byte(newStatic), 0o600); err != nil {
		t.Fatal(err)
	}
	runtimeContent := map[string]string{}
	for _, name := range []string{"config.json"} {
		content := "old-" + name + "\n"
		runtimeContent[name] = content
		if err := os.MkdirAll(options.RuntimeDir, 0o700); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(filepath.Join(options.RuntimeDir, name), []byte(content), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	return options, destination, source, runtimeContent
}

func isolateConfigApplyHooks(t *testing.T, running bool) {
	t.Helper()
	originalRunning, originalReload, originalRestore, originalJournalWrite, originalSnapshotRestore := configProcessRunning, configReload, configRestoreReload, configJournalWrite, configSnapshotRestore
	configProcessRunning = func(string) bool { return running }
	t.Cleanup(func() {
		configProcessRunning = originalRunning
		configReload = originalReload
		configRestoreReload = originalRestore
		configJournalWrite = originalJournalWrite
		configSnapshotRestore = originalSnapshotRestore
	})
}

func failCommittedJournalWrite(t *testing.T) {
	t.Helper()
	configJournalWrite = func(path string, content []byte, mode os.FileMode) error {
		if bytes.Contains(content, []byte(`"phase":"committed"`)) {
			return errors.New("模拟 committed journal 写入失败")
		}
		return writeConfigAtomic(path, content, mode)
	}
}

func assertRuntimeContent(t *testing.T, options Options, expected map[string]string) {
	t.Helper()
	for name, want := range expected {
		content, err := os.ReadFile(filepath.Join(options.RuntimeDir, name))
		if err != nil {
			t.Fatal(err)
		}
		if string(content) != want {
			t.Fatalf("runtime %s = %q, want %q", name, content, want)
		}
	}
}

func TestCheckWithoutSystemTemp(t *testing.T) {
	options, _, source, _ := configApplyOptions(t)
	isolateConfigApplyHooks(t, false)
	withFakeSingBoxResult(t, false, func() {
		missing := filepath.Join(options.Home, "missing")
		for _, key := range []string{"TMPDIR", "TMP", "TEMP"} {
			t.Setenv(key, missing)
		}
		for target, path := range map[string]string{"inbound": options.InboundConfig, "singbox/config.json": source} {
			if _, err := ApplyConfig(t.Context(), options, target, path, true, ""); err != nil {
				t.Errorf("%s: %v", target, err)
			}
		}
		if err := CheckService(t.Context(), options); err != nil {
			t.Fatal(err)
		}
		if entries, err := os.ReadDir(filepath.Join(options.Home, "tmp")); err != nil || len(entries) != 0 {
			t.Fatalf("临时工作区未清理: %v %v", entries, err)
		}
	})
}

func TestApplyConfigValidateOnlyDoesNotModifyRuntime(t *testing.T) {
	options, destination, source, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, false)
	withFakeSingBoxResult(t, false, func() {
		if _, err := ApplyConfig(context.Background(), options, "singbox/config.json", source, true, ""); err != nil {
			t.Fatalf("validate config: %v", err)
		}
	})
	content, err := os.ReadFile(destination)
	if err != nil {
		t.Fatal(err)
	}
	if string(content) != oldTestConfig {
		t.Fatalf("static config changed during validation: %q", content)
	}
	assertRuntimeContent(t, options, runtimeContent)
}

func TestLogOutputValidationDoesNotMigrateOrReplaceConfig(t *testing.T) {
	for _, output := range []string{"stdout", "sing-box.log", "/data/adb/modules/netproxy/logs/sing-box.log"} {
		t.Run(output, func(t *testing.T) {
			options, destination, source, runtimeContent := configApplyOptions(t)
			isolateConfigApplyHooks(t, false)
			candidate := fmt.Sprintf(`{"log":{"output":%q}}`, output)
			if err := os.WriteFile(source, []byte(candidate), 0o600); err != nil {
				t.Fatal(err)
			}
			if _, err := ApplyConfig(t.Context(), options, "singbox/config.json", source, false, ""); err == nil || !strings.Contains(err.Error(), `log.output 必须为 "stderr"`) {
				t.Fatalf("不支持的日志输出未明确拒绝: %v", err)
			}
			if content, err := os.ReadFile(destination); err != nil || string(content) != oldTestConfig {
				t.Fatalf("校验失败覆盖了主配置: %q %v", content, err)
			}
			assertRuntimeContent(t, options, runtimeContent)
			if err := os.WriteFile(destination, []byte(candidate), 0o600); err != nil {
				t.Fatal(err)
			}
			if _, err := Prepare(t.Context(), options); err == nil || !strings.Contains(err.Error(), "log.output") {
				t.Fatalf("启动准备接受了其他日志输出: %v", err)
			}
			if content, err := os.ReadFile(destination); err != nil || string(content) != candidate {
				t.Fatalf("启动准备迁移了用户配置: %q %v", content, err)
			}
		})
	}
	for _, log := range []string{`{}`, `{"output":""}`, `{"output":"stderr","level":"debug","disabled":true,"timestamp":false}`} {
		t.Run(log, func(t *testing.T) {
			options, destination, source, _ := configApplyOptions(t)
			isolateConfigApplyHooks(t, false)
			candidate := `{"log":` + log + `,` + testAPIField + `}`
			if err := os.WriteFile(source, []byte(candidate), 0o600); err != nil {
				t.Fatal(err)
			}
			if _, err := ApplyConfig(t.Context(), options, "singbox/config.json", source, false, ""); err != nil {
				t.Fatal(err)
			}
			if content, err := os.ReadFile(destination); err != nil || string(content) != candidate {
				t.Fatalf("原生日志偏好被改写: %q %v", content, err)
			}
		})
	}
}

func TestCheckServiceUsesTemporaryRuntime(t *testing.T) {
	options, _, _, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, false)
	withFakeSingBoxResult(t, false, func() {
		if err := CheckService(context.Background(), options); err != nil {
			t.Fatalf("check service: %v", err)
		}
	})
	assertRuntimeContent(t, options, runtimeContent)
}

func TestApplyConfigSingBoxCheckFailureDoesNotReplaceConfig(t *testing.T) {
	options, destination, source, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, false)
	withFakeSingBoxResult(t, true, func() {
		if _, err := ApplyConfig(context.Background(), options, "singbox/config.json", source, false, ""); err == nil {
			t.Fatal("sing-box check failure was accepted")
		}
	})
	content, err := os.ReadFile(destination)
	if err != nil {
		t.Fatal(err)
	}
	if string(content) != oldTestConfig {
		t.Fatalf("static config replaced after failed check: %q", content)
	}
	assertRuntimeContent(t, options, runtimeContent)
}

func TestApplyConfigSavesWhenServiceIsStopped(t *testing.T) {
	options, destination, source, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, false)
	withFakeSingBoxResult(t, false, func() {
		if _, err := ApplyConfig(context.Background(), options, "singbox/config.json", source, false, ""); err != nil {
			t.Fatalf("apply config: %v", err)
		}
	})
	content, err := os.ReadFile(destination)
	if err != nil {
		t.Fatal(err)
	}
	if string(content) != newTestConfig {
		t.Fatalf("new static config was not saved: %q", content)
	}
	assertRuntimeContent(t, options, runtimeContent)
	if _, err := os.Stat(configTransactionPath(options)); !os.IsNotExist(err) {
		t.Fatalf("completed transaction remains: %v", err)
	}
}

func TestApplyConfigReloadSuccessCommitsRuntime(t *testing.T) {
	options, destination, source, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, true)
	configReload = func(_ context.Context, options Options) error {
		for name := range runtimeContent {
			if err := os.WriteFile(filepath.Join(options.RuntimeDir, name), []byte("new-"+name+"\n"), 0o600); err != nil {
				return err
			}
		}
		return nil
	}
	withFakeSingBoxResult(t, false, func() {
		if _, err := ApplyConfig(context.Background(), options, "singbox/config.json", source, false, ""); err != nil {
			t.Fatalf("apply and reload config: %v", err)
		}
	})
	content, err := os.ReadFile(destination)
	if err != nil {
		t.Fatal(err)
	}
	if string(content) != newTestConfig {
		t.Fatalf("new static config was not committed: %q", content)
	}
	newRuntime := map[string]string{}
	for name := range runtimeContent {
		newRuntime[name] = "new-" + name + "\n"
	}
	assertRuntimeContent(t, options, newRuntime)
}

func TestApplyConfigReloadFailureRestoresStaticAndRuntime(t *testing.T) {
	options, destination, source, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, true)
	restored := false
	configReload = func(_ context.Context, options Options) error {
		for name := range runtimeContent {
			if err := os.WriteFile(filepath.Join(options.RuntimeDir, name), []byte("new-"+name+"\n"), 0o600); err != nil {
				return err
			}
		}
		return errors.New("模拟 reload/API 失败")
	}
	configRestoreReload = func(_ context.Context, _ Options, _ configApplyJournal) error {
		restored = true
		return nil
	}
	withFakeSingBoxResult(t, false, func() {
		if _, err := ApplyConfig(context.Background(), options, "singbox/config.json", source, false, ""); err == nil {
			t.Fatal("reload failure was accepted")
		}
	})
	content, err := os.ReadFile(destination)
	if err != nil {
		t.Fatal(err)
	}
	if string(content) != oldTestConfig {
		t.Fatalf("static config was not restored: %q", content)
	}
	assertRuntimeContent(t, options, runtimeContent)
	if !restored {
		t.Fatal("running instance restore was not attempted")
	}
}

func TestApplyConfigCommitFailureRestoresAndReloadsOldRuntime(t *testing.T) {
	options, destination, source, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, true)
	configReload = func(_ context.Context, options Options) error {
		for name := range runtimeContent {
			if err := os.WriteFile(filepath.Join(options.RuntimeDir, name), []byte("new-"+name+"\n"), 0o600); err != nil {
				return err
			}
		}
		return nil
	}
	reloadCalled := false
	configRestoreReload = func(_ context.Context, _ Options, _ configApplyJournal) error {
		reloadCalled = true
		assertRuntimeContent(t, options, runtimeContent)
		return nil
	}
	failCommittedJournalWrite(t)
	withFakeSingBoxResult(t, false, func() {
		if _, err := ApplyConfig(context.Background(), options, "singbox/config.json", source, false, ""); err == nil || !strings.Contains(err.Error(), "提交配置事务失败") {
			t.Fatalf("unexpected committed journal failure: %v", err)
		}
	})
	content, err := os.ReadFile(destination)
	if err != nil {
		t.Fatal(err)
	}
	if string(content) != oldTestConfig {
		t.Fatalf("static config was not restored after commit failure: %q", content)
	}
	assertRuntimeContent(t, options, runtimeContent)
	if !reloadCalled {
		t.Fatal("old runtime reload was not called after commit failure")
	}
}

func TestApplyConfigCommitFailureReportsRollbackErrors(t *testing.T) {
	options, destination, source, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, true)
	configReload = func(_ context.Context, options Options) error {
		for name := range runtimeContent {
			if err := os.WriteFile(filepath.Join(options.RuntimeDir, name), []byte("new-"+name+"\n"), 0o600); err != nil {
				return err
			}
		}
		return nil
	}
	configSnapshotRestore = func(snapshot configFileSnapshot) error {
		if err := restoreConfigSnapshot(snapshot); err != nil {
			return err
		}
		if filepath.Base(snapshot.Path) == "config.json" {
			return errors.New("模拟磁盘恢复失败")
		}
		return nil
	}
	configRestoreReload = func(_ context.Context, _ Options, _ configApplyJournal) error {
		t.Fatal("磁盘恢复失败时不能 reload 半恢复配置")
		return nil
	}
	failCommittedJournalWrite(t)
	withFakeSingBoxResult(t, false, func() {
		_, err := ApplyConfig(context.Background(), options, "singbox/config.json", source, false, "")
		if err == nil {
			t.Fatal("commit rollback failure was accepted")
		}
		message := err.Error()
		for _, expected := range []string{"提交配置事务失败", "磁盘恢复失败"} {
			if !strings.Contains(message, expected) {
				t.Fatalf("compound error missing %q: %v", expected, err)
			}
		}
	})
	content, err := os.ReadFile(destination)
	if err != nil {
		t.Fatal(err)
	}
	if string(content) != oldTestConfig {
		t.Fatalf("static config was not restored after compound rollback failure: %q", content)
	}
	assertRuntimeContent(t, options, runtimeContent)
	if _, err := os.Stat(filepath.Join(configTransactionPath(options), "journal.json")); err != nil {
		t.Fatalf("失败后必须保留恢复 journal: %v", err)
	}
}

func TestRecoverConfigApplyBeforeAndAfterRename(t *testing.T) {
	for _, phase := range []string{"prepared", "reload_started"} {
		t.Run(phase, func(t *testing.T) {
			options, destination, _, runtimeContent := configApplyOptions(t)
			isolateConfigApplyHooks(t, false)
			transaction, err := beginConfigApply(options, destination)
			if err != nil {
				t.Fatal(err)
			}
			if phase == "reload_started" {
				if err := os.WriteFile(destination, []byte("new-static\n"), 0o600); err != nil {
					t.Fatal(err)
				}
				if err := transaction.setPhase(phase); err != nil {
					t.Fatal(err)
				}
				// 运行产物丢失不应同时丢失事务和旧配置快照。
				if err := os.RemoveAll(options.RuntimeDir); err != nil {
					t.Fatal(err)
				}
			}
			if err := recoverConfigApply(context.Background(), options); err != nil {
				t.Fatalf("recover %s: %v", phase, err)
			}
			content, err := os.ReadFile(destination)
			if err != nil {
				t.Fatal(err)
			}
			if string(content) != oldTestConfig {
				t.Fatalf("static config after %s recovery: %q", phase, content)
			}
			assertRuntimeContent(t, options, runtimeContent)
			if _, err := os.Stat(configTransactionPath(options)); !os.IsNotExist(err) {
				t.Fatalf("transaction remains after %s recovery: %v", phase, err)
			}
		})
	}
}

func TestExplicitStopDiscardsInterruptedRuntimeIntent(t *testing.T) {
	for _, scenario := range []string{"reload_started", "switch_started", "cleanup_failed", "restore_retry"} {
		t.Run(scenario, func(t *testing.T) {
			options, destination, _, _ := configApplyOptions(t)
			options.SingBoxPath = filepath.Join(t.TempDir(), "must-not-launch")
			isolateConfigApplyHooks(t, true)
			transaction, err := beginConfigApply(options, destination)
			if err != nil {
				t.Fatal(err)
			}
			phase := scenario
			if scenario == "restore_retry" {
				phase = "reload_started"
			}
			if phase == "switch_started" {
				transaction.journal.Action = "switch"
			}
			if err := transaction.setPhase(phase); err != nil {
				t.Fatal(err)
			}
			if err := os.WriteFile(destination, []byte(`{"candidate":true}`), 0o600); err != nil {
				t.Fatal(err)
			}
			configProcessRunning = func(string) bool { return false }
			restoreErr := errors.New("模拟磁盘恢复失败")
			if scenario == "restore_retry" {
				configSnapshotRestore = func(configFileSnapshot) error { return restoreErr }
			}
			_, err = ManageService(t.Context(), options, "stop")
			if scenario == "restore_retry" {
				if !errors.Is(err, restoreErr) {
					t.Fatalf("应返回磁盘恢复错误: %v", err)
				}
				saved, err := readConfigApply(options)
				if err != nil || !saved.journal.KeepStopped {
					t.Fatalf("磁盘恢复失败时停服意图没有保留: %v", err)
				}
				configSnapshotRestore = restoreConfigSnapshot
			} else if phase == "cleanup_failed" {
				if !errors.Is(err, ErrForcedTermination) {
					t.Fatalf("同 boot 保护未生效: %v", err)
				}
				saved, err := readConfigApply(options)
				if err != nil || !saved.journal.KeepStopped {
					t.Fatalf("停服意图没有保留: %v", err)
				}
				if currentBootID() == "" {
					return
				}
				saved.journal.BootID = "previous-test-boot"
				if err := saved.writeJournal(); err != nil {
					t.Fatal(err)
				}
			} else if err != nil {
				t.Fatal(err)
			}
			for range 2 {
				if _, err := ApplyConfigContent(t.Context(), options, "netproxy/auto_start", []byte(`{"auto_start":false}`), false, ""); err != nil {
					t.Fatal(err)
				}
			}
			state, err := ReadServiceState(options.StateFile)
			if err != nil || state.State != "stopped" {
				t.Fatalf("停止意图未保留: %+v %v", state, err)
			}
			content, err := os.ReadFile(destination)
			if err != nil || bytes.Contains(content, []byte("candidate")) {
				t.Fatalf("候选配置没有回滚: %v", err)
			}
			for _, path := range []string{transaction.directory, filepath.Join(options.RuntimeDir, "config.json")} {
				if _, err := os.Stat(path); !os.IsNotExist(err) {
					t.Fatalf("停止后不应保留 %s: %v", path, err)
				}
			}
		})
	}
}

func TestRecoverConfigApplyAfterRollbackCleanupWasInterrupted(t *testing.T) {
	options, destination, _, content := configApplyOptions(t)
	isolateConfigApplyHooks(t, false)
	transaction, err := beginConfigApply(options, destination)
	if err != nil {
		t.Fatal(err)
	}
	if err := transaction.setPhase("rolled_back"); err != nil {
		t.Fatal(err)
	}
	if err := os.Remove(transaction.journal.Static[0].Backup); err != nil {
		t.Fatal(err)
	}
	for range 2 {
		if err := recoverConfigApply(t.Context(), options); err != nil {
			t.Fatal(err)
		}
	}
	assertRuntimeContent(t, options, content)
	if _, err := os.Stat(destination); err != nil {
		t.Fatal(err)
	}
}

func TestConfigRollbackFailureKeepsSnapshotsForRetry(t *testing.T) {
	options, destination, _, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, false)
	transaction, err := beginConfigApply(options, destination)
	if err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(destination, []byte("new"), 0o600); err != nil {
		t.Fatal(err)
	}
	failure := errors.New("模拟恢复中断")
	configSnapshotRestore = func(snapshot configFileSnapshot) error {
		if snapshot.Path == filepath.Join(options.RuntimeDir, "config.json") {
			return failure
		}
		return restoreConfigSnapshot(snapshot)
	}
	for range 2 {
		if err := transaction.rollback(); !errors.Is(err, failure) {
			t.Fatalf("恢复错误丢失: %v", err)
		}
		if _, err := os.Stat(transaction.journalPath); err != nil {
			t.Fatal(err)
		}
		for _, snapshot := range transaction.journal.Static {
			if snapshot.Exists {
				if _, err := os.Stat(snapshot.Backup); err != nil {
					t.Fatal(err)
				}
			}
		}
	}
	configSnapshotRestore = restoreConfigSnapshot
	if err := recoverConfigApply(context.Background(), options); err != nil {
		t.Fatal(err)
	}
	assertRuntimeContent(t, options, runtimeContent)
	if _, err := os.Stat(transaction.directory); !os.IsNotExist(err) {
		t.Fatalf("恢复后未清理: %v", err)
	}
}

func TestHostSwitchesDoNotReloadRunningService(t *testing.T) {
	options, _, _, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, true)
	configReload = func(context.Context, Options) error {
		t.Fatal("宿主开关触发了核心 reload")
		return nil
	}
	for _, field := range []string{"auto_start", "traffic_statistics"} {
		target := "netproxy/" + field
		for _, value := range []string{"true", "false"} {
			snapshot, err := ReadConfig(options, target)
			if err != nil {
				t.Fatal(err)
			}
			source := writeSectionSource(t, `{"`+field+`":`+value+`}`)
			revision, err := ApplyConfig(t.Context(), options, target, source, false, snapshot["revision"])
			if err != nil {
				t.Fatal(err)
			}
			applied, _ := ReadConfig(options, target)
			if revision != applied["revision"] {
				t.Fatal("revision 没有对应保存内容")
			}
			assertRuntimeContent(t, options, runtimeContent)
		}
	}
	reloads := 0
	configReload = func(context.Context, Options) error { reloads++; return nil }
	configProcessRunning = func(string) bool { return false }
	if _, err := ApplyConfig(t.Context(), options, "netproxy", writeSectionSource(t, "{\"wifi\":{\"enabled\":true,\"mode\":\"blacklist\"}}"), false, ""); err != nil {
		t.Fatal(err)
	}
	if reloads != 0 {
		t.Fatal("仅启用策略、没有 DNS 参数变化时不应重载")
	}
}

func TestModulePartitionsPreserveIndependentRevisions(t *testing.T) {
	options, _, _, _ := configApplyOptions(t)
	isolateConfigApplyHooks(t, false)
	if err := os.WriteFile(options.HostConfig, []byte(`{"auto_start":true,"wifi":{"whitelist":["Office"],"mode":"whitelist"}}`), 0600); err != nil {
		t.Fatal(err)
	}
	wifi, err := ReadConfig(options, "netproxy/wifi")
	if err != nil {
		t.Fatal(err)
	}
	autoStart, err := ReadConfig(options, "netproxy/auto_start")
	if err != nil {
		t.Fatal(err)
	}
	api, err := ReadConfig(options, "netproxy/api")
	if err != nil {
		t.Fatal(err)
	}
	update := []byte(`{"api":{"listen":"127.0.0.1:19191","secret":"example-key","allow_origins":["https://panel.example"]}}`)
	if _, err := ApplyConfigContent(t.Context(), options, "netproxy/api", update, false, api["revision"]); err != nil {
		t.Fatal(err)
	}
	if _, err := ApplyConfigContent(t.Context(), options, "netproxy/api", update, false, api["revision"]); !errors.Is(err, ErrConfigConflict) {
		t.Fatal("错误接受过期的 API 配置", err)
	}
	afterSelection, _ := ReadConfig(options, "netproxy/wifi")
	if afterSelection["revision"] != wifi["revision"] {
		t.Fatal("API 写入改变了未修改的 Wi-Fi revision")
	}
	source := writeSectionSource(t, `{"wifi":{"enabled":false,"mode":"blacklist","blacklist":["Home"],"whitelist":["Office"],"proxy_on_non_wifi":false}}`)
	revision, err := ApplyConfig(t.Context(), options, "netproxy/wifi", source, false, wifi["revision"])
	if err != nil {
		t.Fatal(err)
	}
	applied, _ := ReadConfig(options, "netproxy/wifi")
	if revision != applied["revision"] {
		t.Fatal("返回了整份文件的 revision，而非 Wi-Fi revision")
	}
	if _, err := ApplyConfig(t.Context(), options, "netproxy/auto_start", writeSectionSource(t, `{"auto_start":false}`), false, autoStart["revision"]); err != nil {
		t.Fatal(err)
	}
	module, err := moduleconfig.LoadModule(options.HostConfig)
	if err != nil || module.API.Listen != "127.0.0.1:19191" || module.AutoStart || module.WiFi.ProxyOnNonWiFi || !module.WiFi.Equal(moduleconfig.WiFiPolicy{Mode: "blacklist", Blacklist: []string{"Home"}, Whitelist: []string{"Office"}}) {
		t.Fatalf("分区写入覆盖了其他设置: %+v %v", module, err)
	}
	if _, err := ApplyConfig(t.Context(), options, "netproxy/wifi", source, false, wifi["revision"]); !errors.Is(err, ErrConfigConflict) {
		t.Fatalf("同分区旧快照未被拒绝: %v", err)
	}
}

func TestModulePartitionsRejectDeletionAndInvalidValues(t *testing.T) {
	options, _, _, _ := configApplyOptions(t)
	isolateConfigApplyHooks(t, false)
	before, _ := os.ReadFile(options.HostConfig)
	for _, test := range []struct{ target, content string }{
		{"netproxy/wifi", `{}`}, {"netproxy/wifi", `{"wifi":null}`},
		{"netproxy/wifi", `{"wifi":{"enabled":"true"}}`},
		{"netproxy/wifi", `{"wifi":{"mode":"off"}}`},
		{"netproxy/wifi", `{"wifi":{},"selection":{"group_id":"wrong"}}`},
		{"netproxy/auto_start", `{}`}, {"netproxy/auto_start", `{"auto_start":null}`},
		{"netproxy/auto_start", `{"auto_start":1}`},
		{"netproxy/traffic_statistics", `{}`}, {"netproxy/traffic_statistics", `{"traffic_statistics":null}`},
		{"netproxy/traffic_statistics", `{"traffic_statistics":true,"auto_start":false}`},
		{"netproxy/api", `{}`}, {"netproxy/api", `{"api":{"listen":"127.0.0.1:0"}}`},
		{"netproxy/api", `{"api":{"secret":"short"}}`},
	} {
		if _, err := ApplyConfig(t.Context(), options, test.target, writeSectionSource(t, test.content), false, ""); err == nil {
			t.Fatalf("接受了无效分区: %+v", test)
		}
		after, _ := os.ReadFile(options.HostConfig)
		if !bytes.Equal(before, after) {
			t.Fatal("无效分区修改了原文件")
		}
	}
}

func TestConcurrentAppAddsKeepEveryPackage(t *testing.T) {
	fakeAndroidPackages(t)
	options, _, _, _ := configApplyOptions(t)
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	const count = 16
	start := make(chan struct{})
	results := make(chan error, count)
	for index := range count {
		go func() {
			<-start
			_, err := UpdateApp(ctx, options, "add", fmt.Sprintf("0:com.example.app%d", index))
			results <- err
		}()
	}
	close(start)
	for range count {
		if err := <-results; err != nil {
			t.Fatal(err)
		}
	}
	policy, err := LoadAppPolicy(options.InboundConfig)
	if err != nil {
		t.Fatal(err)
	}
	if len(strings.Split(policy.BypassApps, ",")) != count {
		t.Fatalf("并发写入丢失名单: %s", policy.BypassApps)
	}
}

func TestApplyConfigDiskWriteFailureDoesNotReplaceConfig(t *testing.T) {
	options, destination, source, runtimeContent := configApplyOptions(t)
	isolateConfigApplyHooks(t, false)
	configJournalWrite = func(string, []byte, os.FileMode) error {
		return errors.New("模拟磁盘写入失败")
	}
	withFakeSingBoxResult(t, false, func() {
		if _, err := ApplyConfig(context.Background(), options, "singbox/config.json", source, false, ""); err == nil {
			t.Fatal("disk write failure was accepted")
		}
	})
	content, err := os.ReadFile(destination)
	if err != nil {
		t.Fatal(err)
	}
	if string(content) != oldTestConfig {
		t.Fatalf("static config replaced after disk write failure: %q", content)
	}
	assertRuntimeContent(t, options, runtimeContent)
}
