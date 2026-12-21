package service

import (
	"os"
	"runtime"

	"github.com/sagernet/sing/common/memory"
	"strconv"
	"strings"
	"sync"
)

// 设备的物理内存容量在宿主生命周期内不变，不在 SSE 中重复读取。
var deviceMemoryTotal = sync.OnceValue(func() uint64 {
	if runtime.GOOS == "windows" {
		return memory.Limit()
	}
	data, err := os.ReadFile("/proc/meminfo")
	if err != nil {
		return 0
	}
	return parseMemTotal(string(data))
})

func parseMemTotal(content string) uint64 {
	for line := range strings.SplitSeq(content, "\n") {
		value, ok := strings.CutPrefix(line, "MemTotal:")
		if !ok {
			continue
		}
		fields := strings.Fields(value)
		if len(fields) != 2 || fields[1] != "kB" {
			break
		}
		kib, err := strconv.ParseUint(fields[0], 10, 54)
		if err == nil {
			return kib * 1024
		}
		break
	}
	return 0
}

func CoreMemoryPercent(used uint64) *float64 {
	return memoryPercent(used, deviceMemoryTotal())
}

func memoryPercent(used, total uint64) *float64 {
	if used == 0 || total == 0 {
		return nil
	}
	percent := float64(used) / float64(total) * 100
	return &percent
}
