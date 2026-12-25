package worker

import (
	"context"

	"github.com/sagernet/sing/common/winwlanapi"
	"golang.org/x/sys/windows"
	"golang.zx2c4.com/wireguard/windows/tunnel/winipcfg"
)

// ReadNetworkState 只读取默认物理出口，不把已关联但未使用的无线网卡当作当前网络。
func ReadNetworkState(ctx context.Context) (NetworkState, error) {
	adapters, err := winipcfg.GetAdaptersAddresses(windows.AF_INET, winipcfg.GAAFlagIncludeGateways)
	if err != nil {
		return NetworkState{}, err
	}
	var active *winipcfg.IPAdapterAddresses
	for _, a := range adapters {
		if a.OperStatus != winipcfg.IfOperStatusUp || a.FirstGatewayAddress == nil || len(a.PhysicalAddress()) == 0 {
			continue
		}
		if active == nil || a.Ipv4Metric < active.Ipv4Metric {
			active = a
		}
	}
	if active == nil {
		return NetworkState{}, networkUnavailable("没有可用的物理出口")
	}
	state := NetworkState{NetworkType: "not_wifi", ActiveInterface: active.AdapterName()}
	if active.IfType != winipcfg.IfTypeIEEE80211 {
		return state, ctx.Err()
	}
	guid, err := active.LUID.GUID()
	if err != nil {
		return NetworkState{}, err
	}
	handle, err := winwlanapi.OpenHandle()
	if err != nil {
		return NetworkState{}, networkUnavailable("无线网络服务不可用: %v", err)
	}
	defer winwlanapi.CloseHandle(handle)
	attrs, err := winwlanapi.QueryCurrentConnection(handle, guid)
	if err != nil {
		return NetworkState{}, networkUnavailable("无法读取当前 Wi-Fi，请检查位置权限: %v", err)
	}
	ssid := attrs.AssociationAttributes.SSID
	if ssid.Length == 0 || ssid.Length > winwlanapi.Dot11SSIDMaxLength {
		return NetworkState{}, networkUnavailable("Wi-Fi 名称尚不可读")
	}
	state.NetworkType, state.SSID = "wifi", string(ssid.SSID[:ssid.Length])
	return state, ctx.Err()
}

func defaultNetworkEventSource(ctx context.Context, notify func()) error {
	registration, err := winipcfg.RegisterRouteChangeCallback(func(_ winipcfg.MibNotificationType, route *winipcfg.MibIPforwardRow2) {
		if route == nil || route.DestinationPrefix.PrefixLength == 0 {
			notify()
		}
	})
	if err != nil {
		return err
	}
	defer registration.Unregister()
	<-ctx.Done()
	return nil
}
