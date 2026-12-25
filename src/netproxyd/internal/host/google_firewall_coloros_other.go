//go:build !android || !arm64

package host

func colorOSGoogleMaps(map[uint32]bool, bool) (int, error) {
	return 0, nil
}
