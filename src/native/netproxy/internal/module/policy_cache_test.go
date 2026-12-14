package module

import (
	"os"
	"path/filepath"
	"testing"

	"github.com/sagernet/bbolt"
)

func TestOfflineSelectionWriteFailureKeepsPriorCache(t *testing.T) {
	dir := t.TempDir()
	root, err := configObject([]byte(`{"experimental":{"cache_file":{"enabled":true,"cache_id":"test"}}}`))
	if err != nil {
		t.Fatal(err)
	}
	path := filepath.Join(dir, "cache.db")
	open := func() *bbolt.DB {
		db, err := bbolt.Open(path, 0600, nil)
		if err != nil {
			t.Fatal(err)
		}
		return db
	}
	db := open()
	ns := []byte("\x00test")
	key := []byte("Main")
	err = db.Update(func(tx *bbolt.Tx) error {
		namespace, err := tx.CreateBucket(ns)
		if err != nil {
			return err
		}
		bucket, err := namespace.CreateBucket([]byte("selected"))
		if err != nil {
			return err
		}
		return bucket.Put(key, []byte("cached"))
	})
	if err != nil {
		t.Fatal(err)
	}
	if err := db.Close(); err != nil {
		t.Fatal(err)
	}
	// 目标是目录，临时文件可以写入，但原子替换必定失败。
	target := filepath.Join(dir, "config.json")
	if err := os.Mkdir(target, 0700); err != nil {
		t.Fatal(err)
	}
	if err := saveOfflinePolicy(root, dir, "Main", "next", []byte("{}")); err == nil {
		t.Fatal("预期替换失败")
	}
	db = open()
	defer db.Close()
	if err := db.View(func(tx *bbolt.Tx) error {
		got := tx.Bucket(ns).Bucket([]byte("selected")).Get(key)
		if string(got) != "cached" {
			t.Error("配置写入失败后旧选择丢失")
		}
		return nil
	}); err != nil {
		t.Fatal(err)
	}
}
