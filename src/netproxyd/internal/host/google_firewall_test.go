package host

import (
	"context"
	"errors"
	"maps"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"testing/synctest"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
)

func TestGoogleFirewallDeletesOnlyExactGoogleOwnerRules(t *testing.T) {
	v4 := "-A zte_fw_gms -m owner --uid-owner 10123 -j DROP"
	v6 := "-A zte_fw_gms -m owner --uid-owner 10456 -j REJECT --reject-with icmp6-adm-prohibited"
	untouched := []string{
		"-A fw_OUTPUT -m owner --uid-owner 10123 -j DROP",
		"-A fw_OUTPUT_oplus_dns -m owner --uid-owner 10123 -j DROP",
		"-A fw_INPUT -i wlan+ -m bpf --object-pinned /sys/fs/bpf/prog_oplus-netd_skfilter_reject_wlan_uid -j REJECT",
		"-A fw_OUTPUT -o wlan+ -m bpf --object-pinned /sys/fs/bpf/prog_oplus-netd_skfilter_reject_wlan_uid -j REJECT",
		"-A fw_OUTPUT_oplus_dns -p udp --dport 53 -m string --string example.invalid --algo bm -j REJECT",
		"-A fw_OUTPUT -s ::1/128 ! -o lo -j DROP",
		"-A zte_fw_gms -m string --string \"DROP -m owner --uid-owner 10123\" -j ACCEPT",
		"-A zte_fw_gms -m owner --uid-owner 10299 -j DROP",
		"-A zte_fw_gms -o wlan+ -m owner --uid-owner 10123 -j DROP",
		"-A zte_fw_gms -m owner --uid-owner 10123-10456 -j DROP",
		"-A zte_fw_gms -m owner ! --uid-owner 10123 -j REJECT",
		"-A zte_fw_gms -j DROP",
	}
	rules := map[string][]string{
		"iptables":  append(slices.Clone(untouched), v4),
		"ip6tables": append(slices.Clone(untouched), v6),
	}
	run := func(tool string, args ...string) ([]byte, error) {
		t.Helper()
		if len(args) < 5 || !slices.Equal(args[:4], []string{"-w", "2", "-t", "filter"}) {
			t.Fatalf("unexpected command: %s %v", tool, args)
		}
		switch args[4] {
		case "-S":
			return []byte(strings.Join(rules[tool], "\n")), nil
		case "-D":
			spec := "-A " + strings.Join(args[5:], " ")
			if want := map[string]string{"iptables": v4, "ip6tables": v6}[tool]; spec != want {
				t.Fatalf("unexpected deletion: %s %s", tool, spec)
			}
			i := slices.Index(rules[tool], spec)
			if i < 0 {
				t.Fatalf("duplicate deletion: %s %s", tool, spec)
			}
			rules[tool] = slices.Delete(rules[tool], i, i+1)
			return nil, nil
		default:
			t.Fatalf("unexpected operation: %v", args)
			return nil, nil
		}
	}
	uids := map[uint32]bool{10123: true, 10456: true}
	if count, err := repairGoogleFirewall(uids, run); count != 2 || err != nil {
		t.Fatalf("first pass: count=%d, err=%v", count, err)
	}
	for tool, current := range rules {
		if !slices.Equal(current, untouched) {
			t.Fatalf("%s changed unrelated rules: %v", tool, current)
		}
	}
	if count, err := repairGoogleFirewall(uids, run); count != 0 || err != nil {
		t.Fatalf("second pass: count=%d, err=%v", count, err)
	}
}

func TestGoogleFirewallDealsWithFamiliesIndependently(t *testing.T) {
	for _, failure := range []error{os.ErrNotExist, errors.New("lock busy")} {
		count, err := repairGoogleFirewall(map[uint32]bool{10123: true}, func(tool string, args ...string) ([]byte, error) {
			if tool == "iptables" {
				return nil, failure
			}
			if args[4] == "-S" {
				return []byte("-A zte_fw_gms -m owner --uid-owner 10123 -j DROP\n"), nil
			}
			return nil, nil
		})
		if count != 1 || (err != nil) == errors.Is(failure, os.ErrNotExist) {
			t.Fatalf("count=%d, err=%v, input=%v", count, err, failure)
		}
	}
}

