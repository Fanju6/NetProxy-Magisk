package worker

import (
	"context"
	"slices"
	"unsafe"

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

// 只读系统保存的配置名称，不请求密钥、不扫描附近热点。
func SavedWiFiNetworks(ctx context.Context) ([]string, error) {
	handle, err := winwlanapi.OpenHandle()
	if err != nil {
		return nil, err
	}
	defer winwlanapi.CloseHandle(handle)
	interfaces, err := winwlanapi.EnumInterfaces(handle)
	if err != nil {
		return nil, err
	}
	type profileInfo struct {
		Name  [256]uint16
		Flags uint32
	}
	type profileList struct {
		Count, Index uint32
		Items        [1]profileInfo
	}
	wlan := windows.NewLazySystemDLL("wlanapi.dll")
	profiles := wlan.NewProc("WlanGetProfileList")
	free := wlan.NewProc("WlanFreeMemory")
	names := []string{}
	for _, iface := range interfaces {
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		var list *profileList
		code, _, _ := profiles.Call(uintptr(handle), uintptr(unsafe.Pointer(&iface.InterfaceGUID)), 0, uintptr(unsafe.Pointer(&list)))
		if code != 0 {
			return nil, windows.Errno(code)
		}
		for _, item := range unsafe.Slice(&list.Items[0], list.Count) {
			if name := windows.UTF16ToString(item.Name[:]); name != "" {
				names = append(names, name)
			}
		}
		free.Call(uintptr(unsafe.Pointer(list)))
	}
	slices.Sort(names)
	return slices.Compact(names), nil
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
