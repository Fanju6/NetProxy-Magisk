package catalog

import (
	"context"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"encoding/json/jsontext"
	json "encoding/json/v2"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/provider"
)

func projectionJSON(t *testing.T, value any) string {
	t.Helper()
	content, err := json.Marshal(value, jsontext.WithIndent("  "))
	if err != nil {
		t.Fatal(err)
	}
	return string(content)
}

func TestScanAndBuildRuntime(t *testing.T) {
	root := t.TempDir()
	writeGroup(t, root, "default", "同名分组", "local", "本地节点")
	writeGroup(t, root, "remote", "同名分组 (2)", "subscription", "订阅节点")
	progressDir := filepath.Join(t.TempDir(), "progress")
	if err := os.MkdirAll(progressDir, 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(progressDir, "remote.progress.json"), []byte(`{"stage":"convert","current":1}`), 0o600); err != nil {
		t.Fatal(err)
	}

	groups, err := Scan(context.Background(), ScanOptions{
		Root: root, ProgressDir: progressDir, WithNodes: true,
	})
	if err != nil {
		t.Fatal(err)
	}
	if len(groups) != 2 || len(groups[0].Nodes) != 1 {
		t.Fatalf("unexpected groups: %#v", groups)
	}
	if groups[0].Group.RuntimeTag != "同名分组" || groups[1].Group.RuntimeTag != "同名分组 (2)" {
		t.Fatalf("unexpected runtime tags: %#v", groups)
	}
	if string(groups[1].Group.Progress) != `{"stage":"convert","current":1}` {
		t.Fatalf("unexpected progress: %s", groups[1].Group.Progress)
	}

	result, err := BuildRuntime(context.Background(), root)
	if err != nil {
		t.Fatal(err)
	}
	if result.GroupCount != 2 || result.NodeCount != 2 {
		t.Fatalf("unexpected runtime result: %#v", result)
	}
	providers := projectionJSON(t, result.Providers)
	for _, expected := range []string{`"tag": "同名分组"`, `"tag": "同名分组 (2)"`} {
		if !strings.Contains(providers, expected) {
			t.Fatalf("providers missing %s: %s", expected, providers)
		}
	}
}

func TestOfflineInspectionLeavesCatalogTransactionsAlone(t *testing.T) {
	root := t.TempDir()
	tx := filepath.Join(root, stagingDirName, txPrefix+"pending")
	if err := os.MkdirAll(tx, 0700); err != nil {
		t.Fatal(err)
	}
	if _, err := InspectRuntime(t.Context(), root, nil); err == nil {
		t.Fatal("accepted pending transaction")
	}
	if _, err := os.Stat(tx); err != nil {
		t.Fatal(err)
	}
}

func TestConcurrentCreationAllocatesNamesAcrossResourceTypes(t *testing.T) {
	root := t.TempDir()
	const name = "我的机场"
	outcomes := make(chan error, 2)
	for id, kind := range map[string]string{"a": "local", "b": "subscription"} {
		go func() {
			outcomes <- InitializeGroup(t.Context(), GroupOptions{
				Root: root, GroupID: id, Name: " " + name + " ", Type: kind,
				ReservedNames: []string{name + "/existing-outbound"},
			})
		}()
	}
	for range 2 {
		if err := <-outcomes; err != nil {
			t.Fatal(err)
		}
	}
	groups, err := Scan(t.Context(), ScanOptions{Root: root})
	if err != nil {
		t.Fatal(err)
	}
	got := map[string]bool{}
	for _, group := range groups {
		if group.Group.RuntimeTag != group.Group.Name {
			t.Fatalf("name and Provider tag disagree: %+v", group.Group)
		}
		got[group.Group.Name] = true
	}
	if len(got) != 2 || !got[name+" (2)"] || !got[name+" (3)"] {
		t.Fatalf("duplicate or reserved Provider name was allocated: %v", got)
	}
	for _, bad := range []string{"a/b", "a\\b", "a\nb"} {
		if err := InitializeGroup(t.Context(), GroupOptions{Root: root, GroupID: "invalid", Name: bad, Type: "local"}); err == nil {
			t.Fatalf("accepted invalid resource name %q", bad)
		}
	}
}

