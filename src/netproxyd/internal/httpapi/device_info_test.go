package httpapi

import (
	"net"
	"testing"
)

func TestDeviceIPv4Selection(t *testing.T) {
	for _, tt := range []struct {
		name, active, want string
		flags              []net.Flags
		addrs              [][]string
	}{
		{"默认接口优先", "b", "10.0.0.2", []net.Flags{net.FlagUp, net.FlagUp}, [][]string{{"192.168.1.4/24"}, {"10.0.0.2/24"}}},
		{"默认接口使用非私网地址", "b", "20.0.0.42", []net.Flags{net.FlagUp, net.FlagUp}, [][]string{{"192.168.1.4/24"}, {"169.254.0.1/16", "20.0.0.42/24"}}},
		{"运营商共享地址", "a", "100.64.1.2", []net.Flags{net.FlagUp}, [][]string{{"100.64.1.2/30"}}},
		{"非默认接口不返回非私网地址", "", "", []net.Flags{net.FlagUp}, [][]string{{"203.0.113.4/24"}}},
		{"没有默认路由仍显示内网地址", "", "192.168.1.4", []net.Flags{net.FlagUp, net.FlagUp}, [][]string{{"169.254.0.1/16"}, {"192.168.1.4/24"}}},
		{"跳过回环与点对点隧道", "", "192.168.1.4", []net.Flags{net.FlagUp | net.FlagLoopback, net.FlagUp | net.FlagPointToPoint, net.FlagUp}, [][]string{{"127.0.0.1/8"}, {"172.19.0.1/30"}, {"192.168.1.4/24"}}},
		{"未找到可用 IPv4", "b", "", []net.Flags{0, net.FlagUp}, [][]string{{"10.0.0.2/24"}, {"0.0.0.0/32", "127.0.0.1/8", "224.0.0.1/32", "255.255.255.255/32", "fd00::1/64"}}},
	} {
		t.Run(tt.name, func(t *testing.T) {
			var interfaces []net.Interface
			for i, flags := range tt.flags {
				interfaces = append(interfaces, net.Interface{Index: i + 1, Name: string(rune('a' + i)), Flags: flags})
			}
			got := selectDeviceIPv4(interfaces, tt.active, func(iface *net.Interface) ([]net.Addr, error) {
				var addresses []net.Addr
				for _, cidr := range tt.addrs[iface.Index-1] {
					ip, network, err := net.ParseCIDR(cidr)
					if err != nil {
						t.Fatal(err)
					}
					network.IP = ip
					addresses = append(addresses, network)
				}
				return addresses, nil
			})
			if got != tt.want {
				t.Errorf("device IPv4 = %q; want %q", got, tt.want)
			}
		})
	}
}
