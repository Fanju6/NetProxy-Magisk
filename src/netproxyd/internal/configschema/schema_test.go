package configschema

import (
	"os"
	"path/filepath"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
)

func TestInitializeCopiesOnlyBundledMarker(t *testing.T) {
	l := paths.New(t.TempDir())
	l.InstallRoot = t.TempDir()
	source := paths.New(l.Defaults()).ConfigSchema()
	if err := os.MkdirAll(filepath.Dir(source), 0700); err != nil {
		t.Fatal(err)
	}
	if err := Initialize(l); err == nil {
		t.Fatal("generated a missing bundled marker")
	}
	const stock = `{ "version": 1 }`
	if err := os.WriteFile(source, []byte(stock), 0600); err != nil {
		t.Fatal(err)
	}
	if err := Initialize(l); err != nil {
		t.Fatal(err)
	}
	if content, err := os.ReadFile(l.ConfigSchema()); err != nil || string(content) != stock {
		t.Fatalf("expected exact bundled marker: %q, %v", content, err)
	}
}

func TestInvalidMarkerIsNeverReplaced(t *testing.T) {
	l := paths.New(t.TempDir())
	l.InstallRoot = filepath.Join("..", "..", "..")
	if err := os.MkdirAll(l.Config(), 0700); err != nil {
		t.Fatal(err)
	}
	for _, input := range []string{`{invalid`, `{"version":0}`, `{"version":2}`, `{"version":1,"other":true}`} {
		if err := os.WriteFile(l.ConfigSchema(), []byte(input), 0600); err != nil {
			t.Fatal(err)
		}
		if err := Initialize(l); err == nil {
			t.Fatalf("accepted %q", input)
		}
		if content, err := os.ReadFile(l.ConfigSchema()); err != nil || string(content) != input {
			t.Fatalf("replaced invalid marker: %q, %v", content, err)
		}
	}
}
