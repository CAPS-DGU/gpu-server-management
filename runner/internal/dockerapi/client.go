// Package dockerapi is a minimal Docker Engine API client over the unix
// socket. Only the calls the runner needs are implemented; this avoids the
// Docker SDK's large dependency tree in a binary installed on other labs'
// machines.
package dockerapi

import (
	"bufio"
	"bytes"
	"context"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"strings"
	"time"
)

var ErrNotFound = errors.New("not found")

type Client struct {
	hc   *http.Client
	base string
}

func New(socket string) *Client {
	tr := &http.Transport{
		DialContext: func(ctx context.Context, _, _ string) (net.Conn, error) {
			var d net.Dialer
			return d.DialContext(ctx, "unix", socket)
		},
		MaxIdleConns:    4,
		IdleConnTimeout: 30 * time.Second,
	}
	return &Client{hc: &http.Client{Transport: tr}, base: "http://docker"}
}

type apiError struct {
	Status  int
	Message string `json:"message"`
}

func (e *apiError) Error() string { return fmt.Sprintf("docker: %d %s", e.Status, e.Message) }

func (c *Client) do(ctx context.Context, method, path string, q url.Values, body any, out any) error {
	var rd io.Reader
	if body != nil {
		b, err := json.Marshal(body)
		if err != nil {
			return err
		}
		rd = bytes.NewReader(b)
	}
	u := c.base + path
	if len(q) > 0 {
		u += "?" + q.Encode()
	}
	req, err := http.NewRequestWithContext(ctx, method, u, rd)
	if err != nil {
		return err
	}
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	resp, err := c.hc.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode == http.StatusNotFound {
		b, _ := io.ReadAll(io.LimitReader(resp.Body, 4096))
		return fmt.Errorf("%w: %s", ErrNotFound, strings.TrimSpace(string(b)))
	}
	if resp.StatusCode >= 400 {
		e := &apiError{Status: resp.StatusCode}
		b, _ := io.ReadAll(io.LimitReader(resp.Body, 1<<16))
		if json.Unmarshal(b, e) != nil || e.Message == "" {
			e.Message = strings.TrimSpace(string(b))
		}
		return e
	}
	if out == nil {
		_, _ = io.Copy(io.Discard, resp.Body)
		return nil
	}
	if w, ok := out.(io.Writer); ok {
		_, err = io.Copy(w, resp.Body)
		return err
	}
	return json.NewDecoder(resp.Body).Decode(out)
}

func (c *Client) Ping(ctx context.Context) error {
	return c.do(ctx, http.MethodGet, "/_ping", nil, nil, nil)
}

// ListByLabel lists all containers (running or not) carrying label.
func (c *Client) ListByLabel(ctx context.Context, label string) ([]ContainerSummary, error) {
	f, _ := json.Marshal(map[string][]string{"label": {label}})
	q := url.Values{"all": {"1"}, "filters": {string(f)}}
	var out []ContainerSummary
	return out, c.do(ctx, http.MethodGet, "/containers/json", q, nil, &out)
}

func (c *Client) Inspect(ctx context.Context, id string) (*ContainerJSON, error) {
	var out ContainerJSON
	if err := c.do(ctx, http.MethodGet, "/containers/"+url.PathEscape(id)+"/json", nil, nil, &out); err != nil {
		return nil, err
	}
	return &out, nil
}

func (c *Client) Create(ctx context.Context, name string, body *CreateBody) (string, error) {
	var out struct {
		ID       string   `json:"Id"`
		Warnings []string `json:"Warnings"`
	}
	err := c.do(ctx, http.MethodPost, "/containers/create", url.Values{"name": {name}}, body, &out)
	return out.ID, err
}

func (c *Client) Start(ctx context.Context, id string) error {
	return c.do(ctx, http.MethodPost, "/containers/"+url.PathEscape(id)+"/start", nil, nil, nil)
}

func (c *Client) Stop(ctx context.Context, id string, timeout time.Duration) error {
	q := url.Values{"t": {fmt.Sprint(int(timeout.Seconds()))}}
	err := c.do(ctx, http.MethodPost, "/containers/"+url.PathEscape(id)+"/stop", q, nil, nil)
	if errors.Is(err, ErrNotFound) {
		return nil
	}
	return err
}