func TestScanSummaryUsesMetadataWithoutParsingProvider(t *testing.T) {
	root := t.TempDir()
	writeGroup(t, root, "first", "同名分组", "local", "节点一")
	writeGroup(t, root, "second", "同名分组 (2)", "subscription", "节点二")
	updateNodeCount(t, filepath.Join(root, "first", "meta.json"), 7)
	updateNodeCount(t, filepath.Join(root, "second", "meta.json"), 9)
	if err := os.WriteFile(filepath.Join(root, "second", "provider.json"), []byte("invalid"), 0o600); err != nil {
		t.Fatal(err)
	}

	groups, err := Scan(context.Background(), ScanOptions{Root: root, WithNodes: false})
	if err != nil {
		t.Fatalf("摘要扫描不应解析 Provider: %v", err)
	}
	if len(groups) != 2 || groups[0].Group.NodeCount != 7 || groups[1].Group.NodeCount != 9 {
		t.Fatalf("摘要未使用 metadata 节点数: %#v", groups)
	}
	if groups[0].Group.RuntimeTag != "同名分组" || groups[1].Group.RuntimeTag != "同名分组 (2)" {
		t.Fatalf("摘要扫描丢失名称标签: %#v", groups)
	}
	if _, err := Scan(context.Background(), ScanOptions{Root: root, WithNodes: true}); err == nil {
		t.Fatal("节点详情扫描应拒绝损坏的 Provider")
	}
}

func TestRuntimeTagFollowsRenameAndEmptyGroupIsNotProjected(t *testing.T) {
	root := t.TempDir()
	writeGroup(t, root, "ready", "同名分组", "subscription", "可用节点")
	writeGroup(t, root, "empty", "同名分组 (2)", "subscription", "待更新节点")
	if err := os.WriteFile(filepath.Join(root, "empty", "provider.json"), []byte(`{"outbounds":[]}`), 0o600); err != nil {
		t.Fatal(err)
	}
	updateNodeCount(t, filepath.Join(root, "empty", "meta.json"), 0)

	groups, err := Scan(context.Background(), ScanOptions{Root: root, WithNodes: false})
	if err != nil {
		t.Fatal(err)
	}
	for _, group := range groups {
		if group.Group.RuntimeTag != group.Group.Name {
			t.Fatalf("empty duplicate changed summary RuntimeTag: %#v", groups)
		}
	}
	runtimeTag, err := RuntimeTag(context.Background(), root, "ready")
	if err != nil || runtimeTag != "同名分组" {
		t.Fatalf("RuntimeTag = %q, err=%v", runtimeTag, err)
	}

	result, err := BuildRuntime(context.Background(), root)
	if err != nil {
		t.Fatal(err)
	}
	if result.GroupCount != 1 {
		t.Fatalf("runtime result and lookup disagree: result=%+v tag=%q", result, runtimeTag)
	}
	providers := projectionJSON(t, result.Providers)
	if !strings.Contains(providers, `"tag": "同名分组"`) || strings.Contains(providers, `"tag": "同名分组 (2)"`) {
		t.Fatalf("runtime providers used a different tag: %s", providers)
	}

	if err := os.WriteFile(filepath.Join(root, "empty", "provider.json"), []byte(`{"outbounds":[{"type":"socks","tag":"新节点","server":"example.com","server_port":1080}]}`), 0o600); err != nil {
		t.Fatal(err)
	}
	updateNodeCount(t, filepath.Join(root, "empty", "meta.json"), 1)
	metadataPath := filepath.Join(root, "ready", "meta.json")
	metadata, err := LoadMetadata(t.Context(), metadataPath, "ready")
	if err != nil {
		t.Fatal(err)
	}
	metadata.Name = "新名称"
	if err := SaveMetadataAtomic(t.Context(), metadataPath, metadata); err != nil {
		t.Fatal(err)
	}
	runtimeTag, err = RuntimeTag(context.Background(), root, "ready")
	if err != nil || runtimeTag != "新名称" {
		t.Fatalf("RuntimeTag did not follow name edit: %q, err=%v", runtimeTag, err)
	}
	result, err = BuildRuntime(context.Background(), root)
	if err != nil {
		t.Fatal(err)
	}
	if result.GroupCount != 2 {
		t.Fatalf("runtime and lookup disagree after rename and import: result=%+v tag=%q", result, runtimeTag)
	}
}

