package configschema

import (
	json "encoding/json/v2"
	"errors"
	"fmt"
	"os"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/provider"
)

// CurrentVersion 是当前 NetProxy 自有配置格式版本。
const CurrentVersion = 1

type marker struct {
	Version int `json:"version"`
}

// Initialize 仅在全新数据目录中使用安装包的版本。已有配置不能靠补文件推断版本。
func Initialize(layout paths.Layout) error {
	if exists, err := CheckExisting(layout); exists || err != nil {
		return err
	}
	content, err := read(paths.New(layout.Defaults()).ConfigSchema())
	if err != nil {
		return err
	}
	return provider.WriteAtomic(layout.ConfigSchema(), content, 0o600)
}

// CheckExisting 允许桌面安装器在首次安装时选择保留，不提前创建用户文件。
func CheckExisting(layout paths.Layout) (bool, error) {
	for _, dir := range []string{layout.Config(), layout.Data()} {
		if _, err := os.Lstat(dir); err == nil {
			return true, Check(layout)
		} else if !errors.Is(err, os.ErrNotExist) {
			return false, err
		}
	}
	return false, nil
}

// Check 只读校验，供离线检查和安装提交前使用。
func Check(layout paths.Layout) error {
	_, err := read(layout.ConfigSchema())
	return err
}

func read(path string) ([]byte, error) {
	info, err := os.Lstat(path)
	if err != nil {
		return nil, fmt.Errorf("无法读取配置版本: %w", err)
	}
	if !info.Mode().IsRegular() {
		return nil, errors.New("配置 schema 标记必须是普通文件")
	}
	content, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	var value marker
	if err := json.Unmarshal(content, &value, json.RejectUnknownMembers(true)); err != nil || value.Version < 1 {
		return nil, errors.New("配置 schema 标记无效")
	}
	if value.Version != CurrentVersion {
		return nil, fmt.Errorf("配置 schema 不受支持（当前 %d，程序支持 %d）", value.Version, CurrentVersion)
	}
	return content, nil
}
