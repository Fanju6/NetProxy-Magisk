//go:build linux && !android

package telemetry

import "testing"

func TestDistribution(t *testing.T) {
	for raw, want := range map[string]string{
		"ID=ubuntu\nVERSION_ID=\"24.04.1\"\nNAME=private": "ubuntu 24.04",
		"ID='debian'\nVERSION_ID=13":                      "debian 13",
		"ID=arch":                                         "arch unknown",
		"ID=private\nVERSION_ID=99":                       "other unknown",
		"ID=fedora\nVERSION_ID=secret":                    "fedora unknown",
	} {
		id, version := distribution(raw)
		if id+" "+version != want {
			t.Errorf("发行版归类错误: %s %s", id, version)
		}
	}
}
