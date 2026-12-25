package httpapi

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/json/jsontext"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/androidplatform"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/contract"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
)

type platformQuerier interface {
	Query(context.Context, androidplatform.Request) (jsontext.Value, error)
}

type desktopApp struct {
	Identifier string `json:"identifier"`
	Label      string `json:"label"`
	IconKey    string `json:"icon_key"`
	iconPath   string
}

var appIconKey = regexp.MustCompile("^[a-f0-9]{64}$")

func (s *Server) registerApps() {
	s.route("GET /api/v1/apps", 45*time.Second, false, func(ctx context.Context, r *http.Request) (contract.Result, error) {
		query, err := resourceQuery(r, "smart")
		if err != nil {
			return contract.Result{}, err
		}
		if query.Has("smart") && query.Get("smart") != "true" && query.Get("smart") != "false" {
			return contract.Result{}, invalid("smart 必须为 true 或 false")
		}
		smart := query.Get("smart") == "true"
		if smart && s.options.Platform != platform.Android {
			return contract.Result{}, invalid("智能选择仅适用于 Android")
		}
		data, err := s.queryApps(ctx, smart)
		return contract.Success("apps.list", "应用清单", data), err
	})
	s.handle("GET /api/v1/apps/icons/{key}", s.readAppIcon)
}

// 客户端只持有版本化键，不接受来自请求的本地路径。
func iconKey(path string) string {
	if path == "" {
		return ""
	}
	info, err := os.Stat(path)
	if err != nil || !info.Mode().IsRegular() || info.Size() == 0 {
		return ""
	}
	return fmt.Sprintf("%x", sha256.Sum256([]byte(fmt.Sprintf("%s:%d:%d", path, info.Size(), info.ModTime().UnixNano()))))
}

func (s *Server) desktopListing(ctx context.Context) (any, error) {
	apps, err := s.processes(ctx)
	if err != nil {
		return nil, err
	}
	icons := make(map[string]string)
	for i := range apps {
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		app := &apps[i]
		if app.Label == "" {
			app.Label = app.Identifier
		}
		app.IconKey = iconKey(app.iconPath)
		if app.IconKey != "" {
			icons[app.IconKey] = app.iconPath
		}
	}
	slices.SortFunc(apps, func(a, b desktopApp) int { return strings.Compare(a.Identifier, b.Identifier) })
	s.iconPaths.Store(&icons)
	// 桌面按进程名匹配，不伪造 Android 用户 ID。
	return map[string]any{"users": []map[string]any{{"apps": apps}}}, nil
}

func (s *Server) readAppIcon(w http.ResponseWriter, r *http.Request) {
	key := r.PathValue("key")
	if _, queryErr := resourceQuery(r); queryErr != nil || !appIconKey.MatchString(key) {
		s.fail(w, r.Context(), invalid("图标资源标识无效"))
		return
	}
	var image io.ReadSeeker
	if s.options.Platform == platform.Android {
		file, err := os.Open(filepath.Join(paths.New(s.options.Home).AndroidIcons(), key+".png"))
		if err != nil && !os.IsNotExist(err) {
			s.fail(w, r.Context(), err)
			return
		}
		if err == nil {
			defer file.Close()
			info, err := file.Stat()
			if err != nil || !info.Mode().IsRegular() || info.Size() == 0 || info.Size() > 256<<10 {
				s.fail(w, r.Context(), invalid("图标缓存无效"))
				return
			}
			image = file
		}
	} else if paths := s.iconPaths.Load(); paths != nil {
		if path, ok := (*paths)[key]; ok && iconKey(path) == key {
			select {
			case s.expensive <- struct{}{}:
				data := desktopIcon(r.Context(), path)
				<-s.expensive
				if len(data) > 0 && len(data) <= 256<<10 {
					image = bytes.NewReader(data)
				}
			case <-r.Context().Done():
				return
			}
		}
	}
	if image == nil {
		s.fail(w, r.Context(), &contract.Error{Code: "app.icon.not_found", Message: "图标不可用，请刷新应用清单", HTTPStatus: http.StatusNotFound})
		return
	}
	w.Header().Set("Content-Type", "image/png")
	w.Header().Set("Cache-Control", "private, max-age=604800, immutable")
	w.Header().Set("ETag", `"`+key+`"`)
	_ = http.NewResponseController(w).SetWriteDeadline(time.Now().Add(15 * time.Second))
	http.ServeContent(w, r, key+".png", time.Time{}, image)
}

func (s *Server) queryApps(ctx context.Context, smart bool) (any, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	select {
	case s.appSlots <- struct{}{}:
		defer func() { <-s.appSlots }()
	case <-ctx.Done():
		return nil, ctx.Err()
	}
	if s.options.Platform.Desktop() {
		return s.desktopListing(ctx)
	}
	cache := paths.New(s.options.Home).AndroidIcons()
	if err := os.MkdirAll(cache, 0o700); err != nil {
		return nil, err
	}
	return s.platform.Query(ctx, androidplatform.Request{Operation: "apps", IconCache: cache, Smart: smart})
}
