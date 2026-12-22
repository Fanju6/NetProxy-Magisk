//go:build windows

package main

import (
	"os"
	"path/filepath"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
	"golang.org/x/sys/windows"
)

func setInstallOwner(root string, target platform.OS) error {
	if target != platform.Windows {
		return nil
	}
	descriptor, err := windows.SecurityDescriptorFromString("O:SYD:P(A;OICI;FA;;;SY)(A;OICI;FA;;;BA)")
	if err != nil {
		return err
	}
	dacl, _, err := descriptor.DACL()
	if err != nil {
		return err
	}
	return filepath.Walk(root, func(path string, info os.FileInfo, walkErr error) error {
		if walkErr != nil {
			return walkErr
		}
		if info.Mode()&os.ModeSymlink != 0 {
			return os.ErrPermission
		}
		return windows.SetNamedSecurityInfo(path, windows.SE_FILE_OBJECT,
			windows.DACL_SECURITY_INFORMATION|windows.PROTECTED_DACL_SECURITY_INFORMATION,
			nil, nil, dacl, nil)
	})
}
