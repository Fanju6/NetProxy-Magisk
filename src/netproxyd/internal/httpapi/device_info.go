package httpapi

import (
	"context"
	"net"
	"net/http"
)

// 使用本次连接实际到达的设备地址，不信任转发请求头，也不从 TUN 地址推断。
func deviceIPv4(ctx context.Context) string {
	addr, _ := ctx.Value(http.LocalAddrContextKey).(*net.TCPAddr)
	if addr == nil {
		return ""
	}
	ip := addr.IP.To4()
	if ip == nil || !(ip.IsPrivate() || ip.IsLinkLocalUnicast()) {
		return ""
	}
	return ip.String()
}
