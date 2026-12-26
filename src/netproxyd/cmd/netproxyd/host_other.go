//go:build !windows

package main

import (
	"context"
	"time"

	"golang.org/x/sys/unix"
)

func systemUptime() time.Duration {
	var ts unix.Timespec
	if unix.ClockGettime(unix.CLOCK_BOOTTIME, &ts) != nil {
		return 0
	}
	return time.Duration(ts.Nano())
}

func runHost(args []string) error { return run(context.Background(), args) }
