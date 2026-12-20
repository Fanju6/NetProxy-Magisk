package service

import (
	"encoding/json"
	"strings"
	"testing"
)

func TestDeviceMemoryTotal(t *testing.T) {
	for _, test := range []struct {
		text string
		want uint64
	}{
		{"MemTotal:  8192 kB\nMemFree:  1024 kB\n", 8192 * 1024},
		{"MemFree:  1024 kB\n", 0},
		{"MemTotal: 8192", 0},
		{"MemTotal: 18446744073709551615 kB", 0},
	} {
		if got := parseMemTotal(test.text); got != test.want {
			t.Errorf("parseMemTotal(%q) = %d; want %d", test.text, got, test.want)
		}
	}
}

func TestCoreMemoryPercent(t *testing.T) {
	percent := memoryPercent(123, 400)
	if percent == nil || *percent != 30.75 {
		t.Fatal("百分比计算错误", percent)
	}
	if memoryPercent(0, 400) != nil || memoryPercent(123, 0) != nil {
		t.Fatal("缺少任一采样都不能生成百分比")
	}
	for _, test := range []struct {
		status Status
		want   string
	}{
		{Status{MemoryPercent: percent}, `"memory_percent":30.75`},
		{Status{}, `"memory_percent":null`},
	} {
		data, err := json.Marshal(test.status)
		if err != nil || !strings.Contains(string(data), test.want) || strings.Contains(string(data), `"memory_bytes"`) {
			t.Fatalf("状态接口内存字段有误: %s, %v", data, err)
		}
	}
}
