//go:build !android

package httpapi

import (
	"bufio"
	"bytes"
	"context"
	"image/png"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"time"
)

var systemShares = []string{"/usr/local/share", "/usr/share"}

const thumbnailer = "/usr/bin/gdk-pixbuf-thumbnailer"

func desktopApps(ctx context.Context) ([]desktopApp, error) {
	entries, err := os.ReadDir("/proc")
	if err != nil {
		return nil, err
	}
	apps := make(map[string]desktopApp)
	for _, entry := range entries {
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		if _, err := strconv.Atoi(entry.Name()); err != nil {
			continue
		}
		target, err := os.Readlink(filepath.Join("/proc", entry.Name(), "exe"))
		if err == nil && filepath.IsAbs(target) {
			name := filepath.Base(strings.TrimSuffix(target, " (deleted)"))
			apps[name] = desktopApp{Identifier: name}
		}
	}
	dirs := iconDirectories()
	for _, root := range systemShares {
		dir := filepath.Join(root, "applications")
		files, _ := os.ReadDir(dir)
		for _, file := range files {
			if err := ctx.Err(); err != nil {
				return nil, err
			}
			if !file.Type().IsRegular() || !strings.HasSuffix(file.Name(), ".desktop") {
				continue
			}
			app := launcherApp(filepath.Join(dir, file.Name()), dirs)
			if app.Identifier != "" && apps[app.Identifier].iconPath == "" {
				apps[app.Identifier] = app
			}
		}
	}
	result := make([]desktopApp, 0, len(apps))
	for _, app := range apps {
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		if app.iconPath == "" {
			app.iconPath = linuxIconPath(app.Identifier, dirs)
		}
		result = append(result, app)
	}
	return result, nil
}

// 只读取主入口，不运行 Exec，不把附加动作或启动器当作匹配进程。
func launcherApp(path string, dirs []string) desktopApp {
	f, err := os.Open(path)
	if err != nil {
		return desktopApp{}
	}
	defer f.Close()
	var name, label, icon string
	main := false
	scan := bufio.NewScanner(f)
	for scan.Scan() {
		line := strings.TrimSpace(scan.Text())
		if strings.HasPrefix(line, "[") {
			if main {
				break
			}
			main = line == "[Desktop Entry]"
			continue
		}
		if !main {
			continue
		}
		key, value, _ := strings.Cut(line, "=")
		switch key {
		case "Name":
			label = value
		case "Icon":
			icon = value
		case "Exec":
			fields := strings.Fields(value)
			if len(fields) == 0 || strings.HasPrefix(fields[0], "\"") && !strings.HasSuffix(fields[0], "\"") {
				return desktopApp{}
			}
			name = filepath.Base(strings.Trim(fields[0], "\""))
		}
	}
	switch name {
	case "", "env", "sh", "bash", "flatpak", "snap", "xdg-open", "gtk-launch", "python", "python3":
		return desktopApp{}
	}
	return desktopApp{Identifier: name, Label: label, iconPath: linuxIconPath(icon, dirs)}
}

// 每轮清单只探测一次已安装的主题目录，优先标准主题和常用尺寸。
func iconDirectories() []string {
	var dirs []string
	add := func(path string) {
		if info, err := os.Stat(path); err == nil && info.IsDir() {
			dirs = append(dirs, path)
		}
	}
	for _, root := range systemShares {
		themes := []string{"hicolor", "Adwaita"}
		entries, _ := os.ReadDir(filepath.Join(root, "icons"))
		for _, entry := range entries {
			if entry.IsDir() && entry.Name() != "hicolor" && entry.Name() != "Adwaita" {
				themes = append(themes, entry.Name())
			}
		}
		for _, theme := range themes {
			base := filepath.Join(root, "icons", theme)
			for _, size := range []string{"128x128", "96x96", "64x64", "48x48", "256x256", "32x32", "scalable", "512x512", "24x24", "16x16"} {
				add(filepath.Join(base, size, "apps"))
			}
			// Breeze 等主题使用 apps/48 而不是 48x48/apps。
			for _, size := range []string{"64", "48", "32", "scalable"} {
				add(filepath.Join(base, "apps", size))
			}
		}
		add(filepath.Join(root, "pixmaps"))
	}
	return dirs
}

func linuxIconPath(icon string, dirs []string) string {
	if filepath.IsAbs(icon) {
		return systemIcon(icon)
	}
	if icon == "" || filepath.Base(icon) != icon || icon == "." || icon == ".." {
		return ""
	}
	switch ext := filepath.Ext(icon); ext {
	case ".png", ".svg", ".xpm":
		icon = strings.TrimSuffix(icon, ext)
	}
	// PNG 可直接交付，优先于需要额外启动缩略图进程的格式。
	for _, suffix := range []string{".png", ".svg", ".xpm"} {
		for _, dir := range dirs {
			if p := systemIcon(filepath.Join(dir, icon+suffix)); p != "" {
				return p
			}
		}
	}
	return ""
}

// 仅接受系统共享目录内的普通图像，符号链接也不能越界。
func systemIcon(path string) string {
	info, err := os.Stat(path)
	if err != nil || !info.Mode().IsRegular() || info.Size() == 0 || info.Size() > 2<<20 {
		return ""
	}
	real, err := filepath.EvalSymlinks(path)
	if err != nil {
		return ""
	}
	switch filepath.Ext(real) {
	case ".png":
	case ".svg", ".xpm":
		if _, err := exec.LookPath(thumbnailer); err != nil {
			return ""
		}
	default:
		return ""
	}
	for _, root := range systemShares {
		if strings.HasPrefix(real, root+"/") {
			return real
		}
	}
	return ""
}

func desktopIcon(ctx context.Context, path string) []byte {
	path = systemIcon(path)
	if path == "" {
		return nil
	}
	if filepath.Ext(path) == ".png" {
		f, err := os.Open(path)
		if err != nil {
			return nil
		}
		defer f.Close()
		data, err := io.ReadAll(io.LimitReader(f, 256<<10+1))
		if err != nil {
			return nil
		}
		cfg, err := png.DecodeConfig(bytes.NewReader(data))
		if err == nil && cfg.Width <= 256 && cfg.Height <= 256 && len(data) <= 256<<10 {
			return data
		}
	}
	// 可选的系统解码器仅转换可信目录中的图标，不依赖图形会话。
	ctx, cancel := context.WithTimeout(ctx, 2*time.Second)
	defer cancel()
	data, err := exec.CommandContext(ctx, thumbnailer, "-s", "96", path, "/dev/stdout").Output()
	if err != nil {
		return nil
	}
	return data
}
