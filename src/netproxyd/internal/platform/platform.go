// Package platform 定义宿主目标系统及跨端能力。
package platform

type OS string

const (
	Android OS = "android"
	Windows OS = "windows"
	Linux   OS = "linux"
)

func (p OS) Desktop() bool      { return p == Windows || p == Linux }
func (p OS) AutoRedirect() bool { return p == Android || p == Linux }
