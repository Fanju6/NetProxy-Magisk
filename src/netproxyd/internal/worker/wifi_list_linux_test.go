//go:build !android

package worker

import (
	"testing"

	"github.com/godbus/dbus/v5"
)

func TestNetworkManagerSSID(t *testing.T) {
	for _, tc := range []struct {
		ssid any
		want string
	}{
		{[]byte(" 访客:Wi-Fi "), " 访客:Wi-Fi "},
		{[]byte{0xff}, ""},
		{[]byte("a\nb"), ""},
		{"not a byte array", ""},
	} {
		profile := map[string]map[string]dbus.Variant{
			"connection":      {"id": dbus.MakeVariant("alias")},
			"802-11-wireless": {"ssid": dbus.MakeVariant(tc.ssid)},
		}
		if name := profileSSID(profile); name != tc.want {
			t.Fatalf("got %q want %q", name, tc.want)
		}
		delete(profile, "802-11-wireless")
		if profileSSID(profile) != "" {
			t.Fatal("连接别名不能作为 SSID")
		}
	}
}

func TestSavedWiFiWithoutSystemBus(t *testing.T) {
	t.Setenv("DBUS_SYSTEM_BUS_ADDRESS", "unix:path="+t.TempDir()+"/missing")
	got, err := SavedWiFiNetworks(t.Context())
	if err != nil || got == nil || len(got) != 0 {
		t.Fatalf("没有系统总线时仍应支持手动输入: %v %v", got, err)
	}
}
