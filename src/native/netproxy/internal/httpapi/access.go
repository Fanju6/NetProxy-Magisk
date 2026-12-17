package httpapi

import (
	"context"
	json "encoding/json/v2"
	"errors"
	"io"
	"net/http"
	"os"
	"regexp"
	"time"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/apiconfig"
	moduleapp "github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/module"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/paths"
)

func Probe(ctx context.Context, config apiconfig.Config) (map[string]any, error) {
	ctx, cancel := context.WithTimeout(ctx, time.Second)
	defer cancel()
	data, err := LocalRequest(ctx, config, http.MethodGet, "/api/v1/info", "api.info")
	if err != nil {
		return nil, err
	}
	if data["instance_id"] == nil || data["pid"] == nil {
		return nil, errors.New("管理接口没有返回有效的就绪身份")
	}
	return data, nil
}

// LocalRequest 从回环地址调用本机管理接口，不使用环境代理或跟随重定向。
func LocalRequest(ctx context.Context, config apiconfig.Config, method, path, code string) (map[string]any, error) {
	if err := config.Validate(); err != nil {
		return nil, err
	}
	request, err := http.NewRequestWithContext(ctx, method, config.Connection().Address+path, nil)
	if err != nil {
		return nil, err
	}
	if config.Secret != "" {
		request.Header.Set("Authorization", "Bearer "+config.Secret)
	}
	client := &http.Client{Transport: &http.Transport{DisableKeepAlives: true}, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	defer client.CloseIdleConnections()
	response, err := client.Do(request)
	if err != nil {
		return nil, err
	}
	defer response.Body.Close()
	content, err := io.ReadAll(io.LimitReader(response.Body, 64<<10))
	if err != nil {
		return nil, err
	}
	var result struct {
		Schema  int            `json:"schema"`
		OK      bool           `json:"ok"`
		Code    string         `json:"code"`
		Message string         `json:"message"`
		Data    map[string]any `json:"data"`
	}
	if err := json.Unmarshal(content, &result); err != nil || result.Schema != 1 {
		return nil, errors.New("管理接口未返回有效响应")
	}
	if response.StatusCode != http.StatusOK || !result.OK {
		if result.Message != "" {
			return nil, errors.New(result.Message)
		}
		return nil, errors.New("管理接口请求失败")
	}
	if result.Code != code {
		return nil, errors.New("管理接口响应与请求不匹配")
	}
	return result.Data, nil
}

func (s *Server) exportDiagnostics(w http.ResponseWriter, r *http.Request) {
	query, err := resourceQuery(r, "manager_version", "manager_version_code")
	if err != nil {
		s.fail(w, r.Context(), err)
		return
	}
	options := s.options
	if value := query.Get("manager_version"); value != "" {
		if len(value) > 64 || !diagnosticVersion.MatchString(value) {
			s.fail(w, r.Context(), invalid("管理器版本无效"))
			return
		}
		options.ManagerVersion = value
	}
	if value := query.Get("manager_version_code"); value != "" {
		if len(value) > 20 || !diagnosticBuild.MatchString(value) {
			s.fail(w, r.Context(), invalid("管理器版本号无效"))
			return
		}
		options.ManagerVersionCode = value
	}
	ctx, cancel := context.WithTimeout(r.Context(), 2*time.Minute)
	defer cancel()
	select {
	case s.expensive <- struct{}{}:
		defer func() { <-s.expensive }()
	default:
		s.fail(w, r.Context(), busy())
		return
	}
	directory, err := paths.New(s.options.ModuleDir).EnsureTemp()
	if err != nil {
		s.fail(w, r.Context(), err)
		return
	}
	file, err := os.CreateTemp(directory, "diagnostics-")
	if err != nil {
		s.fail(w, r.Context(), err)
		return
	}
	defer os.Remove(file.Name())
	err = moduleapp.ExportDiagnostics(options, contextWriter{ctx: ctx, Writer: file})
	err = errors.Join(err, file.Sync(), file.Close())
	if err != nil {
		s.fail(w, r.Context(), err)
		return
	}
	if err := r.Context().Err(); err != nil {
		return
	}
	w.Header().Set("Content-Disposition", `attachment; filename="NetProxy_Diagnostics.tar.gz"`)
	w.Header().Set("Content-Type", "application/gzip")
	_ = http.NewResponseController(w).SetWriteDeadline(time.Now().Add(time.Minute))
	http.ServeFile(w, r, file.Name())
}

var diagnosticVersion = regexp.MustCompile(`^[A-Za-z0-9.+_-]+$`)
var diagnosticBuild = regexp.MustCompile(`^[0-9]+$`)

type contextWriter struct {
	ctx context.Context
	io.Writer
}

func (writer contextWriter) Write(content []byte) (int, error) {
	if err := writer.ctx.Err(); err != nil {
		return 0, err
	}
	return writer.Writer.Write(content)
}
