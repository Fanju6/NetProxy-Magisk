package httpapi

import (
	"context"
	"encoding/json/jsontext"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"time"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/androidplatform"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/contract"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/paths"
)

type platformQuerier interface {
	Query(context.Context, androidplatform.Request) (jsontext.Value, error)
}

var androidIconKey = regexp.MustCompile(`^[a-f0-9]{64}$`)

func (s *Server) registerAndroid() {
	s.route("GET /api/v1/android/apps", 45*time.Second, false, func(ctx context.Context, r *http.Request) (contract.Result, error) {
		query, err := resourceQuery(r, "smart")
		if err != nil {
			return contract.Result{}, err
		}
		if query.Has("smart") && query.Get("smart") != "true" && query.Get("smart") != "false" {
			return contract.Result{}, invalid("smart 必须为 true 或 false")
		}
		cache := paths.New(s.options.ModuleDir).AndroidIcons()
		if err := os.MkdirAll(cache, 0o700); err != nil {
			return contract.Result{}, err
		}
		data, err := s.queryApps(ctx, cache, query.Get("smart") == "true")
		return contract.Success("android.apps", "Android 应用", data), err
	})
	s.handle("GET /api/v1/android/icons/{key}", s.readAndroidIcon)
}

func (s *Server) readAndroidIcon(w http.ResponseWriter, r *http.Request) {
	key := r.PathValue("key")
	if _, queryErr := resourceQuery(r); queryErr != nil || !androidIconKey.MatchString(key) {
		s.fail(w, r.Context(), invalid("图标资源标识无效"))
		return
	}
	file, err := os.Open(filepath.Join(paths.New(s.options.ModuleDir).AndroidIcons(), key+".png"))
	if err != nil {
		if os.IsNotExist(err) {
			err = &contract.Error{Code: "android.icon.not_found", Message: "图标缓存不存在，请刷新应用清单", HTTPStatus: http.StatusNotFound}
		}
		s.fail(w, r.Context(), err)
		return
	}
	defer file.Close()
	info, err := file.Stat()
	if err != nil || !info.Mode().IsRegular() || info.Size() == 0 || info.Size() > 256<<10 {
		s.fail(w, r.Context(), invalid("图标缓存无效"))
		return
	}
	w.Header().Set("Content-Type", "image/png")
	w.Header().Set("Cache-Control", "private, max-age=604800, immutable")
	w.Header().Set("ETag", `"`+key+`"`)
	_ = http.NewResponseController(w).SetWriteDeadline(time.Now().Add(15 * time.Second))
	http.ServeContent(w, r, key+".png", info.ModTime(), file)
}

func (s *Server) queryApps(ctx context.Context, cache string, smart bool) (jsontext.Value, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	select {
	case s.appSlots <- struct{}{}:
		defer func() { <-s.appSlots }()
	case <-ctx.Done():
		return nil, ctx.Err()
	}
	return s.platform.Query(ctx, androidplatform.Request{Operation: "apps", IconCache: cache, Smart: smart})
}
