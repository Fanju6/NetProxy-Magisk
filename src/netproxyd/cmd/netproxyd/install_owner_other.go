//go:build !windows

package main

import (
	"fmt"
	"os"
	"os/user"
	"path/filepath"
	"strconv"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

func setInstallOwner(root string, target platform.OS) error {
	if target != platform.Linux {
		return nil
	}
	account, err := user.Lookup("netproxy")
	if err != nil {
		return fmt.Errorf("无法找到后台账户 netproxy: %w", err)
	}
	uid, err := strconv.Atoi(account.Uid)
	if err != nil {
		return err
	}
	gid, err := strconv.Atoi(account.Gid)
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
		if err := os.Chown(path, uid, gid); err != nil {
			return err
		}
		if info.IsDir() {
			return os.Chmod(path, 0700)
		}
		return os.Chmod(path, 0600)
	})
}
