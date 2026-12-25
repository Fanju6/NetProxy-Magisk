package httpapi

import (
	"context"
	"errors"
	"slices"
	"strings"
	"unsafe"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"
)

// 只取可执行文件名，不读取路径、进程参数或窗口标题。
func desktopApps(ctx context.Context) ([]string, error) {
	names := make(map[string]string)
	add := func(name string) {
		key := strings.ToLower(name)
		if strings.HasSuffix(key, ".exe") {
			names[key] = name
		}
	}
	for _, root := range []registry.Key{registry.LOCAL_MACHINE, registry.CURRENT_USER} {
		for _, view := range []uint32{registry.WOW64_64KEY, registry.WOW64_32KEY} {
			k, err := registry.OpenKey(root, `SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths`, registry.ENUMERATE_SUB_KEYS|view)
			if err != nil {
				continue
			}
			keys, err := k.ReadSubKeyNames(-1)
			k.Close()
			if err == nil {
				for _, key := range keys {
					add(key)
				}
			}
		}
	}
	snapshot, err := windows.CreateToolhelp32Snapshot(windows.TH32CS_SNAPPROCESS, 0)
	if err != nil {
		return nil, err
	}
	defer windows.CloseHandle(snapshot)
	var entry windows.ProcessEntry32
	entry.Size = uint32(unsafe.Sizeof(entry))
	for err = windows.Process32First(snapshot, &entry); err == nil; err = windows.Process32Next(snapshot, &entry) {
		if ctx.Err() != nil {
			return nil, ctx.Err()
		}
		add(windows.UTF16ToString(entry.ExeFile[:]))
	}
	if !errors.Is(err, windows.ERROR_NO_MORE_FILES) {
		return nil, err
	}
	result := make([]string, 0, len(names))
	for _, name := range names {
		result = append(result, name)
	}
	slices.Sort(result)
	return result, nil
}
