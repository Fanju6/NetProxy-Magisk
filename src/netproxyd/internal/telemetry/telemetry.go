// Package telemetry 记录活跃设备与受管核心的运行结果，不接收配置或节点数据。
package telemetry

import (
	"bytes"
	"cmp"
	"context"
	"crypto/rand"
	"encoding/json/v2"
	"errors"
	"fmt"
	"hash/fnv"
	"io"
	"net/http"
	"os"
	"runtime"
	"slices"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/config"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/fetch"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/inbound"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/processlock"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/provider"
)

// ProjectToken 与 IngestionHost 由正式构建注入；Host 测试不连接真实项目。
var ProjectToken, IngestionHost, Channel, CoreVersion string

const (
	maxEvents = 64
	maxBytes  = 64 << 10
	retention = 7 * 24 * time.Hour
)

var beijing = time.FixedZone("Asia/Shanghai", 8*60*60)

type properties struct {
	compatibility
	DistinctID     string `json:"distinct_id,omitzero"`
	Platform       string `json:"platform"`
	Arch           string `json:"arch"`
	Version        string `json:"version"`
	VersionCode    string `json:"build"`
	Channel        string `json:"channel"`
	CoreVersion    string `json:"core_version"`
	Backend        string `json:"backend,omitzero"`
	PersonProfile  bool   `json:"$process_person_profile"`
	DisableGeoIP   bool   `json:"$geoip_disable"`
	AutoStart      *bool  `json:"auto_start,omitzero"`
	AppProxy       *bool  `json:"app_proxy,omitzero"`
	SharedNetwork  *bool  `json:"shared_network,omitzero"`
	Trigger        string `json:"trigger,omitzero"`
	Result         string `json:"result,omitzero"`
	FailureStage   string `json:"failure_stage,omitzero"`
	FailureReason  string `json:"failure_reason,omitzero"`
	DurationMillis *int64 `json:"duration_ms,omitzero"`
	UptimeSeconds  *int64 `json:"uptime_seconds,omitzero"`
	ExitKind       string `json:"exit_kind,omitzero"`
}

type event struct {
	UUID       string     `json:"uuid"`
	Name       string     `json:"event"`
	Timestamp  time.Time  `json:"timestamp"`
	Properties properties `json:"properties"`
}

type state struct {
	ActiveDay   string    `json:"active_day"`
	Version     string    `json:"version"`
	VersionCode string    `json:"version_code"`
	Pending     []event   `json:"pending"`
	RetryCount  int       `json:"retry_count"`
	NextAttempt time.Time `json:"next_attempt"`
}

type activityKey struct {
	day            int
	version, build string
}

// Reporter 只在 Worker 上传时查询设备身份并发起网络请求。
type Reporter struct {
	layout                               paths.Layout
	platform                             string
	active                               atomic.Pointer[activityKey]
	stopped                              atomic.Bool
	mu                                   sync.Mutex
	statePath, lockPath, token, endpoint string
	version, versionCode                 string
	client                               *http.Client
	wake                                 chan struct{}
	deviceID                             string
	identify                             func(context.Context) (string, error)
	inspect                              func(context.Context, compatibility) compatibility
	compatibility                        compatibility
}

// New 排除安装暂存、隔离测试和未注入统计参数的构建。
func New(layout paths.Layout, version, code string) *Reporter {
	if !ValidCredentials(ProjectToken, IngestionHost) || !validVersion(CoreVersion) || (Channel != "nightly" && Channel != "release") ||
		layout != paths.Default() || (runtime.GOOS == "android" && !layout.IsLive()) || os.Getenv("NETPROXY_HOME") != "" || os.Getenv("NETPROXY_STATE_DIR") != "" {
		return nil
	}
	if !validVersion(version) {
		version = "unknown"
	}
	if _, err := strconv.ParseUint(code, 10, 64); err != nil {
		code = "unknown"
	}
	return &Reporter{
		layout: layout, platform: runtime.GOOS,
		statePath: layout.TelemetryState(), lockPath: layout.TelemetryLock(),
		token: ProjectToken, endpoint: IngestionHost + "/batch/",
		version: version, versionCode: code, wake: make(chan struct{}, 1),
		identify: readDeviceID,
		inspect:  readCompatibility,
		client:   newUploadClient(),
	}
}

func newUploadClient() *http.Client {
	transport := http.DefaultTransport.(*http.Transport).Clone()
	transport.DialContext = fetch.DialContext
	return &http.Client{Timeout: 5 * time.Second, Transport: transport, CheckRedirect: func(_ *http.Request, _ []*http.Request) error {
		return http.ErrUseLastResponse
	}}
}

