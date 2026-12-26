//go:build !android

package httpapi

import (
	"image"
	"image/png"
	"os"
	"path/filepath"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func TestLinuxAppIcon(t *testing.T) {
	root := t.TempDir()
	original := systemShares
	systemShares = []string{root}
	defer func() { systemShares = original }()
	path := filepath.Join(root, "icons/hicolor/48x48/apps/demo.png")
	if err := os.MkdirAll(filepath.Dir(path), 0700); err != nil {
		t.Fatal(err)
	}
	f, err := os.Create(path)
	if err != nil {
		t.Fatal(err)
	}
	if err := png.Encode(f, image.NewGray(image.Rect(0, 0, 48, 48))); err != nil {
		t.Fatal(err)
	}
	if err := f.Close(); err != nil {
		t.Fatal(err)
	}

	file := filepath.Join(root, "demo.desktop")
	content := "[Desktop Entry]\nName=Demo\nExec=/usr/bin/demo %u\nIcon=demo\n[Desktop Action help]\nExec=other\n"
	if err := os.WriteFile(file, []byte(content), 0600); err != nil {
		t.Fatal(err)
	}
	dirs := iconDirectories()
	app := launcherApp(file, dirs)
	if app.Identifier != "demo" || app.Label != "Demo" || app.iconPath != path {
		t.Fatal(app)
	}
	checkDesktopIcon(t, platform.Linux, path)
	outside := filepath.Join(t.TempDir(), "other.png")
	if err := os.WriteFile(outside, []byte("private"), 0600); err != nil {
		t.Fatal(err)
	}
	link := filepath.Join(root, "escape.png")
	if err := os.Symlink(outside, link); err != nil {
		t.Fatal(err)
	}
	if linuxIconPath(outside, dirs) != "" || linuxIconPath(link, dirs) != "" || linuxIconPath("../demo", dirs) != "" {
		t.Fatal("图标不允许越过系统共享目录")
	}
	alt := filepath.Join(root, "icons/breeze/apps/48/demo.png")
	if err := os.MkdirAll(filepath.Dir(alt), 0700); err != nil {
		t.Fatal(err)
	}
	if err := os.Rename(path, alt); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(filepath.Dir(path), "demo.svg"), []byte("<svg/>"), 0600); err != nil {
		t.Fatal(err)
	}
	if got := linuxIconPath("demo.svg", iconDirectories()); got != alt {
		t.Fatal("未按图标名回退到其他主题：", got)
	}
}
