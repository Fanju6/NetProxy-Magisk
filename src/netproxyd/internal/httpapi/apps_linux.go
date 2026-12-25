//go:build !android

package httpapi

import (
	"bufio"
	"context"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
)

// 与 sing-box 的 process_name 一致，按可执行文件真实名称匹配。
func desktopApps(ctx context.Context) ([]string, error) {
	entries, err := os.ReadDir("/proc")
	if err != nil {
		return nil, err
	}
	names := []string{}
	for _, entry := range entries {
		if ctx.Err() != nil {
			return nil, ctx.Err()
		}
		if _, err := strconv.Atoi(entry.Name()); err != nil {
			continue
		}
		target, err := os.Readlink(filepath.Join("/proc", entry.Name(), "exe"))
		if err == nil && filepath.IsAbs(target) {
			names = append(names, filepath.Base(strings.TrimSuffix(target, " (deleted)")))
		}
	}
	// 系统菜单只取直接启动的可执行文件，不运行命令或读取用户目录。
	for _, dir := range []string{"/usr/share/applications", "/usr/local/share/applications"} {
		files, _ := os.ReadDir(dir)
		for _, file := range files {
			if ctx.Err() != nil {
				return nil, ctx.Err()
			}
			if !file.Type().IsRegular() || !strings.HasSuffix(file.Name(), ".desktop") {
				continue
			}
			if name := launcherName(filepath.Join(dir, file.Name())); name != "" {
				names = append(names, name)
			}
		}
	}
	slices.Sort(names)
	return slices.Compact(names), nil
}

func launcherName(path string) string {
	f, err := os.Open(path)
	if err != nil {
		return ""
	}
	defer f.Close()
	scan := bufio.NewScanner(f)
	for scan.Scan() {
		command, ok := strings.CutPrefix(scan.Text(), "Exec=")
		if !ok {
			continue
		}
		fields := strings.Fields(command)
		if len(fields) == 0 || strings.HasPrefix(fields[0], "\"") && !strings.HasSuffix(fields[0], "\"") {
			return ""
		}
		name := filepath.Base(strings.Trim(fields[0], "\""))
		switch name {
		case "env", "sh", "bash", "flatpak", "snap", "xdg-open", "gtk-launch", "python", "python3":
			return ""
		}
		return name
	}
	return ""
}
