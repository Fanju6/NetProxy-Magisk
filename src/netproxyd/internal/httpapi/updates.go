package httpapi

import (
	"context"
	json "encoding/json/v2"
	"io"
	"net/http"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/contract"
)

// 只读所选通道的官方元数据，不转发管理请求的凭据，也不执行远端给出的下载链接。
func (s *Server) latestRelease(ctx context.Context, r *http.Request) (contract.Result, error) {
	query, err := resourceQuery(r, "channel")
	if err != nil {
		return contract.Result{}, err
	}
	path := "latest/download"
	if query.Has("channel") {
		switch query.Get("channel") {
		case "nightly":
			path = "download/nightly"
		case "stable":
		default:
			return contract.Result{}, invalid("channel 必须为 stable 或 nightly")
		}
	}
	unavailable := &contract.Error{Code: "update.unavailable", Message: "暂时无法获取更新信息"}
	ctx, cancel := context.WithTimeout(ctx, 12*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, "https://github.com/NetProxy-Project/NetProxy/releases/"+path+"/update.json", nil)
	if err != nil {
		return contract.Result{}, err
	}
	response, err := http.DefaultClient.Do(req)
	if err != nil {
		return contract.Result{}, unavailable
	}
	defer response.Body.Close()
	if response.StatusCode != http.StatusOK {
		return contract.Result{}, unavailable
	}
	var release struct {
		Version string `json:"version"`
		Build   int64  `json:"versionCode"`
	}
	body, err := io.ReadAll(io.LimitReader(response.Body, 16385))
	if err != nil || len(body) > 16384 || json.Unmarshal(body, &release) != nil || len(release.Version) == 0 || len(release.Version) > 64 || release.Build < 1 {
		return contract.Result{}, unavailable
	}
	return contract.Success("update.latest", "最新版本", map[string]any{"version": release.Version, "version_code": release.Build}), nil
}
