package httpapi

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"image"
	"image/png"
	"path/filepath"
	"runtime"
	"strings"
	"unsafe"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"
)

// 运行中的进程优先于注册项。路径仅用于本机读取资源，不参与匹配和响应。
func desktopApps(ctx context.Context) ([]desktopApp, error) {
	apps := make(map[string]desktopApp)
	add := func(name string, path func() string) {
		key := strings.ToLower(name)
		if !strings.HasSuffix(key, ".exe") || apps[key].iconPath != "" {
			return
		}
		app := desktopApp{Identifier: name}
		if p := path(); localExecutable(p, name) {
			app.iconPath = p
			app.Label = fileDescription(p)
		}
		apps[key] = app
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
		add(windows.UTF16ToString(entry.ExeFile[:]), func() string {
			proc, err := windows.OpenProcess(windows.PROCESS_QUERY_LIMITED_INFORMATION, false, entry.ProcessID)
			if err != nil {
				return ""
			}
			defer windows.CloseHandle(proc)
			var buf [1024]uint16
			n := uint32(len(buf))
			if windows.QueryFullProcessImageName(proc, 0, &buf[0], &n) != nil {
				return ""
			}
			return windows.UTF16ToString(buf[:n])
		})
	}
	if !errors.Is(err, windows.ERROR_NO_MORE_FILES) {
		return nil, err
	}

	for _, root := range []registry.Key{registry.LOCAL_MACHINE, registry.CURRENT_USER} {
		for _, view := range []uint32{registry.WOW64_64KEY, registry.WOW64_32KEY} {
			k, err := registry.OpenKey(root, `SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths`, registry.ENUMERATE_SUB_KEYS|view)
			if err != nil {
				continue
			}
			names, _ := k.ReadSubKeyNames(-1)
			for _, name := range names {
				if ctx.Err() != nil {
					k.Close()
					return nil, ctx.Err()
				}
				add(name, func() string {
					item, err := registry.OpenKey(k, name, registry.QUERY_VALUE|view)
					if err != nil {
						return ""
					}
					defer item.Close()
					path, kind, _ := item.GetStringValue("")
					if kind == registry.EXPAND_SZ {
						path, _ = registry.ExpandString(path)
					}
					return strings.Trim(path, "\" ")
				})
			}
			k.Close()
		}
	}
	result := make([]desktopApp, 0, len(apps))
	for _, app := range apps {
		if app.iconPath != "" && !hasIcon(app.iconPath) {
			app.iconPath = ""
		}
		result = append(result, app)
	}
	return result, nil
}

func localExecutable(path, name string) bool {
	if !filepath.IsAbs(path) || len(filepath.VolumeName(path)) != 2 || !strings.EqualFold(filepath.Base(path), name) {
		return false
	}
	root, err := windows.UTF16PtrFromString(path[:3])
	return err == nil && windows.GetDriveType(root) == windows.DRIVE_FIXED
}

func fileDescription(path string) string {
	var zero windows.Handle
	n, err := windows.GetFileVersionInfoSize(path, &zero)
	if err != nil || n == 0 || n > 1<<20 {
		return ""
	}
	buf := make([]byte, n)
	data := unsafe.Pointer(&buf[0])
	if windows.GetFileVersionInfo(path, 0, n, data) != nil {
		return ""
	}
	var lang *[2]uint16
	if windows.VerQueryValue(data, `\VarFileInfo\Translation`, unsafe.Pointer(&lang), &n) != nil || n < 4 {
		return ""
	}
	var value *uint16
	field := fmt.Sprintf(`\StringFileInfo\%04x%04x\FileDescription`, lang[0], lang[1])
	if windows.VerQueryValue(data, field, unsafe.Pointer(&value), &n) != nil || n == 0 {
		return ""
	}
	return strings.TrimSpace(windows.UTF16ToString(unsafe.Slice(value, n)))
}

var (
	user32       = windows.NewLazySystemDLL("user32.dll")
	gdi32        = windows.NewLazySystemDLL("gdi32.dll")
	extractIcon  = user32.NewProc("PrivateExtractIconsW")
	drawIcon     = user32.NewProc("DrawIconEx")
	destroyIcon  = user32.NewProc("DestroyIcon")
	createDC     = gdi32.NewProc("CreateCompatibleDC")
	deleteDC     = gdi32.NewProc("DeleteDC")
	createDIB    = gdi32.NewProc("CreateDIBSection")
	selectObject = gdi32.NewProc("SelectObject")
	deleteObject = gdi32.NewProc("DeleteObject")
	flush        = gdi32.NewProc("GdiFlush")
)

// 空句柄数组只计数，避免为没有图标的进程发送无效请求。
func hasIcon(path string) bool {
	filename, err := windows.UTF16PtrFromString(path)
	if err != nil || extractIcon.Find() != nil {
		return false
	}
	n, _, _ := extractIcon.Call(uintptr(unsafe.Pointer(filename)), 0, 0, 0, 0, 0, 0, 0)
	return n != 0 && uint32(n) != ^uint32(0)
}

// 从 EXE 资源提取图标，不启动目标程序。GDI 使用自顶向下的预乘 BGRA。
func desktopIcon(_ context.Context, path string) []byte {
	const size = 96
	filename, err := windows.UTF16PtrFromString(path)
	if err != nil || extractIcon.Find() != nil {
		return nil
	}
	var icon uintptr
	count, _, _ := extractIcon.Call(uintptr(unsafe.Pointer(filename)), 0, size, size, uintptr(unsafe.Pointer(&icon)), 0, 1, 0)
	if count != 1 || icon == 0 {
		return nil
	}
	defer destroyIcon.Call(icon)
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	dc, _, _ := createDC.Call(0)
	if dc == 0 {
		return nil
	}
	defer deleteDC.Call(dc)
	// BITMAPINFOHEADER: 长度、宽、高、单平面 32 位真彩色。
	header := [10]int32{40, size, -size, 32<<16 | 1}
	var pixels *byte
	bitmap, _, _ := createDIB.Call(dc, uintptr(unsafe.Pointer(&header)), 0, uintptr(unsafe.Pointer(&pixels)), 0, 0)
	if bitmap == 0 {
		return nil
	}
	defer deleteObject.Call(bitmap)
	prev, _, _ := selectObject.Call(dc, bitmap)
	if prev == 0 || pixels == nil {
		return nil
	}
	defer selectObject.Call(dc, prev)
	buf := unsafe.Slice(pixels, size*size*4)
	clear(buf)
	if ok, _, _ := drawIcon.Call(dc, 0, 0, icon, size, size, 0, 0, 3); ok == 0 {
		return nil
	}
	flush.Call()
	rgba := image.NewRGBA(image.Rect(0, 0, size, size))
	copy(rgba.Pix, buf)
	visible := false
	for i := 0; i < len(rgba.Pix); i += 4 {
		rgba.Pix[i], rgba.Pix[i+2] = rgba.Pix[i+2], rgba.Pix[i]
		visible = visible || rgba.Pix[i+3] != 0
	}
	if !visible {
		// 旧式图标使用独立的黑白遮罩，不包含 alpha 通道。
		if ok, _, _ := drawIcon.Call(dc, 0, 0, icon, size, size, 0, 0, 1); ok == 0 {
			return nil
		}
		flush.Call()
		for i := 0; i < len(buf); i += 4 {
			rgba.Pix[i+3] = ^buf[i]
		}
	}
	var out bytes.Buffer
	if png.Encode(&out, rgba) != nil {
		return nil
	}
	return out.Bytes()
}