func TestBuildRuntimeCheckedValidatesEmptyGroupsBeforeProjection(t *testing.T) {
	root := t.TempDir()
	writeGroup(t, root, "active", "资源", "local", "节点")
	writeGroup(t, root, "empty", "待更新", "subscription", "旧节点")
	empty := filepath.Join(root, "empty")
	updateNodeCount(t, filepath.Join(empty, "meta.json"), 0)
	if err := os.WriteFile(filepath.Join(empty, "provider.json"), []byte(`{"outbounds":[]}`), 0o600); err != nil {
		t.Fatal(err)
	}
	var calls int
	result, err := BuildRuntimeChecked(t.Context(), root, func(provider.Document) error {
		calls++
		ctx, cancel := context.WithTimeout(t.Context(), time.Second)
		defer cancel()
		release, err := AcquireRoot(ctx, root)
		if err != nil {
			t.Fatalf("validation must not hold the Catalog lock: %v", err)
		}
		defer release()
		return nil
	})
	if err != nil || calls != 2 || result.GroupCount != 1 || result.NodeCount != 1 {
		t.Fatalf("checked runtime = %+v, calls = %d, err = %v", result, calls, err)
	}
	if err := os.WriteFile(filepath.Join(empty, "provider.json"), []byte("{"), 0o600); err != nil {
		t.Fatal(err)
	}
	if _, err := BuildRuntimeChecked(t.Context(), root, func(provider.Document) error { return nil }); err == nil {
		t.Fatal("invalid empty provider skipped")
	}
	if _, err := BuildRuntime(t.Context(), root); err != nil {
		t.Fatalf("metadata-only projection read an empty provider: %v", err)
	}
}

func BenchmarkScanSummary(b *testing.B) {
	root := b.TempDir()
	for groupIndex := range 40 {
		id := fmt.Sprintf("group-%02d", groupIndex)
		directory := filepath.Join(root, id)
		if err := os.MkdirAll(directory, 0o700); err != nil {
			b.Fatal(err)
		}
		metadata, err := json.Marshal(map[string]any{
			"id": id, "name": id, "type": "subscription", "revision": 1,
			"node_count": 250, "update_interval": 86400, "update_via_proxy": "auto",
		}, json.Deterministic(true))
		if err != nil {
			b.Fatal(err)
		}
		nodes := make([]map[string]any, 250)
		for nodeIndex := range nodes {
			nodes[nodeIndex] = map[string]any{
				"type": "socks", "tag": fmt.Sprintf("node-%03d", nodeIndex),
				"server": "example.com", "server_port": 1080,
			}
		}
		providerDocument, err := json.Marshal(map[string]any{"outbounds": nodes}, json.Deterministic(true))
		if err != nil {
			b.Fatal(err)
		}
		if err := os.WriteFile(filepath.Join(directory, "meta.json"), metadata, 0o600); err != nil {
			b.Fatal(err)
		}
		if err := os.WriteFile(filepath.Join(directory, "provider.json"), providerDocument, 0o600); err != nil {
			b.Fatal(err)
		}
	}

	b.Run("summary", func(b *testing.B) {
		for range b.N {
			if _, err := Scan(context.Background(), ScanOptions{Root: root, WithNodes: false}); err != nil {
				b.Fatal(err)
			}
		}
	})
	b.Run("with-nodes", func(b *testing.B) {
		for range b.N {
			if _, err := Scan(context.Background(), ScanOptions{Root: root, WithNodes: true}); err != nil {
				b.Fatal(err)
			}
		}
	})
	b.Run("one-provider", func(b *testing.B) {
		options := ScanOptions{Root: root, WithNodes: true, ProviderTags: map[string]bool{"group-00": true}}
		for range b.N {
			if _, err := Scan(context.Background(), options); err != nil {
				b.Fatal(err)
			}
		}
	})
}

