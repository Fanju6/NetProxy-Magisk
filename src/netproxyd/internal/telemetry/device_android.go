package telemetry

import (
	"context"
	"errors"
	"os"
	"os/exec"
	"time"
)

func readDeviceID(ctx context.Context) (string, error) {
	ctx, cancel := context.WithTimeout(ctx, 2*time.Second)
	defer cancel()
	if err := ctx.Err(); err != nil {
		return "", err
	}
	// 固定用户 0 并从 Root 查询，避免应用签名或当前用户改变统计身份。
	output, err := exec.CommandContext(ctx, "/system/bin/settings", "--user", "0", "get", "secure", "android_id").Output()
	if ctx.Err() != nil {
		return "", ctx.Err()
	}
	if err != nil {
		return "", errors.New("统计设备标识暂不可读取")
	}
	return hashDeviceID(string(output))
}

func readCompatibility(ctx context.Context, current compatibility) compatibility {
	ctx, cancel := context.WithTimeout(ctx, 2*time.Second)
	defer cancel()
	if current.RootFramework == "" {
		current.RootFramework = rootFramework(func(path string) bool {
			_, err := os.Stat(path)
			return err == nil
		})
	}
	if current.AndroidAPI == "" {
		current.AndroidAPI = readSystemValue(ctx, versionNumber, "/system/bin/getprop", "ro.build.version.sdk")
	}
	if current.OSVersion == "" {
		current.OSVersion = readSystemValue(ctx, versionNumber, "/system/bin/getprop", "ro.build.version.release")
	}
	if current.KernelSeries == "" {
		current.KernelSeries = readSystemValue(ctx, kernelSeries, "/system/bin/uname", "-r")
	}
	if current.Manufacturer == "" {
		current.Manufacturer = readSystemValue(ctx, manufacturer, "/system/bin/getprop", "ro.product.manufacturer")
	}
	return current
}

func readSystemValue(ctx context.Context, normalize func(string) string, command string, args ...string) string {
	if ctx.Err() != nil {
		return ""
	}
	output, err := exec.CommandContext(ctx, command, args...).Output()
	if err != nil || ctx.Err() != nil {
		return ""
	}
	return normalize(string(output))
}
