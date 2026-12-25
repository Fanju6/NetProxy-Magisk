package host

import (
	"bytes"
	"context"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"strconv"
	"strings"
	"syscall"
	"testing"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi/apitest"
)

func TestStartFailureReason(t *testing.T) {
	fatal := func(message string) error {
		return &lifecycleFailure{"service.core_fatal", message, readyFailure(syscall.ECONNREFUSED)}
	}
	for _, tc := range []struct {
		stage string
		err   error
		want  string
	}{
		{"state", nil, ""},
		{"check", errors.New("invalid fixture"), "config_invalid"},
		{"launch", os.ErrPermission, "permission_denied"},
		{"ready", readyFailure(context.DeadlineExceeded), "api_timeout"},
		{"ready", readyFailure(syscall.ECONNREFUSED), "api_refused"},
		{"ready", &lifecycleFailure{"service.core_exit", "", syscall.ECONNREFUSED}, "core_exit"},
		{"ready", errors.Join(fatal("listen tcp: bind: address already in use"), os.ErrPermission), "port_in_use"},
		{"ready", fatal("bind: Only one usage of each socket address is normally permitted."), "port_in_use"},
		{"ready", fatal("initial rule-set: private.example: operation not permitted"), "rule_set"},
		{"ready", fatal("create tun: permission denied"), "permission_denied"},
		{"ready", fatal("private.example"), "core_fatal"},
	} {
		if got := startFailureReason(tc.stage, tc.err); got != tc.want {
			t.Errorf("%s: got %q, want %q", tc.stage, got, tc.want)
		}
	}
}

func TestReadinessDiagnosticsKeepStatusNotResponseBody(t *testing.T) {
	if !serviceProcessAlive(os.Getpid()) {
		t.Skip("readiness probe requires procfs")
	}
	for _, test := range []struct {
		status int
		code   string
	}{
		{http.StatusUnauthorized, "service.api_auth"},
		{http.StatusServiceUnavailable, "service.api_unavailable"},
	} {
		t.Run(test.code, func(t *testing.T) {
			server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
				http.Error(w, "private-response-marker", test.status)
			}))
			defer server.Close()
			_, err := waitForServiceReady(t.Context(), Options{ServiceAPI: apitest.Runtime(t, server.URL)}, os.Getpid(), 200*time.Millisecond, 0)
			if err == nil {
				t.Fatal("unusable endpoint reported ready")
			}
			code, reason := operationFailure(err)
			if code != test.code || startFailureReason("ready", err) != strings.TrimPrefix(test.code, "service.") || !strings.Contains(reason, "HTTP "+strconv.Itoa(test.status)) || strings.Contains(reason, "private-response-marker") {
				t.Fatalf("unexpected probe diagnostics: %s %s", code, reason)
			}
		})
	}
	ctx, cancel := context.WithCancel(t.Context())
	cancel()
	if _, err := waitForServiceReady(ctx, Options{}, os.Getpid(), time.Second, 0); !errors.Is(err, context.Canceled) {
		t.Fatalf("cancel lost: %v", err)
	}
}

func readyTestServer(t *testing.T, secret string, identity byte) string {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Authorization") != "Bearer "+secret {
			w.WriteHeader(http.StatusUnauthorized)
			return
		}
		// gRPC-Web: version.api_version (field 2) or started_at.unix_milli (field 1).
		if strings.HasSuffix(r.URL.Path, "/GetVersion") {
			w.Write([]byte{0, 0, 0, 0, 2, 16, 1})
			return
		}
		w.Write([]byte{0, 0, 0, 0, 2, 8, identity})
	}))
	t.Cleanup(srv.Close)
	return srv.URL
}

