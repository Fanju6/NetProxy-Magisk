package httpapi

import (
	"context"
	"net/netip"

	"golang.org/x/sys/windows"
	"golang.zx2c4.com/wireguard/windows/tunnel/winipcfg"
)

func deviceNetwork(ctx context.Context) (string, []string) {
	adapters, err := winipcfg.GetAdaptersAddresses(windows.AF_INET, winipcfg.GAAFlagIncludeGateways)
	if err != nil || ctx.Err() != nil {
		return "", nil
	}
	var best lanIPv4
	for _, a := range adapters {
		if a.OperStatus != winipcfg.IfOperStatusUp {
			continue
		}
		for u := a.FirstUnicastAddress; u != nil; u = u.Next {
			ip, _ := netip.AddrFromSlice(u.Address.IP())
			best.considerAdapter(ip.Unmap(), len(a.PhysicalAddress()) > 0, a.FirstGatewayAddress != nil, a.Ipv4Metric)
		}
	}
	return best.address, nil
}

func (best *lanIPv4) considerAdapter(ip netip.Addr, hasMAC, gateway bool, metric uint32) {
	// Wintun 也可能有网关，但没有硬件地址。无网关的虚拟交换机只作离线回退。
	if hasMAC {
		best.consider(ip, gateway, metric)
	}
}
