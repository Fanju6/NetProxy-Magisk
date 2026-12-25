package serviceapi

import (
	"bytes"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestConnectionStreamAndClose(t *testing.T) {
	const id = "01234567-89ab-4cde-8abc-0123456789ab"
	process := appendString(appendString(nil, 4, "/bin/example"), 5, "org.example")
	conn := appendString(nil, 1, id)
	conn = appendString(conn, 8, "example.org")
	conn = appendVarint(conn, 12, 1000)
	conn = appendVarint(conn, 16, 10485760)
	conn = appendString(conn, 21, "Proxy")
	conn = appendString(conn, 22, string(process))
	event := appendString(appendString(nil, 2, id), 3, string(conn))
	first := appendVarint(appendString(nil, 1, string(event)), 2, 1)
	delta := appendVarint(appendString(appendVarint(nil, 1, 1), 2, id), 5, 1234)
	closeEvent := appendVarint(appendString(appendVarint(nil, 1, 2), 2, id), 6, 1500)
	update := appendString(appendString(nil, 1, string(delta)), 1, string(closeEvent))
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/daemon.StartedService/SubscribeConnections":
			writeTestFrame(t, w, 0, first)
			writeTestFrame(t, w, 0, update)
		case "/daemon.StartedService/CloseConnection":
			b, _ := io.ReadAll(r.Body)
			if len(b) < 5 || !bytes.Equal(b[5:], appendString(nil, 1, id)) {
				t.Error("连接标识未正确编码")
			}
			writeTestFrame(t, w, 0, nil)
		default:
			t.Error(r.URL.Path)
		}
		writeTestFrame(t, w, 128, []byte("grpc-status: 0\r\n"))
	}))
	defer server.Close()
	client, err := New(server.URL, "")
	if err != nil {
		t.Fatal(err)
	}
	defer client.Close()
	count := 0
	err = client.SubscribeConnections(t.Context(), func(reset bool, events []ConnectionEvent) {
		count++
		if reset {
			c := events[0].Detail
			if count != 1 || c.ID != id || c.Start != 1000 || c.App != "org.example" || c.Domain != "example.org" || c.Up != 10485760 || c.Chain[0] != "Proxy" {
				t.Fatal(c)
			}
		} else if len(events) != 2 || events[0].Down != 1234 || events[1].Kind != 2 || events[1].End != 1500 {
			t.Fatal(events)
		}
	})
	if count != 2 || err != nil {
		t.Fatal(count, err)
	}
	if err := client.CloseConnection(t.Context(), id); err != nil {
		t.Fatal(err)
	}
	if _, _, err := decodeConnections(first[:len(first)-1]); err == nil {
		t.Fatal("接受了不完整的连接帧")
	}
}