func TestGoogleFirewallBootGuards(t *testing.T) {
	if !googleFirewallBrand(" REDMAGIC\n") || !googleFirewallBrand("nubia") ||
		googleFirewallBrand("OnePlus") || googleFirewallBrand("generic") {
		t.Fatal("vendor gate admitted an unexpected brand")
	}
	root := t.TempDir()
	executable := paths.New(root).Executable()
	if err := os.MkdirAll(filepath.Dir(executable), 0o700); err != nil {
		t.Fatal(err)
	}
	if googleFirewallModuleActive(root) {
		t.Fatal("missing module executable accepted")
	}
	if err := os.WriteFile(executable, nil, 0o700); err != nil {
		t.Fatal(err)
	}
	if !googleFirewallModuleActive(root) {
		t.Fatal("active module rejected")
	}
	for _, marker := range []string{"disable", "remove"} {
		path := filepath.Join(root, marker)
		if err := os.WriteFile(path, nil, 0o600); err != nil {
			t.Fatal(err)
		}
		if googleFirewallModuleActive(root) {
			t.Fatalf("module with %s marker accepted", marker)
		}
		if err := os.Remove(path); err != nil {
			t.Fatal(err)
		}
	}
}

func TestColorOSGoogleFirewallGuards(t *testing.T) {
	for _, tc := range []struct {
		brand, rom string
		want       bool
	}{
		{"OnePlus\n", "V16.0.0\n", true},
		{"OPPO", "V16", true},
		{"OnePlus", "V17.0.0\n", true},
		{"oppo", "V17", true},
		{" Realme\n", "V17.0.0", true},
		{"realme", "V16.0.0", true},
		{"realme", "V18.0.0", false},
		{"OnePlus", "", false},
		{"OnePlus", "V18.0.0", false},
		{"OPPO", "V170.0", false},
		{"other", "V16.0.0", false},
		{"other", "V17.0.0", false},
	} {
		if got := colorOSGoogleFirewall(tc.brand, tc.rom); got != tc.want {
			t.Errorf("brand=%q rom=%q: got %t, want %t", tc.brand, tc.rom, got, tc.want)
		}
	}
	for _, value := range []string{"", "1", "4", "-1", "error"} {
		if colorOSGooglePolicyUnset(value) {
			t.Fatalf("allowed unknown or manually configured policy %q", value)
		}
	}
	if !colorOSGooglePolicyUnset("null\n") || !colorOSGooglePolicyUnset("0") {
		t.Fatal("known unset policy values rejected")
	}
}

func TestColorOSGooglePolicy(t *testing.T) {
	for _, tc := range []struct {
		rom, user, restricted, manual, monitor string
		allow                                  bool
	}{
		{"V16.0.0", "0", "1", "null", "1", true},
		{"V17.0.0", "0", "1", "null", "null", true},
		{"V17", "0", "1", "0", "0", true},
		{"V17", "0", "1", "null", "1", false},
		{"V16", "0", "1", "1", "1", false},
		{"V16", "0", "1", "1", "0", false},
		{"V16", "0", "1", "", "1", false},
		{"V16", "0", "1", "null", "", false},
		{"V16", "0", "1", "null", "2", false},
		{"V16", "0", "0", "null", "1", false},
		{"V16", "10", "1", "null", "1", false},
	} {
		reason := colorOSGooglePolicy(tc.rom, tc.user, tc.restricted, tc.manual, tc.monitor)
		if (reason == "") != tc.allow {
			t.Errorf("%+v: reason=%q", tc, reason)
		}
	}
}

