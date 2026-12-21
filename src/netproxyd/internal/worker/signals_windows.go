//go:build windows

package worker

import (
	"context"
	"errors"
	"os"
	"os/signal"
)

var localWake = make(chan struct{}, 1)

func wakeProcess(pid int) error {
	if !isWorkerProcessPID(pid) {
		return errors.New("Windows 仅支持唤醒当前宿主的 Worker")
	}
	select {
	case localWake <- struct{}{}:
	default:
	}
	return nil
}

func withSignals(ctx context.Context) (context.Context, <-chan struct{}, func()) {
	ctx, stop := signal.NotifyContext(ctx, os.Interrupt)
	return ctx, localWake, stop
}
