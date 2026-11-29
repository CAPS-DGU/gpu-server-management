// Package central is the runner's HTTPS client for the EC2 backend.
package central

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
	"strings"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
)

type Syncer interface {
	Sync(ctx context.Context, req *api.SyncRequest) (*api.SyncResponse, error)
}

type Client struct {
	hc        *http.Client
	endpoint  string
	tokenFile string
}

var ErrUnauthorized = errors.New("central: unauthorized (check node token)")

func New(c config.Central, nodeID string) (*Client, error) {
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
	ep, err := url.JoinPath(c.URL, "api/runner/v1/nodes", nodeID, "sync")
	if err != nil {
		return nil, err
	}
	return &Client{
		hc:        &http.Client{Transport: tr, Timeout: c.Timeout.Duration},
		endpoint:  ep,
		tokenFile: c.TokenFile,
	}, nil
}

func (c *Client) token() (string, error) {
	b, err := os.ReadFile(c.tokenFile)
	if err != nil {
		return "", err
	}
	t := strings.TrimSpace(string(b))
	if t == "" {
		return "", fmt.Errorf("%s is empty", c.tokenFile)
	}
	return t, nil
}

func (c *Client) Sync(ctx context.Context, req *api.SyncRequest) (*api.SyncResponse, error) {
	tok, err := c.token()
	if err != nil {
		return nil, err
	}
	body, err := json.Marshal(req)
	if err != nil {
		return nil, err
	}
	hr, err := http.NewRequestWithContext(ctx, http.MethodPost, c.endpoint, bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	hr.Header.Set("Content-Type", "application/json")
	hr.Header.Set("Authorization", "Bearer "+tok)
	hr.Header.Set("User-Agent", "tfx-runner/"+req.RunnerVersion)
	start := time.Now()
	resp, err := c.hc.Do(hr)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode == http.StatusUnauthorized || resp.StatusCode == http.StatusForbidden {
		return nil, ErrUnauthorized
	}
	if resp.StatusCode/100 != 2 {
		b, _ := io.ReadAll(io.LimitReader(resp.Body, 2048))
		return nil, fmt.Errorf("central: %s after %v: %s", resp.Status, time.Since(start).Round(time.Millisecond), strings.TrimSpace(string(b)))
	}
	var out api.SyncResponse
	if err := json.NewDecoder(io.LimitReader(resp.Body, 8<<20)).Decode(&out); err != nil {
		return nil, fmt.Errorf("central: decode: %w", err)
	}
	return &out, nil
}
