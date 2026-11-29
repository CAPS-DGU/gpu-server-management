// Command tfx-fakecentral is a development stand-in for the EC2 backend.
// It implements the runner sync endpoint, queues commands posted to an admin
// endpoint, and keeps the latest snapshot, results and events per node.
//
//	tfx-fakecentral -listen 127.0.0.1:8443 -token-file token -tls-dir ./tls
//	curl --cacert tls/ca.pem -H "Authorization: Bearer $(cat token)" \
//	     -d @create.json https://127.0.0.1:8443/admin/nodes/gpu1/commands
//	curl --cacert tls/ca.pem -H "Authorization: Bearer $(cat token)" \
//	     https://127.0.0.1:8443/admin/nodes/gpu1
//
// Not for production: no persistence, one shared token.
package main

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/subtle"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/json"
	"encoding/pem"
	"flag"
	"log"
	"math/big"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
)

type nodeState struct {
	Queue    []api.Command         `json:"queue"`
	Snapshot *api.Snapshot         `json:"snapshot,omitempty"`
	LastSync time.Time             `json:"last_sync"`
	Results  map[string]api.Result `json:"results"`
	Events   []api.Event           `json:"events"`
	seenEv   map[string]bool
}

type server struct {
	mu    sync.Mutex
	token string
	nodes map[string]*nodeState
}

func (s *server) node(id string) *nodeState {
	n, ok := s.nodes[id]
	if !ok {
		n = &nodeState{Results: map[string]api.Result{}, seenEv: map[string]bool{}}
		s.nodes[id] = n
	}
	return n
}

func (s *server) auth(w http.ResponseWriter, r *http.Request) bool {
	got := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
	if subtle.ConstantTimeCompare([]byte(got), []byte(s.token)) != 1 {
		http.Error(w, "unauthorized", http.StatusUnauthorized)
		return false
	}
	return true
}

// POST /api/runner/v1/nodes/{id}/sync
func (s *server) sync(w http.ResponseWriter, r *http.Request) {
	if !s.auth(w, r) {
		return
	}
	var req api.SyncRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	id := r.PathValue("id")
	if req.NodeID != id {
		http.Error(w, "node_id mismatch", http.StatusBadRequest)
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	n := s.node(id)
	n.Snapshot = &req.Snapshot
	n.LastSync = time.Now()
	resp := api.SyncResponse{Commands: n.Queue}
	n.Queue = nil
	for _, res := range req.Results {
		if _, dup := n.Results[res.ID]; !dup {
			log.Printf("%s result %s %s %s %s", id, res.RequestID, res.Phase, res.Reason, res.Detail)
		}
		n.Results[res.ID] = res
		resp.AckResults = append(resp.AckResults, res.ID)
	}
	for _, e := range req.Events {
		if !n.seenEv[e.ID] {
			n.seenEv[e.ID] = true
			n.Events = append(n.Events, e)
			log.Printf("%s event %s %s %s", id, e.Kind, e.SessionID, e.Message)
		}
		resp.AckEvents = append(resp.AckEvents, e.ID)
	}
	for _, c := range resp.Commands {
		log.Printf("%s -> command %s %s", id, c.RequestID, c.Type)
	}
	writeJSON(w, resp)
}

// POST /admin/nodes/{id}/commands  (one command or a list)
func (s *server) enqueue(w http.ResponseWriter, r *http.Request) {
	if !s.auth(w, r) {
		return
	}
	var raw json.RawMessage
	if err := json.NewDecoder(r.Body).Decode(&raw); err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	var cmds []api.Command
	if strings.HasPrefix(strings.TrimSpace(string(raw)), "[") {
		if err := json.Unmarshal(raw, &cmds); err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
	} else {
		var c api.Command
		if err := json.Unmarshal(raw, &c); err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		cmds = []api.Command{c}
	}
	s.mu.Lock()
	n := s.node(r.PathValue("id"))
	n.Queue = append(n.Queue, cmds...)
	s.mu.Unlock()
	writeJSON(w, map[string]int{"queued": len(cmds)})
}

// GET /admin/nodes/{id}
func (s *server) show(w http.ResponseWriter, r *http.Request) {
	if !s.auth(w, r) {
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	writeJSON(w, s.node(r.PathValue("id")))
}

func writeJSON(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json")
	enc := json.NewEncoder(w)
	enc.SetIndent("", "  ")
	_ = enc.Encode(v)
}

// selfSigned writes ca.pem/key.pem for the given hosts if missing.
func selfSigned(dir string, hosts []string) (string, string, error) {
	cert, key := filepath.Join(dir, "ca.pem"), filepath.Join(dir, "key.pem")
	if _, err := os.Stat(cert); err == nil {
		return cert, key, nil
	}
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return "", "", err
	}
	pk, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		return "", "", err
	}
	tmpl := &x509.Certificate{
		SerialNumber:          big.NewInt(time.Now().UnixNano()),
		Subject:               pkix.Name{CommonName: "tfx-fakecentral"},
		NotBefore:             time.Now().Add(-time.Hour),
		NotAfter:              time.Now().Add(365 * 24 * time.Hour),
		KeyUsage:              x509.KeyUsageDigitalSignature | x509.KeyUsageCertSign,
		ExtKeyUsage:           []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth},
		BasicConstraintsValid: true,
		IsCA:                  true,
	}
	for _, h := range hosts {
		if ip := net.ParseIP(h); ip != nil {
			tmpl.IPAddresses = append(tmpl.IPAddresses, ip)
		} else {
			tmpl.DNSNames = append(tmpl.DNSNames, h)
		}
	}
	der, err := x509.CreateCertificate(rand.Reader, tmpl, tmpl, &pk.PublicKey, pk)
	if err != nil {
		return "", "", err
	}
	kb, err := x509.MarshalECPrivateKey(pk)
	if err != nil {
		return "", "", err
	}
	if err := os.WriteFile(cert, pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: der}), 0o644); err != nil {
		return "", "", err
	}
	return cert, key, os.WriteFile(key, pem.EncodeToMemory(&pem.Block{Type: "EC PRIVATE KEY", Bytes: kb}), 0o600)
}

func main() {
	listen := flag.String("listen", "127.0.0.1:8443", "listen address")
	tokenFile := flag.String("token-file", "token", "shared bearer token file")
	tlsDir := flag.String("tls-dir", "tls", "directory for the self-signed certificate")
	hosts := flag.String("hosts", "127.0.0.1,localhost", "certificate hosts")
	flag.Parse()
	tb, err := os.ReadFile(*tokenFile)
	if err != nil {
		log.Fatal(err)
	}
	s := &server{token: strings.TrimSpace(string(tb)), nodes: map[string]*nodeState{}}
	cert, key, err := selfSigned(*tlsDir, strings.Split(*hosts, ","))
	if err != nil {
		log.Fatal(err)
	}
	mux := http.NewServeMux()
	mux.HandleFunc("POST /api/runner/v1/nodes/{id}/sync", s.sync)
	mux.HandleFunc("POST /admin/nodes/{id}/commands", s.enqueue)
	mux.HandleFunc("GET /admin/nodes/{id}", s.show)
	log.Printf("listening on https://%s (CA %s)", *listen, cert)
	log.Fatal(http.ListenAndServeTLS(*listen, cert, key, mux))
}
