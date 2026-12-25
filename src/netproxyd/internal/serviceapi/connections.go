package serviceapi

import (
	"context"
	"path/filepath"
	"time"

	"google.golang.org/protobuf/encoding/protowire"
)

type Connection struct {
	ID          string   `json:"id"`
	Network     string   `json:"network"`
	Inbound     string   `json:"inbound"`
	Source      string   `json:"source"`
	Destination string   `json:"destination"`
	Domain      string   `json:"domain"`
	Protocol    string   `json:"protocol"`
	App         string   `json:"app"`
	Rule        string   `json:"rule"`
	Outbound    string   `json:"outbound"`
	Type        string   `json:"outbound_type"`
	Chain       []string `json:"chain"`
	UpRate      int64    `json:"upload_rate"`
	DownRate    int64    `json:"download_rate"`
	Start       int64    `json:"started_at_ms"`
	End         int64    `json:"closed_at_ms"`
	Up          int64    `json:"upload"`
	Down        int64    `json:"download"`
}

type ConnectionEvent struct {
	Kind          uint64
	ID            string
	Detail        *Connection
	Up, Down, End int64
}

type closeConnectionRequest struct{ ID string }

func (c *Client) CloseConnection(ctx context.Context, id string) error {
	return c.invoke(ctx, "/daemon.StartedService/CloseConnection", &closeConnectionRequest{id}, &emptyMessage{})
}

func (c *Client) SubscribeConnections(ctx context.Context, consume func(bool, []ConnectionEvent)) error {
	return c.subscribe(ctx, "/daemon.StartedService/SubscribeConnections", &statusRequest{Interval: int64(time.Second)}, func(b []byte) error {
		reset, events, err := decodeConnections(b)
		if err == nil {
			consume(reset, events)
		}
		return err
	})
}

// 与 started_service.proto 的 ConnectionEvents 对齐，整帧解码成功后再更新计数。
func decodeConnections(b []byte) (bool, []ConnectionEvent, error) {
	var reset bool
	var events []ConnectionEvent
	err := consumeFields(b, func(n protowire.Number, t protowire.Type, v []byte) (int, error) {
		switch n {
		case 1:
			raw, size, err := consumeBytes(v, t)
			if err != nil {
				return 0, err
			}
			var event ConnectionEvent
			if err = event.decode(raw); err != nil {
				return 0, err
			}
			events = append(events, event)
			return size, nil
		case 2:
			value, size, err := consumeVarint(v, t)
			reset = value != 0
			return size, err
		}
		return 0, nil
	})
	return reset, events, err
}

func (e *ConnectionEvent) decode(b []byte) error {
	return consumeFields(b, func(n protowire.Number, t protowire.Type, v []byte) (int, error) {
		switch n {
		case 1, 4, 5, 6:
			value, size, err := consumeVarint(v, t)
			switch n {
			case 1:
				e.Kind = value
			case 4:
				e.Up = int64(value)
			case 5:
				e.Down = int64(value)
			case 6:
				e.End = int64(value)
			}
			return size, err
		case 2:
			id, size, err := consumeString(v, t)
			e.ID = id
			return size, err
		case 3:
			raw, size, err := consumeBytes(v, t)
			if err != nil {
				return 0, err
			}
			e.Detail = new(Connection)
			return size, e.Detail.decode(raw)
		}
		return 0, nil
	})
}

func (c *Connection) decode(b []byte) error {
	return consumeFields(b, func(n protowire.Number, t protowire.Type, v []byte) (int, error) {
		switch n {
		case 12, 13, 16, 17:
			value, size, err := consumeVarint(v, t)
			switch n {
			case 12:
				c.Start = int64(value)
			case 13:
				c.End = int64(value)
			case 16:
				c.Up = int64(value)
			case 17:
				c.Down = int64(value)
			}
			return size, err
		case 22:
			raw, size, err := consumeBytes(v, t)
			if err != nil {
				return 0, err
			}
			var path string
			err = consumeFields(raw, func(field protowire.Number, kind protowire.Type, data []byte) (int, error) {
				if field != 4 && field != 5 {
					return 0, nil
				}
				value, k, err := consumeString(data, kind)
				if field == 4 {
					path = value
				} else if c.App == "" {
					c.App = value
				}
				return k, err
			})
			if c.App == "" && path != "" {
				c.App = filepath.Base(path)
			}
			return size, err
		case 1, 2, 3, 5, 6, 7, 8, 9, 18, 19, 20, 21:
			value, size, err := consumeString(v, t)
			switch n {
			case 1:
				c.ID = value
			case 2:
				c.Inbound = value
			case 3:
				if c.Inbound == "" {
					c.Inbound = value
				}
			case 5:
				c.Network = value
			case 6:
				c.Source = value
			case 7:
				c.Destination = value
			case 8:
				c.Domain = value
			case 9:
				c.Protocol = value
			case 18:
				c.Rule = value
			case 19:
				c.Outbound = value
			case 20:
				c.Type = value
			case 21:
				c.Chain = append(c.Chain, value)
			}
			return size, err
		}
		return 0, nil
	})
}
