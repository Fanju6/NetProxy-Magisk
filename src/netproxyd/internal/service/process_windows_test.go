package service

import (
	"os"
	"os/exec"
	"path/filepath"
	"testing"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func TestWindowsTracksAndStopsOnlyOwnedCore(t *testing.T) {
	if os.Getenv("NETPROXY_TEST_CORE_CHILD") == "1" {
		time.Sleep(20 * time.Second)
		return
	}
	executable, err := os.Executable()
	if err != nil {
		t.Fatal(err)
	}
	command := exec.Command(executable, "-test.run=^TestWindowsTracksAndStopsOnlyOwnedCore$")
	command.Env = append(os.Environ(), "NETPROXY_TEST_CORE_CHILD=1")
	if err := startOwnedCore(command, func(*os.ProcessState) { t.Error("主动停止不应触发异常退出回调") }); err != nil {
		t.Fatal(err)
	}
	pid := command.Process.Pid
	t.Cleanup(func() { _ = SignalOwnedCore(pid, true) })
	if FindProcess(executable, pid) != pid || FindProcess(executable+".other", pid) != 0 {
		t.Fatal("process lookup did not verify its owner and path")
	}
	dir := t.TempDir()
	options := Options{
		Platform: platform.Windows, SingBoxPath: executable,
		SingBoxConfig: modeConfigFixture(t, dir, "Rule"), StateFile: filepath.Join(dir, "service.json"),
	}
	writeReadyServiceState(t, options.StateFile, pid)
	assertRecordedStatus := func(want string, expectedPID int) {
		t.Helper()
		status, err := ReadRecordedStatus(t.Context(), options)
		gotPID := 0
		if status.PID != nil {
			gotPID = *status.PID
		}
		if err != nil || status.State != want || gotPID != expectedPID ||
			(status.Error == "") != (want == "ready") {
			t.Fatalf("状态=%+v, err=%v; want %q pid=%d", status, err, want, expectedPID)
		}
	}
	if !MatchesProcess(executable, pid) || MatchesProcess(executable+".other", pid) || MatchesProcess(executable, 0) {
		t.Fatal("未按 Windows 受管进程严格确认 PID 和路径")
	}
	assertRecordedStatus("ready", pid)
	writeReadyServiceState(t, options.StateFile, os.Getpid())
	assertRecordedStatus("failed", 0)
	writeReadyServiceState(t, options.StateFile, pid)
	if err := SignalOwnedCore(os.Getpid(), true); err != nil || FindProcess(executable, pid) != pid {
		t.Fatal("unowned process affected")
	}
	if err := SignalOwnedCore(pid, true); err != nil {
		t.Fatal(err)
	}
	deadline := time.Now().Add(5 * time.Second)
	for FindProcess(executable, pid) != 0 && time.Now().Before(deadline) {
		time.Sleep(10 * time.Millisecond)
	}
	if FindProcess(executable, pid) != 0 {
		t.Fatal("terminated child is still registered")
	}
	assertRecordedStatus("failed", 0)
}
