package host

import (
	"bytes"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"errors"
	"os"
	"path/filepath"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/inbound"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
)

func TestEffectiveConfigPreservesNativeFieldsAndOrdering(t *testing.T) {
	dir := t.TempDir()
	source := paths.SingBoxConfig(dir)
	original := []byte(`{"route":{"final":"custom","rules":[{"outbound":"direct"}]},"experimental":{"custom":{"value":9007199254740993}},"inbounds":[{"tag":"user"}],"outbounds":[{"tag":"custom"}],"providers":[{"tag":"external"}]}`)
	if err := os.WriteFile(source, original, 0o600); err != nil {
		t.Fatal(err)
	}
	projection := []jsontext.Value{jsontext.Value(`{"tag":"managed-provider"}`)}
	dest := filepath.Join(dir, "runtime", "config.json")
	inbounds := []jsontext.Value{jsontext.Value(`{"tag":"netproxy-in"}`)}
	if err := writeEffectiveConfig(t.Context(), "", dir, dest, inbound.Runtime{Inbounds: inbounds}, projection); err != nil {
		t.Fatal(err)
	}
	raw, err := os.ReadFile(dest)
	if err != nil {
		t.Fatal(err)
	}
	want := []byte(`{"route":{"final":"custom","rules":[{"outbound":"direct"}]},"experimental":{"custom":{"value":9007199254740993}},"inbounds":[{"tag":"user"},{"tag":"netproxy-in"}],"outbounds":[{"tag":"custom"}],"providers":[{"tag":"external"},{"tag":"managed-provider"}]}`)
	var gotDocument, wantDocument jsontext.Value = bytes.Clone(raw), want
	if err := gotDocument.Canonicalize(jsontext.CanonicalizeRawInts(false)); err != nil {
		t.Fatal(err)
	}
	if err := wantDocument.Canonicalize(jsontext.CanonicalizeRawInts(false)); err != nil {
		t.Fatal(err)
	}
	if !bytes.Equal(gotDocument, wantDocument) {
		t.Fatalf("unexpected assembled configuration: %s", raw)
	}
	if current, err := os.ReadFile(source); err != nil || !bytes.Equal(current, original) {
		t.Fatalf("user configuration changed: %v", err)
	}
	if err := os.WriteFile(source, []byte(`{"providers":{}}`), 0o600); err != nil {
		t.Fatal(err)
	}
	var invalid *json.SemanticError
	if err := writeEffectiveConfig(t.Context(), "", dir, dest, inbound.Runtime{Inbounds: inbounds}, projection); !errors.As(err, &invalid) {
		t.Fatalf("invalid provider array not rejected: %v", err)
	}
	if current, err := os.ReadFile(dest); err != nil || !bytes.Equal(current, raw) {
		t.Fatalf("failed assembly replaced the previous configuration: %v", err)
	}
}

func TestResolveBundledRules(t *testing.T) {
	defaults := t.TempDir()
	path := filepath.Join(defaults, "rules", "remote", "geoip", "cn.srs")
	if err := os.MkdirAll(filepath.Dir(path), 0700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, []byte("fixture"), 0600); err != nil {
		t.Fatal(err)
	}
	doc := map[string]jsontext.Value{"route": []byte(`{"rule_set":[{"tag":["geoip/cn"],"initial_path":"./rules/remote/{tag}.srs"},{"initial_path":"./rules/remote/custom.srs"},{"initial_path":"other.json"}]}`)}
	if err := resolveBundledRules(doc, defaults); err != nil {
		t.Fatal(err)
	}
	var route struct {
		Rules []struct {
			Path string `json:"initial_path"`
		} `json:"rule_set"`
	}
	if err := json.Unmarshal(doc["route"], &route); err != nil {
		t.Fatal(err)
	}
	if route.Rules[0].Path != filepath.Join(defaults, "rules", "remote", "{tag}.srs") || route.Rules[1].Path != "./rules/remote/custom.srs" || route.Rules[2].Path != "other.json" {
		t.Fatal(route)
	}
}
