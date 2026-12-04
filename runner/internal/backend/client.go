package backend

import (
	"bytes"
	"context"
	"crypto/tls"
	"crypto/x509"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/atomicfile"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
)

// ErrNoNodeToken means the node has no per-node token and connect did not
// issue one (an admin has to revoke the old token in the admin console).
var ErrNoNodeToken = errors.New("backend: no node token (ask an admin to reset this node's token, then the next connect issues a new one)")

// Client calls the backend Runner API. It is safe for concurrent use.
type Client struct {
	hc        *http.Client
	base      *url.URL
	regFile   string
	tokenFile string
	version   string

	mu    sync.Mutex
	token string
}

func NewClient(c config.Central, stateDir, version string) (*Client, error) {
	tr := http.DefaultTransport.(*http.Transport).Clone()
	tr.TLSClientConfig = &tls.Config{MinVersion: tls.VersionTLS12}
	if c.CAFile != "" {
		pem, err := os.ReadFile(c.CAFile)
		if err != nil {
			return nil, err
		}
		pool := x509.NewCertPool()
		if !pool.AppendCertsFromPEM(pem) {
			return nil, fmt.Errorf("%s: no certificates", c.CAFile)
		}
		tr.TLSClientConfig.RootCAs = pool
	}
	base, err := url.Parse(strings.TrimRight(c.URL, "/") + "/")
	if err != nil {
		return nil, err
	}
	tokenFile := c.NodeTokenFile
	if tokenFile == "" {
		tokenFile = filepath.Join(stateDir, "node_token")
	}
	cl := &Client{
		hc:        &http.Client{Transport: tr, Timeout: c.Timeout.Duration},
		base:      base,
		regFile:   c.TokenFile,
		tokenFile: tokenFile,
		version:   version,
	}
	if b, err := os.ReadFile(tokenFile); err == nil {
		cl.token = strings.TrimSpace(string(b))
	}
	return cl, nil
}

// HasNodeToken reports whether a per-node token is loaded.
func (c *Client) HasNodeToken() bool {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.token != ""
}

// ForgetNodeToken drops a token the backend no longer accepts, so the next
// connect may receive a new one.
func (c *Client) ForgetNodeToken() {
	c.mu.Lock()
	c.token = ""
	c.mu.Unlock()
	_ = os.Remove(c.tokenFile)
}

func (c *Client) saveNodeToken(tok string) error {
	if err := os.MkdirAll(filepath.Dir(c.tokenFile), 0o700); err != nil {
		return err
	}
	if err := atomicfile.Write(c.tokenFile, []byte(tok+"\n"), 0o600); err != nil {
		return err
	}
	c.mu.Lock()
	c.token = tok
	c.mu.Unlock()
	return nil
}

func (c *Client) registrationToken() (string, error) {
	b, err := os.ReadFile(c.regFile)
	if err != nil {
		return "", err
	}
	t := strings.TrimSpace(string(b))
	if t == "" {
		return "", fmt.Errorf("%s is empty", c.regFile)
	}
	return t, nil
}

// Connect reports the node with the registration token. A node token in the
// reply is stored.
func (c *Client) Connect(ctx context.Context, r ConnectReport) (*ConnectReply, error) {
	tok, err := c.registrationToken()
	if err != nil {
		return nil, err
	}
	var out ConnectReply
	if err := c.do(ctx, http.MethodPost, "internal/runner/nodes/connect", tok, r, &out); err != nil {
		return nil, err
	}
	if out.NodeToken != "" {
		if err := c.saveNodeToken(out.NodeToken); err != nil {
			return nil, fmt.Errorf("store node token: %w", err)
		}
	}
	return &out, nil
}

func (c *Client) nodeToken() (string, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.token == "" {
		return "", ErrNoNodeToken
	}
	return c.token, nil
}