func TestTargetedScanDoesNotParseOtherProviders(t *testing.T) {
	root := t.TempDir()
	writeGroup(t, root, "default", "本地配置", "local", "LOCAL")
	writeGroup(t, root, "remote", "远程订阅", "subscription", "REMOTE")
	if err := os.WriteFile(filepath.Join(root, "remote", "provider.json"), []byte(`{"outbounds":[`), 0o600); err != nil {
		t.Fatal(err)
	}

	for _, options := range []ScanOptions{
		{Root: root, GroupID: "default", WithNodes: true},
		{Root: root, ProviderTags: map[string]bool{"本地配置": true}, WithNodes: true},
	} {
		groups, err := Scan(context.Background(), options)
		if err != nil {
			t.Fatal(err)
		}
		if len(groups) != 1 || len(groups[0].Nodes) != 1 || groups[0].Nodes[0].Tag != "LOCAL" {
			t.Fatalf("unexpected targeted scan: %#v", groups)
		}
	}
}

func TestSchedule(t *testing.T) {
	root := t.TempDir()
	writeGroup(t, root, "due", "到期订阅", "subscription", "节点一")
	writeGroup(t, root, "future", "未来订阅", "subscription", "节点二")
	writeGroup(t, root, "local", "本地配置", "local", "节点三")
	updateSchedule(t, filepath.Join(root, "due", "meta.json"), true, 100)
	updateSchedule(t, filepath.Join(root, "future", "meta.json"), true, 300)

	result, err := Schedule(context.Background(), root, 200)
	if err != nil {
		t.Fatal(err)
	}
	if result.Nearest != 100 || len(result.Due) != 1 || result.Due[0] != "due" {
		t.Fatalf("unexpected schedule: %#v", result)
	}
	ids, err := GroupIDs(context.Background(), root, "subscription")
	if err != nil {
		t.Fatal(err)
	}
	if len(ids) != 2 || ids[0] != "due" || ids[1] != "future" {
		t.Fatalf("unexpected subscription ids: %#v", ids)
	}
}

func writeGroup(t *testing.T, root, id, name, groupType, tag string) {
	t.Helper()
	directory := filepath.Join(root, id)
	if err := os.MkdirAll(directory, 0o700); err != nil {
		t.Fatal(err)
	}
	metadata, err := json.Marshal(map[string]any{
		"id": id, "name": name, "type": groupType, "revision": 1,
		"node_count": 1, "update_interval": 86400, "update_via_proxy": "auto",
	}, json.Deterministic(true))
	if err != nil {
		t.Fatal(err)
	}
	providerDocument := `{"outbounds":[{"type":"socks","tag":"` + tag + `","server":"example.com","server_port":1080}]}`
	if err := os.WriteFile(filepath.Join(directory, "meta.json"), metadata, 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(directory, "provider.json"), []byte(providerDocument), 0o600); err != nil {
		t.Fatal(err)
	}
}

func readFile(t *testing.T, path string) string {
	t.Helper()
	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	return string(content)
}

func updateSchedule(t *testing.T, path string, enabled bool, epoch int64) {
	t.Helper()
	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	var metadata map[string]any
	if err := json.Unmarshal(content, &metadata); err != nil {
		t.Fatal(err)
	}
	metadata["auto_update"] = enabled
	metadata["next_update_epoch"] = epoch
	content, err = json.Marshal(metadata, json.Deterministic(true))
	if err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, content, 0o600); err != nil {
		t.Fatal(err)
	}
}

func updateNodeCount(t *testing.T, path string, nodeCount int) {
	t.Helper()
	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	var metadata map[string]any
	if err := json.Unmarshal(content, &metadata); err != nil {
		t.Fatal(err)
	}
	metadata["node_count"] = nodeCount
	content, err = json.Marshal(metadata, json.Deterministic(true))
	if err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, content, 0o600); err != nil {
		t.Fatal(err)
	}
}
