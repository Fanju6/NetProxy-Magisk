package httpapi

import (
	"context"
	"net/http"
	"regexp"
	"strconv"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/activity"
	moduleconfig "github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/contract"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/host"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/service"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
)

func (s *Server) registerActivity() {
	config, err := moduleconfig.LoadModule(s.options.HostConfig)
	s.activity = activity.New(paths.New(s.options.Home).UsageDB(), err == nil && config.TrafficStatistics, s.activityClient)
	s.options.SetTrafficStatistics = s.activity.SetEnabled
	s.route("DELETE /api/v1/connections/{id}", 5*time.Second, false, s.closeConnections)
	s.route("DELETE /api/v1/connections", 5*time.Second, false, s.closeConnections)
	s.route("GET /api/v1/traffic/usage", 15*time.Second, true, s.readUsage)
	s.route("DELETE /api/v1/traffic/usage", 10*time.Second, false, s.clearUsage)
}

var connectionID = regexp.MustCompile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
var errConnections = &contract.Error{Code: "connections.unavailable", Message: "无法访问当前核心的连接，请确认服务已运行"}

func (s *Server) activityClient(ctx context.Context) (*serviceapi.Client, error) {
	state, err := host.ReadServiceState(s.options.StateFile)
	if err != nil || state.State != "ready" || state.CoreStartedAtMillis <= 0 || !service.MatchesProcess(s.options.SingBoxPath, int(state.PID)) {
		return nil, errConnections
	}
	client, err := s.options.ServiceAPI.Client()
	if err != nil {
		return nil, errConnections
	}
	ctx, cancel := context.WithTimeout(ctx, 2*time.Second)
	defer cancel()
	started, err := client.Ready(ctx)
	current, readErr := host.ReadServiceState(s.options.StateFile)
	if err != nil || started.UnixMilli != state.CoreStartedAtMillis || readErr != nil || current != state {
		client.Close()
		return nil, errConnections
	}
	return client, nil
}

func (s *Server) closeConnections(ctx context.Context, r *http.Request) (contract.Result, error) {
	if err := resourceEmptyRequest(r); err != nil {
		return contract.Result{}, err
	}
	id := r.PathValue("id")
	if id != "" && !connectionID.MatchString(id) {
		return contract.Result{}, invalid("连接标识无效")
	}
	client, err := s.activity.Connect(ctx)
	if err != nil {
		return contract.Result{}, err
	}
	defer client.Close()
	if id != "" {
		err = client.CloseConnection(ctx, id)
	} else {
		err = client.CloseAllConnections(ctx)
	}
	if err != nil {
		return contract.Result{}, &contract.Error{Code: "connections.unavailable", Message: "无法断开连接，请刷新后重试"}
	}
	return contract.Success("connections.closed", "已断开连接", map[string]bool{"closed": true}), nil
}

func (s *Server) readUsage(_ context.Context, r *http.Request) (contract.Result, error) {
	q, err := resourceQuery(r, "period", "offset", "dimension", "value")
	if err != nil {
		return contract.Result{}, err
	}
	period, dimension := q.Get("period"), q.Get("dimension")
	if !q.Has("period") {
		period = "day"
	}
	if period != "day" && period != "week" && period != "month" {
		return contract.Result{}, invalid("统计周期无效")
	}
	offset := 0
	if q.Has("offset") {
		offset, err = strconv.Atoi(q.Get("offset"))
		if err != nil || offset < 0 || offset > 92 {
			return contract.Result{}, invalid("统计偏移量无效")
		}
	}
	if q.Has("dimension") != q.Has("value") || q.Has("dimension") && dimension != "app" && dimension != "domain" && dimension != "node" {
		return contract.Result{}, invalid("统计筛选条件无效")
	}
	report, err := s.activity.Report(period, offset, dimension, q.Get("value"))
	return contract.Success("traffic.usage", "流量统计", report), err
}

func (s *Server) clearUsage(_ context.Context, r *http.Request) (contract.Result, error) {
	if err := resourceEmptyRequest(r); err != nil {
		return contract.Result{}, err
	}
	enabled, err := s.activity.Clear()
	return contract.Success("traffic.cleared", "已清空统计", map[string]bool{"enabled": enabled}), err
}
