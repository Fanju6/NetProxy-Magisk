//go:build !linux && !android && !windows

package worker

import "context"

func ReadNetworkState(ctx context.Context) (NetworkState, error) {
	return getNetworkStateWith(ctx, readWiFiNetwork, ReadActiveNetworkInterface)
}

func defaultNetworkEventSource(ctx context.Context, _ func()) error {
	<-ctx.Done()
	return nil
}
