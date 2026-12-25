package httpapi

import (
	"net"
	"net/netip"
)

type lanIPv4 struct {
	address  string
	priority int
	metric   uint32
}

func (best *lanIPv4) consider(ip netip.Addr, active bool, metric uint32) {
	if !ip.Is4() {
		return
	}
	// 默认网络也可能分配非私网地址，其他网卡只回退到私网或链路本地地址。
	priority := 1
	if ip.IsPrivate() || (active && ip.IsGlobalUnicast()) {
		priority++
	} else if !ip.IsLinkLocalUnicast() {
		return
	}
	if active {
		priority += 2
	}
	if priority > best.priority || (priority == best.priority && metric < best.metric) {
		*best = lanIPv4{ip.String(), priority, metric}
	}
}

func selectDeviceIPv4(interfaces []net.Interface, active string, addrs func(*net.Interface) ([]net.Addr, error)) string {
	var best lanIPv4
	for _, iface := range interfaces {
		if iface.Flags&net.FlagUp == 0 || iface.Flags&net.FlagLoopback != 0 {
			continue
		}
		// 没有默认路由时也能显示本地网络地址，避免选中 TUN 一类点对点接口。
		if iface.Name != active && iface.Flags&net.FlagPointToPoint != 0 {
			continue
		}
		addresses, err := addrs(&iface)
		if err != nil {
			continue
		}
		for _, addr := range addresses {
			prefix, err := netip.ParsePrefix(addr.String())
			if err == nil {
				best.consider(prefix.Addr(), iface.Name == active, 0)
			}
		}
	}
	return best.address
}
