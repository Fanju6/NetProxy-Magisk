package host

import (
	"bytes"
	"context"
	"encoding/json/jsontext"
	"fmt"
	"os"
	"path/filepath"
	"strings"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

// 安装预检只转换隔离副本；新版宿主恢复事务后才原子更新持久配置。
func upgradeCoreConfig(ctx context.Context, options *Options, preview string) error {
	files := []string{paths.SingBoxConfig(options.SingBoxDir)}
	if options.Platform == platform.Android {
		files = append(files, options.InboundConfig)
	}
	_, release, err := lockConfigFiles(ctx, *options, files...)
	if err != nil {
		return err
	}
	defer release()
	// 两份配置都通过迁移检查后再写入，避免某个字段冲突时只更新了一份。
	changes := make(map[string][]byte)
	for _, path := range files {
		content, err := os.ReadFile(path)
		if os.IsNotExist(err) {
			continue
		}
		if err != nil {
			return err
		}
		inbound := path == options.InboundConfig
		next, err := renameCoreFields(content, inbound)
		if err != nil {
			return fmt.Errorf("升级 %s 失败: %w", filepath.Base(path), err)
		}
		if next == nil {
			continue
		}
		if preview != "" {
			if inbound {
				options.InboundConfig = filepath.Join(preview, "inbound.json")
				path = options.InboundConfig
			} else {
				options.SingBoxDir = filepath.Join(preview, "singbox")
				path = paths.SingBoxConfig(options.SingBoxDir)
			}
		}
		changes[path] = next
	}
	for path, next := range changes {
		if err := writeConfigAtomic(path, next, 0600); err != nil {
			return err
		}
	}
	return nil
}

// 只替换指定 JSON 路径的键，保留用户的规则顺序、排版和同名字符串值。
func renameCoreFields(content []byte, inbound bool) ([]byte, error) {
	old, replacement := "match_only", `"route_only"`
	if inbound {
		old, replacement = "default_interface", `"allow_default_upstream_interface"`
	}
	if !bytes.Contains(content, []byte(old)) && !bytes.Contains(content, []byte(`\u`)) {
		return nil, nil
	}
	var out []byte
	start := 0
	dec := jsontext.NewDecoder(bytes.NewReader(content))
	for dec.PeekKind() != 0 {
		token, err := dec.ReadToken()
		if err != nil {
			return nil, err
		}
		if token.Kind() != '"' || token.String() != old {
			continue
		}
		path := string(dec.StackPointer())
		if inbound {
			if path != "/ebpf/shared/default_interface" {
				continue
			}
		} else if !strings.HasPrefix(path, "/route/rules/") || !strings.HasSuffix(path, "/match_only") || strings.Count(path, "/") != 4 {
			continue
		}
		if kind := dec.PeekKind(); kind != 't' && kind != 'f' {
			return nil, fmt.Errorf("%s 必须是布尔值", path)
		}
		end := int(dec.InputOffset())
		begin := bytes.LastIndexByte(content[:end-1], '"')
		out = append(out, content[start:begin]...)
		out = append(out, replacement...)
		start = end
	}
	if out == nil {
		return nil, nil
	}
	out = append(out, content[start:]...)
	if !jsontext.Value(out).IsValid() {
		return nil, fmt.Errorf("新旧字段冲突，请检查 %s", old)
	}
	return out, nil
}
