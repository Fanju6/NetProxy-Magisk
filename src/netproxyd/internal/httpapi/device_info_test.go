package httpapi

import (
	"context"
	"net"
	"net/http"
	"testing"
)

func TestDeviceIPv4(t *testing.T) {
	for _, test := range []struct{ addr, want string }{
		{"192.168.50.1", "192.168.50.1"},
		{"10.9.0.2", "10.9.0.2"},
		{"169.254.1.50", "169.254.1.50"},
		{"127.0.0.1", ""},
		{"::1", ""},
		{"203.0.113.5", ""},
	} {
		ctx := context.WithValue(t.Context(), http.LocalAddrContextKey, &net.TCPAddr{IP: net.ParseIP(test.addr)})
		if got := deviceIPv4(ctx); got != test.want {
			t.Errorf("deviceIPv4(%s) = %q; want %q", test.addr, got, test.want)
		}
	}
}
