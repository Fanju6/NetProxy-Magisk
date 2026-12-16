package contract

import (
	"context"
	"errors"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/inbound"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/module"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/service"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/subscription"
)

type Result struct {
	Schema  int    `json:"schema"`
	OK      bool   `json:"ok"`
	Code    string `json:"code"`
	Message string `json:"message"`
	Data    any    `json:"data"`
}

type Error struct {
	HTTPStatus int
	Code       string
	Message    string
	Data       any
}

func (err *Error) Error() string { return err.Message }

func Success(code, message string, data any) Result {
	return Result{Schema: 1, OK: true, Code: code, Message: message, Data: data}
}

// Failure 优先保留已持久化错误，不能让后续取消覆盖真实的写入结果。
func Failure(ctx context.Context, err error) Result {
	code, message := "api.internal_error", err.Error()
	var data any
	switch {
	default:
		if errors.Is(err, context.DeadlineExceeded) || errors.Is(ctx.Err(), context.DeadlineExceeded) {
			code, message = "api.timeout", "操作超时"
		} else if errors.Is(err, context.Canceled) {
			code, message = "api.canceled", "操作已取消"
		}
	case errors.Is(err, module.ErrConfigConflict):
		code = "config.conflict"
	case errors.Is(err, module.ErrForcedTermination):
		code = "inbound.cleanup_unconfirmed"
	}
	if value, ok := errors.AsType[*Error](err); ok {
		code, message, data = value.Code, value.Message, value.Data
	} else if value, ok := errors.AsType[*inbound.ValidationError](err); ok && len(value.Diagnostics) > 0 {
		code, data = value.Diagnostics[0].Code, map[string]any{"diagnostics": value.Diagnostics}
	} else if value, ok := errors.AsType[*subscription.Error](err); ok {
		code, message, data = value.Code, value.Message, value.Data
	} else if value, ok := errors.AsType[*service.Error](err); ok {
		code, message, data = value.Code, value.Message, value.Data
	}
	return Result{Schema: 1, OK: false, Code: code, Message: message, Data: data}
}
