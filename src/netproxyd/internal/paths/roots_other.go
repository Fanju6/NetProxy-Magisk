//go:build !windows

package paths

import (
	"os"
	"runtime"
)

const exeSuffix = ""

func homeDir() string {
	if home := os.Getenv("NETPROXY_HOME"); home != "" {
		return home
	}
	if runtime.GOOS == "linux" {
		return "/var/lib/netproxy"
	}
	return "/data/adb/netproxy"
}

func stateDir(string) string {
	if dir := os.Getenv("NETPROXY_STATE_DIR"); dir != "" {
		return dir
	}
	if runtime.GOOS == "linux" {
		return "/run/netproxy"
	}
	return "/dev/netproxy"
}
