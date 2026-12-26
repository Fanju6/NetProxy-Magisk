package serviceapi

import (
	"context"
	"errors"
	"strings"

	"google.golang.org/protobuf/encoding/protowire"
)

const TailscaleTag = "netproxy-tailscale"

type TailscaleDevice struct {
	Name   string   `json:"name"`
	DNS    string   `json:"dns"`
	OS     string   `json:"os"`
	IPs    []string `json:"ips"`
	Online bool     `json:"online"`
}

type TailscaleStatus struct {
	State   string            `json:"state"`
	AuthURL string            `json:"auth_url,omitempty"`
	KeyAuth bool              `json:"key_auth,omitempty"`
	Network string            `json:"network,omitempty"`
	Self    *TailscaleDevice  `json:"self,omitempty"`
	Peers   []TailscaleDevice `json:"peers"`
}

// 只读取受管端点的首帧，不转发其他端点、用户身份或登录密钥。
func (c *Client) Tailscale(ctx context.Context) (TailscaleStatus, error) {
	data, err := c.doRequest(ctx, "/daemon.StartedService/SubscribeTailscaleStatus", nil, true)
	if err != nil {
		return TailscaleStatus{}, err
	}
	var result TailscaleStatus
	err = eachMessage(data, 1, func(raw []byte) error {
		var status TailscaleStatus
		var tag string
		err := consumeFields(raw, func(n protowire.Number, typ protowire.Type, field []byte) (int, error) {
			switch n {
			case 1, 2, 4, 5:
				v, size, err := consumeString(field, typ)
				switch n {
				case 1:
					tag = v
				case 2:
					status.State = v
				case 4:
					if strings.HasPrefix(v, "https://login.tailscale.com/") {
						status.AuthURL = v
					}
				case 5:
					status.Network = v
				}
				return size, err
			case 10:
				v, size, err := consumeVarint(field, typ)
				status.KeyAuth = v != 0
				return size, err
			case 7, 8:
				v, size, err := consumeBytes(field, typ)
				if err != nil {
					return size, err
				}
				if n == 7 {
					status.Self = new(TailscaleDevice)
					return size, status.Self.decode(v)
				}
				return size, eachMessage(v, 5, func(peer []byte) error {
					var device TailscaleDevice
					if err := device.decode(peer); err != nil {
						return err
					}
					status.Peers = append(status.Peers, device)
					return nil
				})
			}
			return 0, nil
		})
		if tag == TailscaleTag {
			result = status
		}
		return err
	})
	if err == nil && result.State == "" {
		err = errors.New("受管 Tailscale 端点未就绪")
	}
	return result, err
}

func eachMessage(data []byte, number protowire.Number, visit func([]byte) error) error {
	return consumeFields(data, func(n protowire.Number, typ protowire.Type, field []byte) (int, error) {
		if n != number {
			return 0, nil
		}
		value, size, err := consumeBytes(field, typ)
		if err != nil {
			return size, err
		}
		return size, visit(value)
	})
}

func (d *TailscaleDevice) decode(raw []byte) error {
	return consumeFields(raw, func(n protowire.Number, typ protowire.Type, field []byte) (int, error) {
		if n == 5 {
			v, size, err := consumeVarint(field, typ)
			d.Online = v != 0
			return size, err
		}
		if n < 1 || n > 4 {
			return 0, nil
		}
		v, size, err := consumeString(field, typ)
		switch n {
		case 1:
			d.Name = v
		case 2:
			d.DNS = strings.TrimSuffix(v, ".")
		case 3:
			d.OS = v
		case 4:
			d.IPs = append(d.IPs, v)
		}
		return size, err
	})
}

func (c *Client) TailscaleSession(ctx context.Context, login bool) error {
	method := "/daemon.StartedService/TailscaleLogout"
	if login {
		method = "/daemon.StartedService/TailscaleReauthenticate"
	}
	_, err := c.doRequest(ctx, method, appendString(nil, 1, TailscaleTag), false)
	return err
}
