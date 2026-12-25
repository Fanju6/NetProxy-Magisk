package host

import (
	"context"
	"errors"
	"fmt"
	"maps"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/inbound"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
)

const googleFirewallChain = "zte_fw_gms"

type googleFirewall struct {
	rom     string // 仅已识别的 ColorOS 固件非空
	value   func(context.Context, string, ...string) string
	resolve func(context.Context, uint32, []string, ...string) (map[uint32]bool, error)
	filter  func(map[uint32]bool, bool) (int, error)
	watch   map[uint32]bool
	refresh time.Time
}

// WatchGoogleConnectivity 由唯一宿主持有；ColorOS 软重启后旧宿主可能继续运行。
func WatchGoogleConnectivity(ctx context.Context, options Options, boot bool) {
	if runtime.GOOS != "android" || !googleFirewallModuleActive(options.InstallRoot) {
		return
	}
	probe, cancel := context.WithTimeout(ctx, 3*time.Second)
	brand := googleSystemValue(probe, "getprop", "ro.product.brand")
	rom := googleSystemValue(probe, "getprop", "ro.build.version.oplusrom")
	cancel()
	g := googleFirewall{value: googleSystemValue, resolve: inbound.ResolveExclusivePackageUIDs, filter: colorOSGoogleMaps}
	if colorOSGoogleFirewall(brand, rom) {
		g.rom = rom
	} else if !googleFirewallBrand(brand) {
		return
	}
	var delay time.Duration
	if boot {
		delay = time.Minute
	}
	var lastReason string
	for {
		select {
		case <-ctx.Done():
			return
		case <-time.After(delay):
		}
		if ctx.Err() != nil {
			return
		}
		// KernelSU 软重启切换模块目录时，入口可能短暂不可见。
		if !googleFirewallModuleActive(options.InstallRoot) {
			if g.rom == "" {
				return
			}
			delay = time.Minute
			continue
		}

		check, cancel := context.WithTimeout(ctx, 15*time.Second)
		removed, reason, err := g.check(check)
		cancel()
		if ctx.Err() != nil {
			return
		}
		if err != nil {
			reason = err.Error()
			if reason != lastReason || removed != 0 {
				logService(options, "WARN", "module.google_firewall", "failed", "Google 联网修复未完全应用，已移除 %d 项匹配拦截: %v", removed, err)
			}
		} else if removed != 0 {
			logService(options, "INFO", "module.google_firewall", "success", "已移除 %d 项厂商 Google 联网拦截", removed)
		} else if reason != "" && reason != lastReason {
			logService(options, "INFO", "module.google_firewall", "skipped", "%s", reason)
		}
		if g.rom == "" {
			return
		}
		if reason != "" && reason == lastReason {
			delay = min(delay*2, 15*time.Minute)
		} else {
			delay = time.Minute
		}
		lastReason = reason
	}
}

func googleSystemValue(ctx context.Context, tool string, args ...string) string {
	out, err := exec.CommandContext(ctx, filepath.Join("/system/bin", tool), args...).Output()
	if err != nil {
		return ""
	}
	return strings.TrimSpace(string(out))
}

func (g *googleFirewall) check(ctx context.Context) (int, string, error) {
	// 缓存只用于只读探测。命中时重新解析包归属和策略，绝不按缓存删除。
	if time.Now().Before(g.refresh) {
		if hits, err := g.filter(g.watch, false); hits == 0 {
			return 0, "", err
		}
	}

	packages := []string{"com.google.android.gms", "com.android.vending"}
	if g.rom != "" {
		packages = append(packages, "com.google.android.configupdater")
	}
	const gsf = "com.google.android.gsf"
	uids, err := g.resolve(ctx, 0, packages, gsf)
	if err != nil {
		return 0, "", errors.New("无法确认主用户 Google 应用 UID")
	}
	var clone map[uint32]bool
	var users string
	if g.rom != "" {
		users = g.value(ctx, "cmd", "user", "list", "-v")
		if colorOSHasClone(users) {
			clone, err = g.resolve(ctx, 999, packages, gsf)
		}
	}
	if len(uids)+len(clone) == 0 {
		return 0, "未找到可独立处理的 Google 应用 UID", nil
	}
	if g.rom == "" {
		removed, err := repairGoogleFirewall(uids, func(tool string, args ...string) ([]byte, error) {
			return exec.CommandContext(ctx, filepath.Join("/system/bin", tool), args...).Output()
		})
		return removed, "", err
	}
	g.watch = maps.Clone(uids)
	maps.Copy(g.watch, clone)
	g.refresh = time.Now().Add(time.Hour)
	if users == "" || err != nil {
		// 软重启过程中用户服务可能尚未就绪，不长时间缓存不完整的分身名单。
		g.refresh = time.Now().Add(2 * time.Minute)
	}
	if hits, err := g.filter(g.watch, false); hits == 0 {
		return 0, "", err
	}
	if skip := colorOSGooglePolicy(g.rom,
		g.value(ctx, "am", "get-current-user"),
		g.value(ctx, "settings", "--user", "0", "get", "secure", "google_restric_info"),
		g.value(ctx, "settings", "get", "global", "oplus_user_change_gms_network_control"),
		g.value(ctx, "settings", "get", "global", "oplus_comm_trafficmonitor_gms_network_control"),
	); skip != "" {
		return 0, skip, nil
	}
	var skip string
	if len(clone) != 0 {
		if g.value(ctx, "settings", "--user", "999", "get", "secure", "google_restric_info") == "1" {
			maps.Copy(uids, clone)
		} else {
			skip = "未确认系统自动限制分身 Google 联网，已跳过分身"
		}
	}
	if ctx.Err() != nil {
		return 0, "", ctx.Err()
	}
	removed, err := g.filter(uids, true)
	return removed, skip, err
}