// Kill sends SIGKILL; used when waiting for a graceful stop would let a
// process keep memory it should not hold.
func (c *Client) Kill(ctx context.Context, id string) error {
	err := c.do(ctx, http.MethodPost, "/containers/"+url.PathEscape(id)+"/kill", url.Values{"signal": {"KILL"}}, nil, nil)
	if errors.Is(err, ErrNotFound) {
		return nil
	}
	var ae *apiError
	if errors.As(err, &ae) && ae.Status == http.StatusConflict { // not running
		return nil
	}
	return err
}

func (c *Client) Remove(ctx context.Context, id string) error {
	err := c.do(ctx, http.MethodDelete, "/containers/"+url.PathEscape(id), url.Values{"force": {"1"}}, nil, nil)
	if errors.Is(err, ErrNotFound) {
		return nil
	}
	return err
}

func (c *Client) RemoveVolume(ctx context.Context, name string) error {
	err := c.do(ctx, http.MethodDelete, "/volumes/"+url.PathEscape(name), url.Values{"force": {"1"}}, nil, nil)
	if errors.Is(err, ErrNotFound) {
		return nil
	}
	return err
}

func (c *Client) ImagePresent(ctx context.Context, ref string) (bool, error) {
	err := c.do(ctx, http.MethodGet, "/images/"+ref+"/json", nil, nil, nil)
	if errors.Is(err, ErrNotFound) {
		return false, nil
	}
	return err == nil, err
}

// ImageLabels returns the labels of a local image.
func (c *Client) ImageLabels(ctx context.Context, ref string) (map[string]string, error) {
	var out struct {
		Config struct {
			Labels map[string]string `json:"Labels"`
		} `json:"Config"`
	}
	if err := c.do(ctx, http.MethodGet, "/images/"+ref+"/json", nil, nil, &out); err != nil {
		return nil, err
	}
	return out.Config.Labels, nil
}

// ImageID returns the ID of a local image.
func (c *Client) ImageID(ctx context.Context, ref string) (string, error) {
	var out struct {
		ID string `json:"Id"`
	}
	err := c.do(ctx, http.MethodGet, "/images/"+ref+"/json", nil, nil, &out)
	return out.ID, err
}

// Changes lists what a container added, modified and deleted in its file
// system, relative to its image (docker diff). It works on a stopped
// container.
func (c *Client) Changes(ctx context.Context, id string) ([]Change, error) {
	var out []Change
	err := c.do(ctx, http.MethodGet, "/containers/"+url.PathEscape(id)+"/changes", nil, nil, &out)
	return out, err
}

// Export writes the container's whole file system to w as a tar stream.
func (c *Client) Export(ctx context.Context, id string, w io.Writer) error {
	return c.do(ctx, http.MethodGet, "/containers/"+url.PathEscape(id)+"/export", nil, nil, w)
}

// GetArchive writes a tar of one path of the container to w: a file or
// link as one entry, a directory with everything below it. Names are
// relative to the parent of path. It works on a stopped container.
func (c *Client) GetArchive(ctx context.Context, id, path string, w io.Writer) error {
	return c.do(ctx, http.MethodGet, "/containers/"+url.PathEscape(id)+"/archive", url.Values{"path": {path}}, nil, w)
}

// PutArchive extracts a tar stream (plain or gzip) into the container at
// path, keeping the owners and modes of the archive. It works on a
// container that is created but not started.
func (c *Client) PutArchive(ctx context.Context, id, path string, tar io.Reader) error {
	u := c.base + "/containers/" + url.PathEscape(id) + "/archive?" + url.Values{"path": {path}}.Encode()
	req, err := http.NewRequestWithContext(ctx, http.MethodPut, u, tar)
	if err != nil {
		return err
	}
	req.Header.Set("Content-Type", "application/x-tar")
	resp, err := c.hc.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode >= 400 {
		e := &apiError{Status: resp.StatusCode}
		b, _ := io.ReadAll(io.LimitReader(resp.Body, 1<<16))
		if json.Unmarshal(b, e) != nil || e.Message == "" {
			e.Message = strings.TrimSpace(string(b))
		}
		return e
	}
	_, _ = io.Copy(io.Discard, resp.Body)
	return nil
}

