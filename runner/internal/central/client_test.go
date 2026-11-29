package central

import (
	"context"
	"encoding/json"
	"encoding/pem"
	"errors"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
)

func TestSyncOverTLS(t *testing.T) {
	srv := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/base/api/runner/v1/nodes/gpu1/sync" {
			http.Error(w, "path "+r.URL.Path, 404)
			return
		}
		if r.Header.Get("Authorization") != "Bearer s3cret" {
			w.WriteHeader(401)
			return
		}
		var req api.SyncRequest
		_ = json.NewDecoder(r.Body).Decode(&req)
		_ = json.NewEncoder(w).Encode(api.SyncResponse{
			AckResults: []string{req.Results[0].ID},
			Commands:   []api.Command{{RequestID: "r2", Type: api.CmdStop, Stop: &api.StopSpec{SessionID: "s1"}}},
		})
	}))
	defer srv.Close()

	dir := t.TempDir()
	ca := filepath.Join(dir, "ca.pem")
	_ = os.WriteFile(ca, pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: srv.Certificate().Raw}), 0o644)
	tok := filepath.Join(dir, "token")
	_ = os.WriteFile(tok, []byte("s3cret\n"), 0o600)

	c, err := New(config.Central{URL: srv.URL + "/base", TokenFile: tok, CAFile: ca, Timeout: config.Duration{Duration: 5 * time.Second}}, "gpu1")
	if err != nil {
		t.Fatal(err)
	}
	resp, err := c.Sync(context.Background(), &api.SyncRequest{NodeID: "gpu1", Results: []api.Result{{ID: "r1:ready"}}})
	if err != nil {
		t.Fatal(err)
	}
	if len(resp.AckResults) != 1 || resp.Commands[0].Stop.SessionID != "s1" {
		t.Errorf("%+v", resp)
	}

	_ = os.WriteFile(tok, []byte("wrong"), 0o600)
	if _, err := c.Sync(context.Background(), &api.SyncRequest{NodeID: "gpu1", Results: []api.Result{{ID: "x"}}}); !errors.Is(err, ErrUnauthorized) {
		t.Errorf("want ErrUnauthorized, got %v", err)
	}

	noCA, _ := New(config.Central{URL: srv.URL, TokenFile: tok, Timeout: config.Duration{Duration: 5 * time.Second}}, "gpu1")
	if _, err := noCA.Sync(context.Background(), &api.SyncRequest{}); err == nil {
		t.Error("untrusted certificate accepted")
	}
}