func colorOSGoogleFirewall(brand, rom string) bool {
	brand = strings.ToLower(strings.TrimSpace(brand))
	major, _, _ := strings.Cut(strings.TrimSpace(rom), ".")
	return (brand == "oneplus" || brand == "oppo" || brand == "realme") && (major == "V16" || major == "V17")
}

func colorOSHasClone(users string) bool {
	for line := range strings.SplitSeq(users, "\n") {
		_, info, _ := strings.Cut(line, ": ")
		i := strings.LastIndex(info, ", type=")
		if strings.HasPrefix(info, "id=999, ") && i >= 0 &&
			strings.HasPrefix(info[i:], ", type=profile.CLONE, ") && strings.Contains(info[i:], "(parentId=0)") {
			return true
		}
	}
	return false
}

func colorOSGooglePolicy(rom, user, restricted, manual, monitor string) string {
	switch {
	case user != "0":
		return "前台不是主用户或无法确认用户"
	case restricted != "1":
		return "未确认系统自动限制 Google 联网"
	case !colorOSGooglePolicyUnset(manual):
		return "已手动设置 Google 联网策略或无法确认设置"
	case colorOSGooglePolicyUnset(monitor):
		return ""
	}
	// 部分 ColorOS 16 固件出厂即为 1，此时用户修改标记仍为 null。
	if major, _, _ := strings.Cut(rom, "."); major == "V16" && monitor == "1" && manual == "null" {
		return ""
	}
	return "无法确认厂商 Google 联网策略为默认值"
}

func colorOSGooglePolicyUnset(value string) bool {
	value = strings.TrimSpace(value)
	return value == "null" || value == "0"
}

func googleFirewallBrand(brand string) bool {
	switch strings.ToLower(strings.TrimSpace(brand)) {
	case "redmagic", "nubia", "zte":
		return true
	default:
		return false
	}
}

func googleFirewallModuleActive(dir string) bool {
	for _, marker := range []string{"disable", "remove"} {
		if _, err := os.Lstat(filepath.Join(dir, marker)); !errors.Is(err, os.ErrNotExist) {
			return false
		}
	}
	_, err := os.Stat(paths.New(dir).Executable())
	return err == nil
}

func repairGoogleFirewall(uids map[uint32]bool, run func(string, ...string) ([]byte, error)) (int, error) {
	var failures error
	removed := 0
	for _, tool := range []string{"iptables", "ip6tables"} {
		rules, err := run(tool, "-w", "2", "-t", "filter", "-S")
		if errors.Is(err, os.ErrNotExist) {
			continue
		}
		if err != nil {
			failures = errors.Join(failures, fmt.Errorf("%s: 读取规则失败: %w", tool, err))
			continue
		}
		for line := range strings.SplitSeq(string(rules), "\n") {
			rule := strings.Fields(line)
			if !isGoogleFirewallRule(rule, uids) {
				continue
			}
			if _, err := run(tool, append([]string{"-w", "2", "-t", "filter", "-D"}, rule[1:]...)...); err != nil {
				failures = errors.Join(failures, fmt.Errorf("%s: 删除匹配规则失败: %w", tool, err))
				break
			}
			removed++
		}
	}
	return removed, failures
}

// Only the vendor's dedicated GMS chain and single-UID owner rules are eligible.
// Generic Android firewall chains and unfamiliar rule shapes must remain untouched.
func isGoogleFirewallRule(rule []string, uids map[uint32]bool) bool {
	if len(rule) != 8 && len(rule) != 10 {
		return false
	}
	if rule[0] != "-A" || rule[1] != googleFirewallChain || rule[2] != "-m" || rule[3] != "owner" ||
		rule[4] != "--uid-owner" || rule[6] != "-j" {
		return false
	}
	uid, err := strconv.ParseUint(rule[5], 10, 32)
	if err != nil || !uids[uint32(uid)] {
		return false
	}
	return (rule[7] == "DROP" && len(rule) == 8) ||
		(rule[7] == "REJECT" && (len(rule) == 8 || rule[8] == "--reject-with" && !strings.HasPrefix(rule[9], "-")))
}