const colorOSClone = "1: id=999, name=MultiApp, type=profile.CLONE, flags=PROFILE (parentId=0) (running)"

func TestColorOSCloneScope(t *testing.T) {
	if !colorOSHasClone("2 users:\n" + colorOSClone + "\n") {
		t.Fatal("主用户分身未识别")
	}
	for _, line := range []string{
		"", "UserInfo{999:MultiApp:4001010}",
		strings.Replace(colorOSClone, "999", "10", 1),
		strings.Replace(colorOSClone, "profile.CLONE", "profile.MANAGED", 1),
		strings.Replace(colorOSClone, "MultiApp", "MultiApp, type=profile.CLONE, (parentId=0)", 1) + ", type=profile.MANAGED, flags=PROFILE (parentId=10)",
		strings.Replace(colorOSClone, "parentId=0", "parentId=10", 1),
	} {
		if colorOSHasClone(line) {
			t.Fatalf("不应接受 %q", line)
		}
	}
}

func TestColorOSGooglePolicyReload(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		const owner, clone, other = 10235, 99910235, 10456
		blocked := map[uint32]bool{other: true}
		manual, cloneRestricted := "null", "1"
		currentUID := uint32(owner)
		var commands int
		g := googleFirewall{
			rom: "V16.0.0",
			value: func(_ context.Context, tool string, args ...string) string {
				commands++
				switch tool + " " + strings.Join(args, " ") {
				case "cmd user list -v":
					return colorOSClone
				case "am get-current-user":
					return "0"
				case "settings get global oplus_user_change_gms_network_control":
					return manual
				case "settings --user 999 get secure google_restric_info":
					return cloneRestricted
				case "settings --user 0 get secure google_restric_info", "settings get global oplus_comm_trafficmonitor_gms_network_control":
					return "1"
				}
				t.Fatalf("unexpected query: %s %v", tool, args)
				return ""
			},
			resolve: func(_ context.Context, user uint32, names []string, companions ...string) (map[uint32]bool, error) {
				commands++
				if !slices.Contains(names, "com.google.android.configupdater") || !slices.Equal(companions, []string{"com.google.android.gsf"}) {
					t.Fatal(names, companions)
				}
				switch user {
				case 0:
					return map[uint32]bool{currentUID: true}, nil
				case 999:
					return map[uint32]bool{clone: true}, nil
				}
				t.Fatalf("unexpected user: %d", user)
				return nil, nil
			},
			filter: func(uids map[uint32]bool, remove bool) (int, error) {
				n := 0
				for uid := range uids {
					if blocked[uid] {
						n++
						if remove {
							delete(blocked, uid)
						}
					}
				}
				return n, nil
			},
		}
		check := func(want int) {
			t.Helper()
			got, reason, err := g.check(t.Context())
			if err != nil || got != want || !blocked[other] {
				t.Fatalf("removed=%d want=%d reason=%q err=%v remaining=%v", got, want, reason, err, blocked)
			}
		}
		check(0)
		commands = 0
		time.Sleep(time.Minute)
		check(0)
		if commands != 0 {
			t.Fatal("空闲探测不应调用 Android 命令")
		}
		// 软重启后原宿主仍存活，内核中的限制表重新写入。
		blocked[owner], blocked[clone] = true, true
		check(2)
		blocked[owner], blocked[clone] = true, true
		manual = "1"
		check(0)
		manual, cloneRestricted = "null", "0"
		check(1)
		if !maps.Equal(blocked, map[uint32]bool{clone: true, other: true}) {
			t.Fatal("分身限制未保留", blocked)
		}
		cloneRestricted = "1"
		check(1)
		blocked[owner] = true
		currentUID++
		check(0)
		if !blocked[owner] {
			t.Fatal("按失效的缓存 UID 执行了清理")
		}
		currentUID++
		blocked[currentUID] = true
		time.Sleep(time.Hour)
		check(1)
	})
}
