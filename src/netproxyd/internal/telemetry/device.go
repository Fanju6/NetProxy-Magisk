package telemetry

import (
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"strconv"
	"strings"
)

// 仅保留系统版本及兼容性分桶，不接收完整机型或系统描述。
type compatibility struct {
	OSVersion     string `json:"os_version,omitzero"`
	OSBuild       uint32 `json:"os_build,omitzero"`
	Distribution  string `json:"distribution,omitzero"`
	RootFramework string `json:"root_framework,omitzero"`
	AndroidAPI    string `json:"android_api,omitzero"`
	KernelSeries  string `json:"kernel_series,omitzero"`
	Manufacturer  string `json:"manufacturer,omitzero"`
}

func desktopID(system, raw string) (string, error) {
	value := strings.TrimSpace(raw)
	if system == "windows" && len(value) == 36 && value[8] == '-' && value[13] == '-' && value[18] == '-' && value[23] == '-' {
		value = strings.ReplaceAll(value, "-", "")
	}
	var id [16]byte
	if len(value) != 32 {
		return "", errors.New("统计设备标识无效")
	}
	if _, err := hex.Decode(id[:], []byte(value)); err != nil || id == [16]byte{} {
		return "", errors.New("统计设备标识无效")
	}
	mac := hmac.New(sha256.New, []byte("NetProxy:telemetry:"+system))
	mac.Write(id[:])
	return hex.EncodeToString(mac.Sum(nil)), nil
}

func hashDeviceID(value string) (string, error) {
	value = strings.TrimSpace(value)
	if value == "" || len(value) > 16 || strings.IndexFunc(value, func(c rune) bool {
		return !strings.ContainsRune("0123456789abcdefABCDEF", c)
	}) >= 0 {
		return "", errors.New("统计设备标识无效")
	}
	id, err := strconv.ParseUint(value, 16, 64)
	if err != nil || id == 0 {
		return "", errors.New("统计设备标识无效")
	}
	hash := sha256.Sum256(fmt.Appendf(nil, "NetProxy:telemetry:%016x", id))
	return fmt.Sprintf("%x", hash), nil
}

func rootFramework(exists func(string) bool) string {
	detected := ""
	for _, candidate := range []struct{ name, path string }{
		{"kernelsu", "/data/adb/ksud"},
		{"apatch", "/data/adb/apd"},
		{"magisk", "/data/adb/magisk/busybox"},
	} {
		if !exists(candidate.path) {
			continue
		}
		if detected != "" {
			return "multiple"
		}
		detected = candidate.name
	}
	if detected == "" {
		return "unknown"
	}
	return detected
}

func versionNumber(value string) string {
	api, err := strconv.ParseUint(strings.TrimSpace(value), 10, 8)
	if err != nil || api == 0 {
		return "unknown"
	}
	return strconv.FormatUint(api, 10)
}

func kernelSeries(value string) string {
	major, minor, _ := strings.Cut(strings.TrimSpace(value), ".")
	minor, _, _ = strings.Cut(minor, ".")
	if _, err := strconv.ParseUint(major, 10, 8); err != nil {
		return "unknown"
	}
	if _, err := strconv.ParseUint(minor, 10, 8); err != nil {
		return "unknown"
	}
	return major + "." + minor
}

func manufacturer(value string) string {
	value = strings.ToLower(strings.TrimSpace(value))
	switch {
	case value == "":
		return "unknown"
	case strings.Contains(value, "oneplus"):
		return "oneplus"
	case strings.Contains(value, "xiaomi"), strings.Contains(value, "redmi"), strings.Contains(value, "poco"):
		return "xiaomi"
	case strings.Contains(value, "samsung"):
		return "samsung"
	case strings.Contains(value, "google"):
		return "google"
	case strings.Contains(value, "huawei"):
		return "huawei"
	case strings.Contains(value, "honor"):
		return "honor"
	case strings.Contains(value, "oppo"):
		return "oppo"
	case strings.Contains(value, "vivo"):
		return "vivo"
	case strings.Contains(value, "realme"):
		return "realme"
	default:
		return "other"
	}
}