// ValidCredentials 验证构建接入参数，不允许 Personal API Key 或非 HTTPS 地址。
func ValidCredentials(token, host string) bool {
	return (host == "https://us.i.posthog.com" || host == "https://eu.i.posthog.com") &&
		strings.HasPrefix(token, "phc_") && len(token) > 4 && len(token) <= 256 && strings.IndexFunc(token, func(c rune) bool {
		return !strings.ContainsRune("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_", c)
	}) == -1
}

func validVersion(value string) bool {
	return value != "" && len(value) <= 64 && strings.IndexFunc(value, func(c rune) bool {
		return !strings.ContainsRune("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.-+_", c)
	}) == -1
}

// RecordActive 按北京时间日期和构建去重，只写本地文件，不发起网络请求。
func (r *Reporter) RecordActive(now time.Time) (bool, error) {
	if r == nil {
		return false, nil
	}
	local := now.In(beijing)
	key := activityKey{local.Year()*1000 + local.YearDay(), r.version, r.versionCode}
	if last := r.active.Load(); last != nil && *last == key {
		return false, nil
	}
	added := false
	err := r.modify(func(s *state) (bool, error) {
		day := local.Format(time.DateOnly)
		if s.ActiveDay == day && s.Version == r.version && s.VersionCode == r.versionCode {
			return false, nil
		}
		r.append(s, "device_active", now, r.features())
		s.ActiveDay, s.Version, s.VersionCode = day, r.version, r.versionCode
		added = true
		return true, nil
	})
	if err == nil {
		r.active.Store(new(key))
	}
	return added && err == nil, err
}

// 仅在新增日活时读取一次配置，未成功读取的字段不计入分母。
func (r *Reporter) features() (p properties) {
	if r.layout.Home == "" {
		return
	}
	if c, err := config.LoadModule(r.layout.HostConfig()); err == nil {
		p.AutoStart = &c.AutoStart
	}
	if c, err := inbound.LoadFor(r.layout.InboundConfig(), platform.OS(r.platform)); err == nil {
		p.Backend = c.Backend
		p.AppProxy = &c.App.Enabled
		if r.platform == "android" && c.Backend == "ebpf" {
			if native, err := c.EBPFOptions(); err == nil {
				_, shared := native.EffectiveEnablement()
				p.SharedNetwork = &shared
			}
		}
	}
	return
}

// RecordStart 的空原因表示启动成功；未知错误码只计入其他失败。
func (r *Reporter) RecordStart(now time.Time, duration time.Duration, trigger, backend, stage, reason string) error {
	if r == nil {
		return nil
	}
	if !slices.Contains([]string{"manual", "boot", "restart", "config", "recovery"}, trigger) ||
		!slices.Contains([]string{"prepare", "check", "launch", "cgroup", "state", "ready", "mode"}, stage) {
		return errors.New("无效的统计启动参数")
	}
	result := "failure"
	switch reason {
	case "":
		result, stage = "success", ""
	case "prepare_failed", "config_invalid", "launch_failed", "cgroup_failed", "state_write", "mode_sync_failed",
		"core_exit", "core_fatal", "port_in_use", "rule_set", "permission_denied",
		"api_auth", "api_timeout", "api_refused", "api_version", "api_unavailable", "no_instance":
	default:
		reason = "other"
	}
	return r.record(now, "core_start", properties{
		Trigger: trigger, Backend: backend, Result: result, FailureStage: stage, FailureReason: reason,
		DurationMillis: new(max(0, duration.Milliseconds())),
	})
}

func (r *Reporter) RecordExit(now time.Time, uptime time.Duration, backend, kind string) error {
	if r == nil || r.stopped.Load() {
		return nil
	}
	if kind != "clean" && kind != "signal" && kind != "error" {
		return errors.New("无效的统计退出类型")
	}
	return r.record(now, "core_unexpected_exit", properties{Backend: backend, ExitKind: kind, UptimeSeconds: new(max(0, int64(uptime/time.Second)))})
}

func (r *Reporter) record(now time.Time, name string, p properties) error {
	if p.Backend != "" && p.Backend != "tun" && p.Backend != "ebpf" {
		return errors.New("无效的统计入站类型")
	}
	err := r.modify(func(s *state) (bool, error) {
		r.append(s, name, now, p)
		return true, nil
	})
	if err == nil {
		r.Notify()
	}
	return err
}

