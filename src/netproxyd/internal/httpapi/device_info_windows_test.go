package httpapi

import (
	"net/netip"
	"testing"
)

func TestWindowsLANIPv4(t *testing.T) {
	var best lanIPv4
	for _, tt := range []struct {
		ip           string
		mac, gateway bool
		metric       uint32
		want         string
	}{
		{"172.19.0.1", false, true, 1, ""},
		{"203.0.113.10", true, false, 1, ""},
		{"169.254.0.1", true, false, 2, "169.254.0.1"},
		{"172.16.0.1", true, false, 5, "172.16.0.1"},
		{"192.168.1.2", true, true, 30, "192.168.1.2"},
		{"203.0.113.10", true, true, 25, "203.0.113.10"},
		{"10.0.0.2", true, true, 20, "10.0.0.2"},
		{"172.16.1.1", true, false, 5, "10.0.0.2"},
		{"172.19.0.1", false, true, 1, "10.0.0.2"},
	} {
		best.considerAdapter(netip.MustParseAddr(tt.ip), tt.mac, tt.gateway, tt.metric)
		if best.address != tt.want {
			t.Fatalf("after %s: got %v, want %q", tt.ip, best.address, tt.want)
		}
	}
}
