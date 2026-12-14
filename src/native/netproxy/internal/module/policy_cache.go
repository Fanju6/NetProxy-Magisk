package module

import (
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"os"
	"path/filepath"
	"time"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/paths"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/service"
	"github.com/sagernet/bbolt"
)

// 核心优先恢复缓存。配置替换失败时让缓存事务一并回滚，只移除目标组的冲突项。
func saveOfflinePolicy(root map[string]jsontext.Value, dir, group, member string, updated []byte) error {
	save := func() error {
		if updated == nil {
			return nil
		}
		return writeConfigAtomic(paths.SingBoxConfig(dir), updated, 0o600)
	}
	var experimental struct {
		Cache struct {
			Enabled bool   `json:"enabled"`
			Path    string `json:"path"`
			ID      string `json:"cache_id"`
		} `json:"cache_file"`
	}
	if raw := root["experimental"]; len(raw) != 0 {
		if err := json.Unmarshal(raw, &experimental); err != nil {
			return err
		}
	}
	cache := experimental.Cache
	if !cache.Enabled {
		return save()
	}
	if cache.Path == "" {
		cache.Path = "cache.db"
	}
	if !filepath.IsAbs(cache.Path) {
		cache.Path = filepath.Join(dir, cache.Path)
	}
	info, err := os.Stat(cache.Path)
	if os.IsNotExist(err) {
		return save()
	}
	if err != nil || !info.Mode().IsRegular() {
		return policySelectionError("cache_failed", "无法读取 sing-box 选择缓存，默认节点未修改")
	}
	db, err := bbolt.Open(cache.Path, 0o600, &bbolt.Options{
		Timeout: time.Second,
		OpenFile: func(name string, flag int, mode os.FileMode) (*os.File, error) {
			return os.OpenFile(name, flag&^os.O_CREATE, mode)
		},
	})
	if err != nil {
		return policySelectionError("cache_failed", "无法打开 sing-box 选择缓存，默认节点未修改")
	}
	defer db.Close()
	var saveErr error
	saved := false
	err = db.Update(func(tx *bbolt.Tx) error {
		const selection = "selected"
		bucket := tx.Bucket([]byte(selection))
		if cache.ID != "" {
			bucket = nil
			if namespace := tx.Bucket(append([]byte{0}, cache.ID...)); namespace != nil {
				bucket = namespace.Bucket([]byte(selection))
			}
		}
		if bucket != nil {
			key := []byte(group)
			if previous := bucket.Get(key); len(previous) > 0 && string(previous) != member {
				if err := bucket.Delete(key); err != nil {
					return err
				}
			}
		}
		saveErr = save()
		saved = saveErr == nil && updated != nil
		return saveErr
	})
	if saveErr != nil {
		return saveErr
	}
	if err != nil {
		if saved {
			return &service.Error{Code: "policy.cache_failed", Message: "默认节点已保存，但选择缓存未确认，请重新核对", Data: map[string]any{"persisted": true}}
		}
		return policySelectionError("cache_failed", "无法清除该策略组的旧选择，默认节点未修改")
	}
	return nil
}
