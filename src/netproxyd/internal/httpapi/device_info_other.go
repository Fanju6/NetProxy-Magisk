//go:build !windows

package httpapi

import (
	"context"
	"net"

	"github.com/Fanju6/NetProxy-Magisk/src/netproxyd/internal/worker"
)

func deviceIPv4(ctx context.Context) string {
	active, _ := worker.ReadActiveNetworkInterface(ctx)
	if ctx.Err() != nil {
		return ""
	}
	interfaces, err := net.Interfaces()
	if err != nil {
		return ""
	}
	return selectDeviceIPv4(interfaces, active, (*net.Interface).Addrs)
}
