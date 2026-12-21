package httpapi

import (
	"github.com/Fanju6/NetProxy-Magisk/src/netproxyd/internal/provider"
	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"
)

// 安装账户只读连接文件，不授予修改服务配置及程序文件的权限。
func publishConnection(path string, content []byte) error {
	key, err := registry.OpenKey(registry.LOCAL_MACHINE, `SOFTWARE\NetProxy`, registry.QUERY_VALUE)
	if err != nil {
		return err
	}
	defer key.Close()
	value, _, err := key.GetStringValue("ManagerSID")
	if err != nil {
		return err
	}
	sid, err := windows.StringToSid(value)
	if err != nil {
		return err
	}
	sd, err := windows.SecurityDescriptorFromString("D:P(A;;FA;;;SY)(A;;FA;;;BA)(A;;FR;;;" + sid.String() + ")")
	if err != nil {
		return err
	}
	dacl, _, err := sd.DACL()
	if err != nil {
		return err
	}
	if err := provider.WriteAtomic(path, content, 0600); err != nil {
		return err
	}
	return windows.SetNamedSecurityInfo(path, windows.SE_FILE_OBJECT, windows.DACL_SECURITY_INFORMATION|windows.PROTECTED_DACL_SECURITY_INFORMATION, nil, nil, dacl, nil)
}
