package service

import (
	"unsafe"

	"golang.org/x/sys/windows"
)

var getSystemTimes = windows.NewLazySystemDLL("kernel32.dll").NewProc("GetSystemTimes")

func processCPUTicks(pid int) uint64 {
	ownedCore.Lock()
	defer ownedCore.Unlock()
	if ownedCore.process == nil || ownedCore.process.Pid != pid {
		return 0
	}
	handle, err := windows.OpenProcess(windows.PROCESS_QUERY_LIMITED_INFORMATION, false, uint32(pid))
	if err != nil {
		return 0
	}
	defer windows.CloseHandle(handle)
	var start, exit, kernel, user windows.Filetime
	if err := windows.GetProcessTimes(handle, &start, &exit, &kernel, &user); err != nil {
		return 0
	}
	return filetimeTicks(kernel) + filetimeTicks(user)
}

func systemCPUTicks() (uint64, int) {
	// GetSystemTimes aggregates the current processor group, including kernel idle time.
	count := max(1, int(windows.GetActiveProcessorCount(0)))
	var idle, kernel, user windows.Filetime
	result, _, _ := getSystemTimes.Call(uintptr(unsafe.Pointer(&idle)), uintptr(unsafe.Pointer(&kernel)), uintptr(unsafe.Pointer(&user)))
	if result == 0 {
		return 0, count
	}
	return filetimeTicks(kernel) + filetimeTicks(user), count
}

func filetimeTicks(value windows.Filetime) uint64 {
	return uint64(value.HighDateTime)<<32 | uint64(value.LowDateTime)
}
