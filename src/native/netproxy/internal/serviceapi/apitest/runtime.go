// Package apitest 为宿主测试生成隔离的核心运行配置。
package apitest

import (
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/serviceapi"
)

func Runtime(t testing.TB, address string) *serviceapi.Runtime {
	t.Helper()
	host, port, err := net.SplitHostPort(strings.TrimPrefix(address, "http://"))
	if err != nil {
		t.Fatal(err)
	}
	path := filepath.Join(t.TempDir(), "config.json")
	data := fmt.Sprintf(`{"services":[{"type":"api","listen":%q,"listen_port":%s,"secret":"fixture"}]}`, host, port)
	if err := os.WriteFile(path, []byte(data), 0600); err != nil {
		t.Fatal(err)
	}
	return &serviceapi.Runtime{Config: path}
}
