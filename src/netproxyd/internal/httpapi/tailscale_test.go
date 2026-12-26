package httpapi

import (
	"bytes"
	"context"
	"encoding/binary"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
	"google.golang.org/protobuf/encoding/protowire"
)

func TestPublicTailscale(t *testing.T) {
	s := resourceFixture(t)
	defer s.activity.Close()
	const path = "/api/v1/tailscale"
	if w, result := resourceRequest(t, s, "GET", path, ""); w.Code != 502 || result.Code != "tailscale.unavailable" {
		t.Fatal(w.Code, result)
	}
	if w, _ := resourceRequest(t, s, "POST", path+"/session", `{"tag":"other"}`); w.Code != 400 {
		t.Fatal(w.Code)
	}
	for _, body := range []string{`{"auth_key":""}`, `{"auth_key":"invalid"}`, `{"auth_key":"tskey-auth-secret extra"}`} {
		w, _ := resourceRequest(t, s, "POST", path+"/session", body)
		if w.Code != 400 || bytes.Contains(w.Body.Bytes(), []byte("tskey-")) {
			t.Fatal("应拒绝无效密钥，不能回显原始值")
		}
	}
	if w, _ := resourceRequest(t, s, "DELETE", path+"/session", `{"auth_key":"tskey-auth-fixture"}`); w.Code != 400 {
		t.Fatal(w.Code)
	}
	field := func(n protowire.Number, data string) string {
		return string(protowire.AppendString(protowire.AppendTag(nil, n, protowire.BytesType), data))
	}
	tag := field(1, serviceapi.TailscaleTag)
	peer := field(1, "desk") + field(2, "desk.example.ts.net.") + field(3, "linux") +
		field(4, "100.64.0.2") + field(4, "fd7a:115c:a1e0::2") + "\x28\x01"
	group := field(2, "private@example.org") + field(5, peer)
	update := field(1, tag+field(2, "Running")+field(4, "https://login.tailscale.com.invalid/")+field(5, "example.org")+
		field(7, field(1, "phone"))+field(8, group)+field(8, field(5, field(1, "offline")))+"\x50\x01") +
		field(1, field(1, "other")+field(2, "NeedsLogin")+field(4, "https://login.tailscale.com/a/example"))
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, err := io.ReadAll(r.Body)
		if err != nil || len(body) < 5 {
			t.Error("无效请求帧")
			return
		}
		var reply string
		switch r.URL.Path {
		case "/daemon.StartedService/SubscribeTailscaleStatus":
			reply = update
		case "/daemon.StartedService/TailscaleLogout", "/daemon.StartedService/TailscaleReauthenticate":
			if !bytes.Equal(body[5:], []byte(tag)) {
				t.Error("端点不匹配")
			}
		default:
			t.Error(r.URL.Path)
		}
		w.Header().Set("grpc-status", "0")
		_, _ = w.Write(append(binary.BigEndian.AppendUint32([]byte{0}, uint32(len(reply))), reply...))
	}))
	defer server.Close()
	s.activity.Connect = func(context.Context) (*serviceapi.Client, error) { return serviceapi.New(server.URL, "") }
	var result serviceapi.TailscaleStatus
	resourceAssertSuccess(t, s, "GET", path, "", "tailscale.status", &result)
	if result.State != "Running" || !result.KeyAuth || result.AuthURL != "" || result.Self == nil || result.Self.Name != "phone" ||
		len(result.Peers) != 2 || !result.Peers[0].Online || len(result.Peers[0].IPs) != 2 || result.Peers[0].DNS != "desk.example.ts.net" {
		t.Fatal(result)
	}
	resourceAssertSuccess(t, s, "POST", path+"/session", "{}", "tailscale.session", nil)
	resourceAssertSuccess(t, s, "DELETE", path+"/session", "", "tailscale.session", nil)
}