// Exec runs a command in a running container as user ("" for the
// container's own) and returns its exit code. The output is not read.
func (c *Client) Exec(ctx context.Context, id, user string, cmd []string) (int, error) {
	var created struct {
		ID string `json:"Id"`
	}
	body := map[string]any{"Cmd": cmd, "User": user, "AttachStdout": false, "AttachStderr": false}
	if err := c.do(ctx, http.MethodPost, "/containers/"+url.PathEscape(id)+"/exec", nil, body, &created); err != nil {
		return -1, err
	}
	if err := c.do(ctx, http.MethodPost, "/exec/"+created.ID+"/start", nil, map[string]any{"Detach": true}, nil); err != nil {
		return -1, err
	}
	for {
		var st struct {
			Running  bool `json:"Running"`
			ExitCode int  `json:"ExitCode"`
		}
		if err := c.do(ctx, http.MethodGet, "/exec/"+created.ID+"/json", nil, nil, &st); err != nil {
			return -1, err
		}
		if !st.Running {
			return st.ExitCode, nil
		}
		select {
		case <-ctx.Done():
			return -1, ctx.Err()
		case <-time.After(50 * time.Millisecond):
		}
	}
}

// SizeRw returns how many bytes a container has written to its own file
// system layer. Docker walks the layer to answer, so call it sparingly.
func (c *Client) SizeRw(ctx context.Context, id string) (int64, error) {
	var out struct {
		SizeRw int64 `json:"SizeRw"`
	}
	err := c.do(ctx, http.MethodGet, "/containers/"+url.PathEscape(id)+"/json", url.Values{"size": {"1"}}, nil, &out)
	return out.SizeRw, err
}

// Pull fetches repo@sha256:... and returns once the stream ends.
func (c *Client) Pull(ctx context.Context, ref string) error {
	i := strings.LastIndex(ref, "@")
	if i < 0 {
		return fmt.Errorf("pull %q: digest reference required", ref)
	}
	q := url.Values{"fromImage": {ref[:i]}, "tag": {ref[i+1:]}}
	var buf bytes.Buffer
	if err := c.do(ctx, http.MethodPost, "/images/create", q, nil, &buf); err != nil {
		return err
	}
	sc := bufio.NewScanner(&buf)
	sc.Buffer(make([]byte, 64<<10), 1<<20)
	for sc.Scan() {
		var m struct {
			Error string `json:"error"`
		}
		if json.Unmarshal(sc.Bytes(), &m) == nil && m.Error != "" {
			return fmt.Errorf("pull %s: %s", ref, m.Error)
		}
	}
	return nil
}

// Logs returns the last `tail` lines of stdout+stderr.
func (c *Client) Logs(ctx context.Context, id string, tail int) (string, error) {
	q := url.Values{"stdout": {"1"}, "stderr": {"1"}, "tail": {fmt.Sprint(tail)}}
	var buf bytes.Buffer
	if err := c.do(ctx, http.MethodGet, "/containers/"+url.PathEscape(id)+"/logs", q, nil, &buf); err != nil {
		return "", err
	}
	return Demux(buf.Bytes()), nil
}

// Demux strips the 8-byte stream headers of non-TTY log output.
// Input that does not look multiplexed is returned unchanged.
func Demux(b []byte) string {
	var out strings.Builder
	rest := b
	for len(rest) >= 8 {
		st := rest[0]
		if (st != 0 && st != 1 && st != 2) || rest[1] != 0 || rest[2] != 0 || rest[3] != 0 {
			return string(b)
		}
		n := int(binary.BigEndian.Uint32(rest[4:8]))
		if 8+n > len(rest) {
			return string(b)
		}
		out.Write(rest[8 : 8+n])
		rest = rest[8+n:]
	}
	if len(rest) != 0 {
		return string(b)
	}
	return out.String()
}

// EnsureNetwork creates the runner bridge if missing. Inter-container
// traffic is disabled so sessions cannot reach each other.
func (c *Client) EnsureNetwork(ctx context.Context, name string) error {
	err := c.do(ctx, http.MethodGet, "/networks/"+url.PathEscape(name), nil, nil, nil)
	if err == nil {
		return nil
	}
	if !errors.Is(err, ErrNotFound) {
		return err
	}
	body := map[string]any{
		"Name":   name,
		"Driver": "bridge",
		"Options": map[string]string{
			"com.docker.network.bridge.enable_icc": "false",
		},
		"Labels": map[string]string{"tfx.runner": "1"},
	}
	return c.do(ctx, http.MethodPost, "/networks/create", nil, body, nil)
}