func (r *Reporter) append(s *state, name string, now time.Time, p properties) {
	p.Version, p.VersionCode = r.version, r.versionCode
	p.Platform, p.Arch, p.Channel, p.CoreVersion = r.platform, runtime.GOARCH, Channel, CoreVersion
	p.DisableGeoIP = true
	bytes := [16]byte{}
	_, _ = rand.Read(bytes[:])
	bytes[6], bytes[8] = bytes[6]&0x0f|0x40, bytes[8]&0x3f|0x80
	id := fmt.Sprintf("%x-%x-%x-%x-%x", bytes[:4], bytes[4:6], bytes[6:8], bytes[8:10], bytes[10:])
	s.Pending = slices.DeleteFunc(s.Pending, func(e event) bool { return now.Sub(e.Timestamp) > retention })
	for len(s.Pending) >= maxEvents {
		index := slices.IndexFunc(s.Pending, func(e event) bool { return e.Name != "device_active" })
		if index < 0 {
			if name != "device_active" {
				return
			}
			index = 0
		}
		s.Pending = slices.Delete(s.Pending, index, index+1)
	}
	s.Pending = append(s.Pending, event{UUID: id, Name: name, Timestamp: now.UTC(), Properties: p})
}

func (r *Reporter) read() (state, error) {
	file, err := os.Open(r.statePath)
	if errors.Is(err, os.ErrNotExist) {
		return state{}, nil
	}
	if err != nil {
		return state{}, errors.New("统计状态不可读取")
	}
	defer file.Close()
	content, err := io.ReadAll(io.LimitReader(file, maxBytes+1))
	if err != nil || len(content) > maxBytes {
		return state{}, errors.New("统计状态不可读取或超过容量")
	}
	var s state
	if err := json.Unmarshal(content, &s, json.RejectUnknownMembers(true)); err != nil || len(s.Pending) > maxEvents || s.RetryCount < 0 || s.RetryCount > 3 {
		return state{}, errors.New("统计状态损坏，保留原文件")
	}
	return s, nil
}

func (r *Reporter) modify(change func(*state) (bool, error)) error {
	r.mu.Lock()
	defer r.mu.Unlock()
	lock, err := processlock.TryAcquire(r.lockPath)
	if err != nil {
		return err
	}
	defer lock.Release()
	s, err := r.read()
	if err != nil {
		return err
	}
	changed, err := change(&s)
	if err != nil || !changed {
		return err
	}
	content, err := json.Marshal(s, json.Deterministic(true))
	if err != nil || len(content) > maxBytes {
		return errors.New("统计状态超过容量")
	}
	return provider.WriteAtomic(r.statePath, content, 0o600)
}

// Notify 唤醒当前 Worker 的统计任务，不改变订阅失败退避。
func (r *Reporter) Notify() {
	if r != nil {
		select {
		case r.wake <- struct{}{}:
		default:
		}
	}
}

// Run 复用 Worker 生命周期，核心运行时每日记录活跃，离线队列按独立退避上传。
func (r *Reporter) Run(ctx context.Context, running func() bool, warn func()) {
	defer r.stopped.Store(true)
	for ctx.Err() == nil {
		now := time.Now()
		var recordErr error
		if running != nil && running() {
			_, recordErr = r.RecordActive(now)
		}
		next, flushErr := r.flush(ctx, now)
		if recordErr != nil || flushErr != nil {
			if warn != nil && !errors.Is(flushErr, context.Canceled) {
				warn()
			}
			// 状态无法写入时仍限制唤醒频率，不能被仪表盘轮询变成密集重试。
			if next.Before(now.Add(15 * time.Minute)) {
				next = now.Add(15 * time.Minute)
			}
		}
		day := now.In(beijing)
		midnight := time.Date(day.Year(), day.Month(), day.Day()+1, 0, 0, 0, 0, beijing)
		hash := fnv.New32a()
		_, _ = hash.Write([]byte(r.statePath))
		// 抖动按设备身份计算，不能用所有设备相同的固定模块路径。
		_, _ = hash.Write([]byte(r.deviceID))
		midnight = midnight.Add(time.Duration(hash.Sum32()%300) * time.Second)
		if next.IsZero() || midnight.Before(next) {
			next = midnight
		}
		timer := time.NewTimer(max(time.Second, time.Until(next)))
		select {
		case <-ctx.Done():
			timer.Stop()
			return
		case <-timer.C:
		case <-r.wake:
			timer.Stop()
			if (recordErr != nil || flushErr != nil) && next.After(time.Now()) {
				select {
				case <-ctx.Done():
					return
				case <-time.After(time.Until(next)):
				}
			}
		}
	}
}

