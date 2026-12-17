package service

import (
	"errors"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/serviceapi/apitest"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"google.golang.org/protobuf/encoding/protowire"
)

func TestResolveConfiguredPolicyGroupsUsesProvidedContent(t *testing.T) {
	options := Options{SingBoxConfig: filepath.Join(t.TempDir(), "missing.json")}
	content := []byte(`{"outbounds":[{"type":"direct","tag":"direct"},
		{"type":"selector","tag":"S","outbounds":["direct"],"default":"direct"},
		{"type":"urltest","tag":"U","outbounds":["S"]},
		{"type":"loadbalance","tag":"L","outbounds":["U"]}]}`)
	snapshot, err := ResolveConfiguredPolicyGroups(t.Context(), options, content)
	if err != nil || snapshot.Live || len(snapshot.Groups) != 3 {
		t.Fatalf("unexpected configured groups: %+v, %v", snapshot, err)
	}
	for i, tag := range []string{"S", "U", "L"} {
		group := snapshot.Groups[i]
		if group.Tag != tag || len(group.Items) != 1 || group.Items[0].Tag != []string{"direct", "S", "U"}[i] {
			t.Fatalf("unexpected member: %+v", group)
		}
	}
}

func TestInvalidRecordedStateIsNotReportedAsStopped(t *testing.T) {
	path := filepath.Join(t.TempDir(), "state.json")
	options := Options{StateFile: path, SingBoxConfig: modeConfigFixture(t, t.TempDir(), "Rule")}
	if state, err := ReadStatus(t.Context(), options); err != nil || state.State != "stopped" {
		t.Fatalf("missing state: %+v %v", state, err)
	}
	for _, content := range []string{"{", `{"state":"unknown"}`, `{"state":"ready","pid":-1}`} {
		if err := os.WriteFile(path, []byte(content), 0o600); err != nil {
			t.Fatal(err)
		}
		if _, err := ReadStatus(t.Context(), options); err == nil {
			t.Fatal("invalid state returned a status")
		}
		if _, err := ReadPolicyGroups(t.Context(), options); err == nil {
			t.Fatal("invalid state returned a runtime or offline snapshot")
		}
	}
}

func TestPolicyOfflineSelectionRequiresStoppedCore(t *testing.T) {
	path := filepath.Join(t.TempDir(), "state.json")
	options := Options{StateFile: path, SingBoxConfig: modeConfigFixture(t, t.TempDir(), "Rule"), SingBoxPath: filepath.Join(t.TempDir(), "missing")}
	for _, state := range []string{"preparing", "starting", "stopping", "failed", "stopped"} {
		if err := os.WriteFile(path, []byte(`{"state":"`+state+`"}`), 0600); err != nil {
			t.Fatal(err)
		}
		snapshot, err := ReadPolicyGroups(t.Context(), options)
		if err != nil || snapshot.Live || snapshot.CanSelectOffline != (state == "failed" || state == "stopped") {
			t.Fatalf("state=%s canSelect=%v err=%v", state, snapshot.CanSelectOffline, err)
		}
	}
}

func TestPolicyOperationsDoNotReplayUnconfirmedWrites(t *testing.T) {
	const identity = 1700000000123
	path := filepath.Join(t.TempDir(), "state.json")
	if err := os.WriteFile(path, []byte(`{"state":"ready","pid":123,"core_started_at_millis":1700000000123}`), 0o600); err != nil {
		t.Fatal(err)
	}
	withServiceProcess(t, 123)
	var selects, delays atomic.Int32
	appendField := func(data []byte, field protowire.Number, value string) []byte {
		return protowire.AppendString(protowire.AppendTag(data, field, protowire.BytesType), value)
	}
	member := appendField(nil, 1, "Example/node")
	group := appendField(nil, 1, "Custom")
	group = appendField(group, 2, "selector")
	group = protowire.AppendVarint(protowire.AppendTag(group, 3, protowire.VarintType), 1)
	group = appendField(group, 4, "direct")
	group = protowire.AppendBytes(protowire.AppendTag(group, 6, protowire.BytesType), member)
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var payload []byte
		switch r.URL.Path {
		case "/daemon.StartedService/GetStartedAt":
			payload = protowire.AppendVarint(protowire.AppendTag(nil, 1, protowire.VarintType), identity)
		case "/daemon.StartedService/SubscribeGroups":
			if selects.Load() != 0 {
				http.Error(w, "private fixture error", http.StatusServiceUnavailable)
				return
			}
			payload = protowire.AppendBytes(protowire.AppendTag(nil, 1, protowire.BytesType), group)
		case "/daemon.StartedService/SelectOutbound":
			selects.Add(1)
		case "/daemon.StartedService/URLTest":
			delays.Add(1)
		default:
			t.Errorf("unexpected RPC %s", r.URL.Path)
			http.NotFound(w, r)
			return
		}
		writeServiceAPIFrame(t, w, payload)
	}))
	defer server.Close()
	options := Options{StateFile: path, ServiceAPI: apitest.Runtime(t, server.URL), RequestTimeout: time.Second}
	target := PolicyTarget{GroupTag: "Custom", CoreStartedAtMillis: identity}
	if err := RequestPolicyDelay(t.Context(), options, target); err != nil || delays.Load() != 1 {
		t.Fatalf("expected one accepted async delay request, got %d: %v", delays.Load(), err)
	}
	if _, err := SelectPolicyGroup(t.Context(), options, target, "not-a-member"); err == nil || selects.Load() != 0 {
		t.Fatalf("invalid member reached write: %v, calls %d", err, selects.Load())
	}
	_, err := SelectPolicyGroup(t.Context(), options, target, "Example/node")
	var operation *Error
	if !errors.As(err, &operation) || operation.Code != "policy.outcome_unknown" || strings.Contains(err.Error(), "private fixture") || selects.Load() != 1 {
		t.Fatalf("unconfirmed selection was retried, leaked, or reported as confirmed: %v, calls %d", err, selects.Load())
	}
}
