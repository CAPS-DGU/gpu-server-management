package dockerapi

import (
	"context"
	"encoding/binary"
	"encoding/json"
	"errors"
	"net"
	"net/http"
	"path/filepath"
	"testing"
)

func frame(stream byte, s string) []byte {
	h := make([]byte, 8)
	h[0] = stream
	binary.BigEndian.PutUint32(h[4:], uint32(len(s)))
	return append(h, s...)
}

func TestDemux(t *testing.T) {
	b := append(frame(1, "hello\n"), frame(2, "CUDA out of memory\n")...)
	if got := Demux(b); got != "hello\nCUDA out of memory\n" {
		t.Errorf("got %q", got)
	}
	if got := Demux([]byte("plain tty output")); got != "plain tty output" {
		t.Errorf("tty passthrough: %q", got)
	}
}

// A fake daemon on a unix socket checks the request shapes the runner relies on.
func TestClientAgainstFakeDaemon(t *testing.T) {
	sock := filepath.Join(t.TempDir(), "d.sock")
	l, err := net.Listen("unix", sock)
	if err != nil {
		t.Fatal(err)
	}
	var created CreateBody
	mux := http.NewServeMux()
	mux.HandleFunc("GET /containers/json", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("all") != "1" || r.URL.Query().Get("filters") != `{"label":["tfx.job"]}` {
			http.Error(w, "bad query "+r.URL.RawQuery, 400)
			return
		}
		_ = json.NewEncoder(w).Encode([]ContainerSummary{{ID: "abc", State: "running"}})
	})
	mux.HandleFunc("POST /containers/create", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("name") != "tfx-s1" {
			http.Error(w, "name", 400)
			return
		}
		_ = json.NewDecoder(r.Body).Decode(&created)
		_ = json.NewEncoder(w).Encode(map[string]any{"Id": "abc"})
	})
	mux.HandleFunc("GET /containers/{id}/json", func(w http.ResponseWriter, r *http.Request) {
		if r.PathValue("id") != "abc" {
			w.WriteHeader(404)
			_, _ = w.Write([]byte(`{"message":"No such container"}`))
			return
		}
		_, _ = w.Write([]byte(`{"Id":"abc","State":{"Running":true,"Pid":42},"Config":{"Labels":{"tfx.job":"s1"}}}`))
	})
	mux.HandleFunc("DELETE /containers/{id}", func(w http.ResponseWriter, r *http.Request) { w.WriteHeader(404) })
	mux.HandleFunc("POST /images/create", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("fromImage") != "ghcr.io/x/y" || r.URL.Query().Get("tag") != "sha256:00" {
			http.Error(w, "bad pull "+r.URL.RawQuery, 400)
			return
		}
		_, _ = w.Write([]byte("{\"status\":\"Pulling\"}\n{\"error\":\"manifest unknown\"}\n"))
	})
	srv := &http.Server{Handler: mux}
	go srv.Serve(l)
	defer srv.Close()

	c := New(sock)
	ctx := context.Background()
	list, err := c.ListByLabel(ctx, "tfx.job")
	if err != nil || len(list) != 1 {
		t.Fatalf("list %v %v", list, err)
	}
	id, err := c.Create(ctx, "tfx-s1", &CreateBody{Image: "img", HostConfig: HostConfig{CapDrop: []string{"ALL"}}})
	if err != nil || id != "abc" || created.HostConfig.CapDrop[0] != "ALL" {
		t.Fatalf("create %q %v %+v", id, err, created)
	}
	ins, err := c.Inspect(ctx, "abc")
	if err != nil || ins.State.Pid != 42 || ins.Config.Labels["tfx.job"] != "s1" {
		t.Fatalf("inspect %+v %v", ins, err)
	}
	if _, err := c.Inspect(ctx, "nope"); !errors.Is(err, ErrNotFound) {
		t.Errorf("want ErrNotFound, got %v", err)
	}
	if err := c.Remove(ctx, "gone"); err != nil {
		t.Errorf("remove of missing container should succeed: %v", err)
	}
	if err := c.Pull(ctx, "ghcr.io/x/y@sha256:00"); err == nil {
		t.Error("pull stream error not reported")
	}
}
