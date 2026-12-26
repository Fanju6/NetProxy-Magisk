package inbound

import (
	"context"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"fmt"
	"net/netip"
	"os"
	"path/filepath"
	"slices"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/platform"
	"github.com/sagernet/sing-box/option"
)

type Runtime struct {
	ProcessPolicy *AppPolicy       `json:"-"`
	Inbounds      []jsontext.Value `json:"inbounds"`
}

type BuildResult struct {
	Runtime         Runtime
	MissingPackages []PackageRef
	Backend         string
}

// CaptureTailnet 让本机组网地址进入 sing-box 的 preferred_by 匹配，不扩大热点接管范围。
func (c *Config) CaptureTailnet(subnets bool) error {
	native, err := c.EBPFOptions()
	if err != nil {
		return err
	}
	local, _ := native.EffectiveEnablement()
	if !local {
		return nil
	}
	prefixes := []string{"100.64.0.0/10", "fd7a:115c:a1e0::/48"}
	if subnets {
		prefixes = append(prefixes, "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "fc00::/7")
	}
	for _, text := range prefixes {
		prefix := netip.MustParsePrefix(text)
		if !slices.Contains(native.Local.BypassExclude, prefix) {
			native.Local.BypassExclude = append(native.Local.BypassExclude, prefix)
		}
	}
	c.EBPF, err = marshalNative(ebpfInbound{Type: "ebpf", Tag: Tag, EBPFInboundOptions: native})
	return err
}

// WithDNSBypass 只覆盖运行时副本，不修改用户保存的入站偏好。
func (c Config) WithDNSBypass(bypass bool) (Config, error) {
	if !bypass {
		return c, nil
	}
	var err error
	if c.Backend == "ebpf" {
		native, nativeErr := c.EBPFOptions()
		if nativeErr != nil {
			return c, nativeErr
		}
		local, shared := native.EffectiveEnablement()
		if local {
			native.Local.DNSMode = "off"
		}
		if shared {
			native.Shared.DNSMode = "off"
		}
		c.EBPF, err = marshalNative(ebpfInbound{Type: "ebpf", Tag: Tag, EBPFInboundOptions: native})
	} else {
		native, nativeErr := c.TUNOptions()
		if nativeErr != nil {
			return c, nativeErr
		}
		native.DNSMode = "disabled"
		c.TUN, err = marshalNative(tunInbound{Type: "tun", Tag: Tag, TunInboundOptions: native})
	}
	return c, err
}

func (c Config) DNSState() (string, error) {
	if c.Backend == "ebpf" {
		native, err := c.EBPFOptions()
		if err != nil {
			return "", err
		}
		local, shared := native.EffectiveEnablement()
		if !local {
			native.Local.DNSMode = ""
		}
		if !shared {
			native.Shared.DNSMode = ""
		}
		return fmt.Sprintf("ebpf:%t:%s:%t:%s", local, native.Local.DNSMode, shared, native.Shared.DNSMode), nil
	}
	native, err := c.TUNOptions()
	if err != nil {
		return "", err
	}
	return "tun:" + native.DNSMode, nil
}

func RuntimeDNSState(content []byte, target platform.OS) (string, error) {
	var runtime Runtime
	if err := json.Unmarshal(content, &runtime); err != nil {
		return "", err
	}
	var managed jsontext.Value
	var backend string
	for _, entry := range runtime.Inbounds {
		var identity struct {
			Type string `json:"type"`
			Tag  string `json:"tag"`
		}
		if err := json.Unmarshal(entry, &identity); err != nil {
			return "", err
		}
		if identity.Tag != Tag {
			continue
		}
		if managed != nil || (identity.Type != "ebpf" && identity.Type != "tun") {
			return "", fmt.Errorf("受管运行时入站无效")
		}
		managed, backend = entry, identity.Type
	}
	if managed == nil {
		return "", fmt.Errorf("运行时配置缺少受管入站")
	}
	c := Config{Backend: backend, EBPF: managed, TUN: managed, target: target}
	return c.DNSState()
}

func (c Config) Build(ctx context.Context) (BuildResult, error) {
	if err := ctx.Err(); err != nil {
		return BuildResult{}, err
	}
	result, err := c.BuildWithResolver(func(refs []PackageRef) (PackageUIDResolution, error) {
		return ResolvePackageUIDs(ctx, refs)
	})
	if err == nil {
		err = ctx.Err()
	}
	if err != nil {
		return BuildResult{}, err
	}
	return result, nil
}

func (c Config) BuildWithResolver(resolve PackageUIDResolver) (BuildResult, error) {
	if err := c.validateOuter(); err != nil {
		return BuildResult{}, err
	}
	if err := c.validateSection(c.Backend); err != nil {
		return BuildResult{}, err
	}
	var content []byte
	var resolution PackageUIDResolution
	var err error
	switch c.Backend {
	case "ebpf":
		native, nativeErr := c.EBPFOptions()
		if nativeErr != nil {
			return BuildResult{}, nativeErr
		}
		local, _ := native.EffectiveEnablement()
		if local && !c.target.Desktop() && c.App.Enabled {
			resolution, err = c.resolveApplications(resolve)
			if err != nil {
				return BuildResult{}, err
			}
			if c.App.Mode == "whitelist" {
				native.Local.IncludeUID = append(native.Local.IncludeUID, resolution.UIDs...)
				// 空 include 在内核中表示不限 UID；空白名单须排除全部有效 UID，最大 uint32 是无效 UID。
				if len(native.Local.IncludeUID)+len(native.Local.IncludeUIDRange) == 0 {
					native.Local.ExcludeUIDRange = []string{"0:4294967294"}
				}
			} else {
				native.Local.ExcludeUID = append(native.Local.ExcludeUID, resolution.UIDs...)
			}
		}
		if local {
			if err := c.applyRootPolicy(&native.Local.IncludeUID, native.Local.IncludeUIDRange, &native.Local.ExcludeUID, &native.Local.ExcludeUIDRange,
				len(native.Local.IncludePackage) > 0); err != nil {
				return BuildResult{}, err
			}
		}
		native, err = normalizeEBPF(native)
		if err == nil {
			content, err = marshalNative(ebpfInbound{Type: "ebpf", Tag: Tag, EBPFInboundOptions: native})
		}
	case "tun":
		native, nativeErr := c.TUNOptions()
		if nativeErr != nil {
			return BuildResult{}, nativeErr
		}
		if !c.target.Desktop() && c.App.Enabled {
			resolution, err = c.resolveApplications(resolve)
			if err != nil {
				return BuildResult{}, err
			}
			if c.App.Mode == "whitelist" {
				native.IncludeUID = append(native.IncludeUID, resolution.UIDs...)
				if len(native.IncludeUID)+len(native.IncludeUIDRange) == 0 {
					native.ExcludeUIDRange = []string{"0:4294967294"}
				}
			} else {
				native.ExcludeUID = append(native.ExcludeUID, resolution.UIDs...)
			}
		}
		if err := c.applyRootPolicy(&native.IncludeUID, native.IncludeUIDRange, &native.ExcludeUID, &native.ExcludeUIDRange,
			len(native.IncludePackage) > 0); err != nil {
			return BuildResult{}, err
		}
		native, err = normalizeTUN(native)
		if err == nil {
			content, err = marshalNative(tunInbound{Type: "tun", Tag: Tag, TunInboundOptions: native})
		}
	}
	if err != nil {
		return BuildResult{}, err
	}
	runtime := Runtime{Inbounds: []jsontext.Value{content}}
	if c.target.Desktop() && c.App.Enabled {
		runtime.ProcessPolicy = &c.App
	}
	return BuildResult{Runtime: runtime, MissingPackages: resolution.Missing, Backend: c.Backend}, nil
}

func (c Config) resolveApplications(resolve PackageUIDResolver) (PackageUIDResolution, error) {
	values := c.App.BypassApps
	if c.App.Mode == "whitelist" {
		values = c.App.ProxyApps
	}
	refs, err := packageRefs(values)
	if err != nil {
		return PackageUIDResolution{}, err
	}
	resolution := PackageUIDResolution{}
	if len(refs) > 0 {
		if resolve == nil {
			return resolution, validationError("inbound.resolver_required", "app", "分应用策略需要包名 UID 解析器")
		}
		resolution, err = resolve(refs)
		if err != nil {
			return PackageUIDResolution{}, err
		}
	}
	return resolution, nil
}

// EffectiveContent 不查询设备 UID；仅比较会投影到当前入站的配置，应用重装仍由 reload 重新解析。
func (c Config) EffectiveContent() ([]byte, error) {
	if err := c.validateOuter(); err != nil {
		return nil, err
	}
	if err := c.validateSection(c.Backend); err != nil {
		return nil, err
	}
	app := c.App
	var content []byte
	var err error
	switch c.Backend {
	case "ebpf":
		var native option.EBPFInboundOptions
		native, err = c.EBPFOptions()
		if err != nil {
			return nil, err
		}
		local, _ := native.EffectiveEnablement()
		if !local {
			app.Enabled = false
		} else if err := c.applyRootPolicy(&native.Local.IncludeUID, native.Local.IncludeUIDRange, &native.Local.ExcludeUID, &native.Local.ExcludeUIDRange,
			len(native.Local.IncludePackage) > 0); err != nil {
			return nil, err
		}
		native, err = normalizeEBPF(native)
		if err == nil {
			content, err = marshalNative(ebpfInbound{Type: "ebpf", Tag: Tag, EBPFInboundOptions: native})
		}
	case "tun":
		var native option.TunInboundOptions
		native, err = c.TUNOptions()
		if err != nil {
			return nil, err
		}
		if err := c.applyRootPolicy(&native.IncludeUID, native.IncludeUIDRange, &native.ExcludeUID, &native.ExcludeUIDRange,
			len(native.IncludePackage) > 0); err != nil {
			return nil, err
		}
		native, err = normalizeTUN(native)
		if err == nil {
			content, err = marshalNative(tunInbound{Type: "tun", Tag: Tag, TunInboundOptions: native})
		}
	}
	if err != nil {
		return nil, err
	}
	if !app.Enabled {
		app = AppPolicy{}
	} else {
		values := app.BypassApps
		if app.Mode == "whitelist" {
			values = app.ProxyApps
		}
		if c.target.Desktop() {
			values = slices.Clone(values)
		} else {
			refs, err := packageRefs(values)
			if err != nil {
				return nil, err
			}
			values = make([]string, 0, len(refs))
			for _, ref := range refs {
				values = append(values, ref.String())
			}
		}
		slices.Sort(values)
		app.ProxyApps, app.BypassApps = nil, nil
		if app.Mode == "whitelist" {
			app.ProxyApps = values
		} else {
			app.BypassApps = values
		}
	}
	return json.Marshal(map[string]any{"backend": c.Backend, "app": app, c.Backend: jsontext.Value(content)}, json.Deterministic(true))
}

func WriteAtomic(ctx context.Context, path string, config Config) ([]PackageRef, error) {
	built, err := config.Build(ctx)
	if err != nil {
		return nil, err
	}
	content, err := json.Marshal(built.Runtime, json.Deterministic(true), jsontext.WithIndent("  "))
	if err != nil {
		return nil, err
	}
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return nil, err
	}
	tmp, err := os.CreateTemp(filepath.Dir(path), ".inbound-")
	if err != nil {
		return nil, err
	}
	defer os.Remove(tmp.Name())
	defer tmp.Close()
	if err = tmp.Chmod(0o600); err == nil {
		_, err = tmp.Write(append(content, '\n'))
	}
	if err == nil {
		err = tmp.Sync()
	}
	if closeErr := tmp.Close(); err == nil {
		err = closeErr
	}
	if err != nil {
		return nil, err
	}
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	if err := os.Rename(tmp.Name(), path); err != nil {
		return nil, err
	}
	return built.MissingPackages, nil
}
