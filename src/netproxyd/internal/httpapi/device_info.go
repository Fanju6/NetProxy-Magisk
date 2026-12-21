package httpapi

import (
	"context"
	"net"
	"net/netip"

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

func selectDeviceIPv4(interfaces []net.Interface, active string, addrs func(*net.Interface) ([]net.Addr, error)) string {
	var best string
	var bestPriority int
	for _, iface := range interfaces {
		if iface.Flags&net.FlagUp == 0 || iface.Flags&net.FlagLoopback != 0 {
			continue
		}
		// 没有默认路由时也能显示本地网络地址，避免选中 TUN 一类点对点接口。
		priority := 0
		if iface.Name == active {
			priority = 2
		} else if iface.Flags&net.FlagPointToPoint != 0 {
			continue
		}
		addresses, err := addrs(&iface)
		if err != nil {
			continue
		}
		for _, addr := range addresses {
			prefix, err := netip.ParsePrefix(addr.String())
			if err != nil || !prefix.Addr().Is4() {
				continue
			}
			ip := prefix.Addr()
			if !ip.IsPrivate() && !ip.IsLinkLocalUnicast() {
				continue
			}
			score := priority + 1
			if ip.IsPrivate() {
				score++
			}
			if score > bestPriority {
				best, bestPriority = ip.String(), score
			}
		}
	}
	return best
}