func TestInvalidReloadPreservesServiceEndpoint(t *testing.T) {
	options, destination, _, _ := configApplyOptions(t)
	isolateConfigApplyHooks(t, true)
	old := apitest.Runtime(t, readyTestServer(t, "fixture", 1))
	data, err := os.ReadFile(old.Config)
	if err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(options.ServiceAPI.Config, data, 0600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(destination, []byte("{}"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := reloadWithTransaction(t.Context(), options); err == nil || !strings.Contains(err.Error(), "Service API") {
		t.Fatalf("unexpected reload result: %v", err)
	}
	options.ServiceAPI.Activate(nil)
	if got, err := serviceStartedAtMillis(t.Context(), options); err != nil || got != 1 {
		t.Fatalf("old endpoint not restored: %d, %v", got, err)
	}
}

func TestServiceEndpointSwitchRequiresReadyCore(t *testing.T) {
	if !serviceProcessAlive(os.Getpid()) {
		t.Skip("requires procfs")
	}

	options := Options{ServiceAPI: apitest.Runtime(t, readyTestServer(t, "fixture", 1))}
	check := func(want int64) {
		t.Helper()
		if got, err := serviceStartedAtMillis(t.Context(), options); err != nil || got != want {
			t.Fatalf("identity=%d, want %d: %v", got, want, err)
		}
	}
	check(1)
	next := apitest.Runtime(t, readyTestServer(t, "next", 2))
	data, err := os.ReadFile(next.Config)
	if err != nil {
		t.Fatal(err)
	}
	write := func(content []byte) {
		if err := os.WriteFile(options.ServiceAPI.Config, content, 0600); err != nil {
			t.Fatal(err)
		}
	}
	write(data)
	if _, err := waitForServiceReady(t.Context(), options, os.Getpid(), 100*time.Millisecond, 1); err == nil {
		t.Fatal("wrong credential accepted")
	}
	check(1)
	write(bytes.Replace(data, []byte("fixture"), []byte("next"), 1))
	if _, err := waitForServiceReady(t.Context(), options, os.Getpid(), time.Second, 1); err != nil {
		t.Fatal(err)
	}
	check(2)
}

func TestCoreLogEvidenceAndFailureState(t *testing.T) {
	options := newTestOptions(t.TempDir())
	if err := ensureLifecycleStateDir(options); err != nil {
		t.Fatal(err)
	}
	path, _ := LogFile(options, "core")
	if err := os.WriteFile(path, []byte("FATAL[0000] older-attempt-marker\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	checkpoint := checkpointCoreLog(path)
	cause := errors.New("sing-box exited before ready")
	if err := checkpoint.failure(path, cause); err != cause {
		t.Fatalf("previous failure included: %v", err)
	}
	file, err := os.OpenFile(path, os.O_APPEND|os.O_WRONLY, 0o600)
	if err != nil {
		t.Fatal(err)
	}
	_, err = file.WriteString("+0800 2026-11-25 12:00:00 FATAL invalid outbound; url=https://example.invalid/diagnostic-secret-marker\n")
	if err = errors.Join(err, file.Close()); err != nil {
		t.Fatal(err)
	}
	failure := checkpoint.failure(path, cause)
	err = failServiceStart(options, 0, 0, "service.ready_failed", "", failure)
	if got := startFailureReason("ready", err); got != "core_fatal" {
		t.Fatalf("start reason: %s", got)
	}
	if !errors.Is(err, cause) {
		t.Fatalf("original error lost: %v", err)
	}
	state, err := ReadServiceState(options.StateFile)
	if err != nil || state.State != "failed" || !strings.Contains(state.Error, "invalid outbound") {
		t.Fatalf("failure summary not persisted: %+v, %v", state, err)
	}
	log, err := ReadLog(options, "service", 10)
	if err != nil || len(log.Entries) != 1 || log.Entries[0].ErrorCode != "service.core_fatal" || !strings.Contains(log.Content, "invalid outbound") {
		t.Fatalf("diagnostic not shown in service log: %+v, %v", log, err)
	}
	for _, marker := range []string{"older-attempt-marker", "diagnostic-secret-marker"} {
		if strings.Contains(state.Error+log.Content, marker) {
			t.Fatalf("unexpected marker in service diagnostics: %s", marker)
		}
	}
	if err := os.WriteFile(path, []byte("FATAL[0000] different-attempt-after-clear\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := checkpoint.failure(path, cause); err != cause {
		t.Fatalf("log was replaced by a truncation: %v", err)
	}
}

func TestCheckOutputIsBounded(t *testing.T) {
	var capture configCheckOutput
	data := []byte(strings.Repeat("x", lifecycleEvidenceLimit+1024))
	if n, err := io.Copy(&capture, io.LimitReader(bytes.NewReader(data), int64(len(data)))); err != nil || n != int64(len(data)) || capture.buffer.Len() != lifecycleEvidenceLimit {
		t.Fatalf("bounded capture len=%d, consumed=%d, err=%v", capture.buffer.Len(), n, err)
	}
}
