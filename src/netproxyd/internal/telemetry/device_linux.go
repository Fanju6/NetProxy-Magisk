//go:build linux && !android

package telemetry

import (
	"context"
	"errors"
	"os"
	"strings"

	"golang.org/x/sys/unix"
)

func readDeviceID(ctx context.Context) (string, error) {
	if err := ctx.Err(); err != nil {
		return "", err
	}
	raw, err := os.ReadFile("/etc/machine-id")
	if err != nil {
		return "", errors.New("统计设备标识暂不可读取")
	}
	return desktopID("linux", string(raw))
}

func readCompatibility(ctx context.Context, c compatibility) compatibility {
	if ctx.Err() != nil {
		return c
	}
	if c.Distribution == "" {
		if b, err := os.ReadFile("/etc/os-release"); err == nil {
			c.Distribution, c.OSVersion = distribution(string(b))
		}
	}
	if c.KernelSeries == "" {
		var u unix.Utsname
		if unix.Uname(&u) == nil {
			c.KernelSeries = kernelSeries(unix.ByteSliceToString(u.Release[:]))
		}
	}
	return c
}

func distribution(data string) (string, string) {
	id, version := "other", "unknown"
	for line := range strings.SplitSeq(data, "\n") {
		key, value, _ := strings.Cut(line, "=")
		value = strings.Trim(value, "\"'")
		switch key {
		case "ID":
			switch value {
			case "ubuntu", "debian", "fedora", "arch", "linuxmint", "manjaro", "rhel", "centos", "rocky", "almalinux", "opensuse-leap", "opensuse-tumbleweed", "nixos", "alpine", "deepin", "kali", "pop", "gentoo":
				id = value
			}
		case "VERSION_ID":
			major, minor, _ := strings.Cut(value, ".")
			if minor == "" {
				version = versionNumber(major)
			} else {
				version = kernelSeries(value)
			}
		}
	}
	if id == "other" {
		version = "unknown"
	}
	return id, version
}
