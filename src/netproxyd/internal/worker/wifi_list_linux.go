//go:build !android

package worker

import (
	"context"
	"slices"

	"github.com/godbus/dbus/v5"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
)

// NetworkManager 是可选的。只查询可见配置的公开设置，不唤起服务或请求密钥。
func SavedWiFiNetworks(ctx context.Context) ([]string, error) {
	const nm = "org.freedesktop.NetworkManager"
	ctx, cancel := context.WithTimeout(ctx, networkCommandTimeout)
	defer cancel()
	names := []string{}
	bus, err := dbus.ConnectSystemBus(dbus.WithContext(ctx))
	if err != nil {
		return names, ctx.Err()
	}
	defer bus.Close()
	var paths []dbus.ObjectPath
	settings := bus.Object(nm, "/org/freedesktop/NetworkManager/Settings")
	if err := settings.CallWithContext(ctx, nm+".Settings.ListConnections", dbus.FlagNoAutoStart).Store(&paths); err != nil {
		return names, ctx.Err()
	}
	for _, path := range paths {
		if ctx.Err() != nil {
			return nil, ctx.Err()
		}
		var profile map[string]map[string]dbus.Variant
		call := bus.Object(nm, path).CallWithContext(ctx, nm+".Settings.Connection.GetSettings", dbus.FlagNoAutoStart)
		if call.Store(&profile) == nil {
			if name := profileSSID(profile); name != "" {
				names = append(names, name)
			}
		}
	}
	slices.Sort(names)
	return slices.Compact(names), ctx.Err()
}

func profileSSID(profile map[string]map[string]dbus.Variant) string {
	ssid, _ := profile["802-11-wireless"]["ssid"].Value().([]byte)
	if name := string(ssid); config.ValidateSSID(name) == nil {
		return name
	}
	return ""
}