func (r *Reporter) flush(ctx context.Context, now time.Time) (time.Time, error) {
	var snapshot []event
	var next time.Time
	err := r.modify(func(s *state) (bool, error) {
		next = s.NextAttempt
		before := len(s.Pending)
		s.Pending = slices.DeleteFunc(s.Pending, func(e event) bool { return now.Sub(e.Timestamp) > retention })
		if len(s.Pending) == 0 {
			changed := before != 0 || s.RetryCount != 0 || !s.NextAttempt.IsZero()
			s.RetryCount, s.NextAttempt, next = 0, time.Time{}, time.Time{}
			return changed, nil
		}
		if !next.After(now) {
			snapshot = slices.Clone(s.Pending)
		}
		return len(s.Pending) != before, nil
	})
	if err != nil || len(snapshot) == 0 {
		return next, err
	}
	wait, sendErr := r.send(ctx, snapshot, now)
	if ctx.Err() != nil {
		return next, ctx.Err()
	}
	err = r.modify(func(s *state) (bool, error) {
		if sendErr != nil {
			s.RetryCount = min(3, s.RetryCount+1)
			delays := [...]time.Duration{15 * time.Minute, time.Hour, 6 * time.Hour}
			s.NextAttempt = now.Add(max(wait, delays[s.RetryCount-1]))
		} else {
			// 仅确认本次快照，HTTP 期间其他请求新增的事件不得丢失。
			s.Pending = slices.DeleteFunc(s.Pending, func(e event) bool {
				return slices.ContainsFunc(snapshot, func(sent event) bool { return sent.UUID == e.UUID })
			})
			s.RetryCount, s.NextAttempt = 0, time.Time{}
		}
		next = s.NextAttempt
		if sendErr == nil && len(s.Pending) > 0 {
			next = now.Add(time.Minute)
		}
		return true, nil
	})
	return next, errors.Join(sendErr, err)
}

func (r *Reporter) send(ctx context.Context, events []event, now time.Time) (time.Duration, error) {
	defer r.client.CloseIdleConnections()
	if r.deviceID == "" {
		id, err := r.identify(ctx)
		if err != nil {
			return 0, err
		}
		if id == "" {
			return 0, errors.New("统计设备标识无效")
		}
		r.deviceID = id
	}
	if err := ctx.Err(); err != nil {
		return 0, err
	}
	if r.inspect != nil {
		r.compatibility = r.inspect(ctx, r.compatibility)
	}
	c := r.compatibility
	switch r.platform {
	case "android":
		if c.RootFramework != "" && c.AndroidAPI != "" && c.KernelSeries != "" && c.Manufacturer != "" && c.OSVersion != "" {
			r.inspect = nil
		}
		c.RootFramework = cmp.Or(c.RootFramework, "unknown")
		c.AndroidAPI = cmp.Or(c.AndroidAPI, "unknown")
		c.Manufacturer = cmp.Or(c.Manufacturer, "unknown")
	case "windows", "linux":
		if c.OSVersion != "" && (r.platform == "windows" || c.KernelSeries != "") {
			r.inspect = nil
		}
	}
	// 身份只附加到发送快照，离线队列不保存设备标识。
	for i := range events {
		events[i].Properties.DistinctID = r.deviceID
		events[i].Properties.compatibility = c
	}
	content, err := json.Marshal(struct {
		Token string  `json:"token"`
		Batch []event `json:"batch"`
	}{r.token, events}, json.Deterministic(true))
	if err != nil {
		return 0, errors.New("统计请求无法编码")
	}
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	request, err := http.NewRequestWithContext(ctx, http.MethodPost, r.endpoint, bytes.NewReader(content))
	if err != nil {
		return 0, errors.New("统计请求无法创建")
	}
	request.Header.Set("Content-Type", "application/json")
	request.Header.Set("User-Agent", "NetProxy")
	response, err := r.client.Do(request)
	if err != nil {
		return 0, errors.New("统计暂时无法上传")
	}
	_, readErr := io.Copy(io.Discard, io.LimitReader(response.Body, 4096))
	closeErr := response.Body.Close()
	if response.StatusCode >= 200 && response.StatusCode < 300 && readErr == nil && closeErr == nil {
		return 0, nil
	}
	var wait time.Duration
	if response.StatusCode == http.StatusTooManyRequests {
		header := response.Header.Get("Retry-After")
		if seconds, err := strconv.ParseInt(header, 10, 32); err == nil && seconds > 0 {
			wait = time.Duration(seconds) * time.Second
		} else if date, err := http.ParseTime(header); err == nil {
			wait = max(0, date.Sub(now))
		}
	}
	return min(wait, 24*time.Hour), errors.New("统计暂时无法上传")
}
