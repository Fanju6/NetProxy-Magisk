package worker

import (
	"context"
	"fmt"
)

func SavedWiFiNetworks(ctx context.Context) ([]string, error) {
	output, err := androidCommand(ctx, "cmd", "wifi", "list-networks")
	if err != nil {
		return nil, fmt.Errorf("读取已保存 Wi-Fi 失败: %w", err)
	}
	return parseSavedWiFiNetworks(output)
}