func (c *Client) Sync(ctx context.Context) (*SyncResponse, error) {
	tok, err := c.nodeToken()
	if err != nil {
		return nil, err
	}
	var out SyncResponse
	if err := c.do(ctx, http.MethodGet, "internal/runner/sync", tok, nil, &out); err != nil {
		return nil, err
	}
	return &out, nil
}

func (c *Client) Heartbeat(ctx context.Context, r HeartbeatReport) error {
	tok, err := c.nodeToken()
	if err != nil {
		return err
	}
	return c.do(ctx, http.MethodPost, "internal/runner/heartbeat", tok, r, nil)
}

func (c *Client) Calibration(ctx context.Context, nodeID int64, r CalibrationReport) (*NodeReply, error) {
	tok, err := c.nodeToken()
	if err != nil {
		return nil, err
	}
	var out NodeReply
	path := "internal/runner/nodes/" + strconv.FormatInt(nodeID, 10) + "/calibration"
	if err := c.do(ctx, http.MethodPost, path, tok, r, &out); err != nil {
		return nil, err
	}
	return &out, nil
}

// Update asks for permission to update the node or reports how it ended.
func (c *Client) Update(ctx context.Context, nodeID int64, r UpdateReport) (*UpdateReply, error) {
	tok, err := c.nodeToken()
	if err != nil {
		return nil, err
	}
	var out UpdateReply
	path := "internal/runner/nodes/" + strconv.FormatInt(nodeID, 10) + "/update"
	if err := c.do(ctx, http.MethodPost, path, tok, r, &out); err != nil {
		return nil, err
	}
	return &out, nil
}

// HomeDeleted reports that a NAS home image was deleted.
func (c *Client) HomeDeleted(ctx context.Context, name string) error {
	tok, err := c.nodeToken()
	if err != nil {
		return err
	}
	return c.do(ctx, http.MethodPost, "internal/runner/homes/"+url.PathEscape(name)+"/deleted", tok, nil, nil)
}

func (c *Client) Status(ctx context.Context, instanceID int64, r StatusReport) (*StatusReply, error) {
	tok, err := c.nodeToken()
	if err != nil {
		return nil, err
	}
	var out StatusReply
	path := "internal/runner/instances/" + strconv.FormatInt(instanceID, 10) + "/status"
	if err := c.do(ctx, http.MethodPost, path, tok, r, &out); err != nil {
		return nil, err
	}
	return &out, nil
}

func (c *Client) do(ctx context.Context, method, path, token string, body, out any) error {
	u := c.base.ResolveReference(&url.URL{Path: path})
	var rd io.Reader
	if body != nil {
		b, err := json.Marshal(body)
		if err != nil {
			return err
		}
		rd = bytes.NewReader(b)
	}
	req, err := http.NewRequestWithContext(ctx, method, u.String(), rd)
	if err != nil {
		return err
	}
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	req.Header.Set("Accept", "application/json")
	req.Header.Set("Authorization", "Bearer "+token)
	req.Header.Set("User-Agent", "tfx-runner/"+c.version)
	resp, err := c.hc.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode/100 != 2 {
		e := &APIError{Status: resp.StatusCode}
		b, _ := io.ReadAll(io.LimitReader(resp.Body, 8<<10))
		if json.Unmarshal(b, e) != nil || e.Message == "" {
			e.Message = fmt.Sprintf("%s %s: %s %s", method, path, resp.Status, strings.TrimSpace(string(b)))
		}
		return e
	}
	if out == nil || resp.StatusCode == http.StatusNoContent {
		return nil
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 16<<20)).Decode(out); err != nil {
		return fmt.Errorf("%s %s: decode: %w", method, path, err)
	}
	return nil
}

// IsUnauthorized reports a 401 from the backend.
func IsUnauthorized(err error) bool {
	var e *APIError
	return errors.As(err, &e) && e.Status == http.StatusUnauthorized
}

// IsConflict reports a 409 from the backend.
func IsConflict(err error) bool {
	var e *APIError
	return errors.As(err, &e) && e.Status == http.StatusConflict
}
