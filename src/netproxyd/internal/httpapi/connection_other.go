//go:build !windows

package httpapi

import "github.com/Fanju6/NetProxy-Magisk/src/netproxyd/internal/provider"

func publishConnection(path string, content []byte) error {
	return provider.WriteAtomic(path, content, 0640)
}
