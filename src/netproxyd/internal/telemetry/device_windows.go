package telemetry

import (
	"context"
	"errors"
	"strconv"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"
)

func readDeviceID(ctx context.Context) (string, error) {
	if err := ctx.Err(); err != nil {
		return "", err
	}
	key, err := registry.OpenKey(registry.LOCAL_MACHINE, `SOFTWARE\Microsoft\Cryptography`, registry.QUERY_VALUE|registry.WOW64_64KEY)
	if err != nil {
		return "", errors.New("统计设备标识暂不可读取")
	}
	defer key.Close()
	guid, _, err := key.GetStringValue("MachineGuid")
	if err != nil {
		return "", errors.New("统计设备标识暂不可读取")
	}
	return desktopID("windows", guid)
}

func readCompatibility(ctx context.Context, c compatibility) compatibility {
	if ctx.Err() == nil && c.OSVersion == "" {
		v := windows.RtlGetVersion()
		c.OSBuild = v.BuildNumber
		c.OSVersion = strconv.Itoa(int(v.MajorVersion)) + "." + strconv.Itoa(int(v.MinorVersion))
	}
	return c
}
