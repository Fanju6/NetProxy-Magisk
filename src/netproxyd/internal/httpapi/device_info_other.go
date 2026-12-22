//go:build !windows

package httpapi

import (
	"context"
	"net"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/worker"
)

func deviceNetwork(ctx context.Context) (string, []string) {
	active, _ := worker.ReadActiveNetworkInterface(ctx)
	if ctx.Err() != nil {
		return "", nil
	}
	interfaces, err := net.Interfaces()
	if err != nil {
		return "", nil
	}
	names := make([]string, 0, len(interfaces))
	for _, iface := range interfaces {
		names = append(names, iface.Name)
	}
	return selectDeviceIPv4(interfaces, active, (*net.Interface).Addrs), names
}
