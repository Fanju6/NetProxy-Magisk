//go:build android || (!linux && !windows)

package httpapi

import (
	"context"
	"errors"
)

func desktopApps(context.Context) ([]desktopApp, error) {
	return nil, errors.New("当前平台不支持按进程选择应用")
}

func desktopIcon(context.Context, string) []byte { return nil }
