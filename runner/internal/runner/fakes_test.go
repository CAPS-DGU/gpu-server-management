package runner

import (
	"context"
	"fmt"
	"strings"
	"sync"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/tunnel"
)

type fakeContainer struct {
	id, name string
	body     *dockerapi.CreateBody
	state    dockerapi.ContainerState
	logs     string
}

type fakeDocker struct {
	mu      sync.Mutex
	n       int
	pid     int
	byID    map[string]*fakeContainer
	images  map[string]bool
	pulls   []string
	now     func() time.Time
	failOn  string // "create" or "start"
	kills   int
	network string
	labels  map[string]map[string]string // image ref -> labels
	sizeRw  map[string]int64             // container id -> bytes
}

func newFakeDocker(now func() time.Time) *fakeDocker {
	return &fakeDocker{byID: map[string]*fakeContainer{}, images: map[string]bool{}, now: now, pid: 1000}
}

func (f *fakeDocker) ListByLabel(_ context.Context, label string) ([]dockerapi.ContainerSummary, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	var out []dockerapi.ContainerSummary
	for _, c := range f.byID {
		if _, ok := c.body.Labels[label]; !ok {
			continue
		}
		st := "created"
		switch {
		case c.state.Running:
			st = "running"
		case !c.state.FinishedAt.IsZero():
			st = "exited"
		}
		out = append(out, dockerapi.ContainerSummary{ID: c.id, Names: []string{"/" + c.name}, State: st, Labels: c.body.Labels})
	}
	return out, nil
}

func (f *fakeDocker) Inspect(_ context.Context, id string) (*dockerapi.ContainerJSON, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	c, ok := f.byID[id]
	if !ok {
		return nil, dockerapi.ErrNotFound
	}
	j := &dockerapi.ContainerJSON{ID: c.id, Name: "/" + c.name, State: c.state, Image: "sha256:" + c.body.Image}
	j.Config.Labels, j.Config.Image = c.body.Labels, c.body.Image
	for _, m := range c.body.HostConfig.Mounts {
		j.Mounts = append(j.Mounts, struct {
			Destination string `json:"Destination"`
		}{m.Target})
	}
	return j, nil
}

func (f *fakeDocker) Create(_ context.Context, name string, body *dockerapi.CreateBody) (string, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.failOn == "create" {
		return "", fmt.Errorf("injected create failure")
	}
	for _, c := range f.byID {
		if c.name == name {
			return "", fmt.Errorf("docker: 409 conflict: name %s in use", name)
		}
	}
	f.n++
	id := fmt.Sprintf("%064x", f.n)
	f.byID[id] = &fakeContainer{id: id, name: name, body: body}
	return id, nil
}

func (f *fakeDocker) Start(_ context.Context, id string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.failOn == "start" {
		return fmt.Errorf("injected start failure")
	}
	c := f.byID[id]
	f.pid++
	c.state = dockerapi.ContainerState{Status: "running", Running: true, Pid: f.pid, StartedAt: f.now()}
	return nil
}

func (f *fakeDocker) exit(id string, code int, oom bool, logs string) {
	f.mu.Lock()
	defer f.mu.Unlock()
	c := f.byID[id]
	c.state.Running, c.state.Status, c.state.ExitCode, c.state.OOMKilled = false, "exited", code, oom
	c.state.FinishedAt = f.now()
	c.logs = logs
}

func (f *fakeDocker) Stop(_ context.Context, id string, _ time.Duration) error {
	f.mu.Lock()
	c, ok := f.byID[id]
	running := ok && c.state.Running
	f.mu.Unlock()
	if running {
		f.exit(id, 143, false, "")
	}
	return nil
}

func (f *fakeDocker) Kill(_ context.Context, id string) error {
	f.mu.Lock()
	c, ok := f.byID[id]
	running := ok && c.state.Running
	f.kills++
	f.mu.Unlock()
	if running {
		f.exit(id, 137, false, "")
	}
	return nil
}

func (f *fakeDocker) Remove(_ context.Context, id string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	delete(f.byID, id)
	return nil
}

func (f *fakeDocker) ImagePresent(_ context.Context, ref string) (bool, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.images[ref], nil
}

func (f *fakeDocker) ImageLabels(_ context.Context, ref string) (map[string]string, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.labels[ref], nil
}

func (f *fakeDocker) SizeRw(_ context.Context, id string) (int64, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.sizeRw[id], nil
}

func (f *fakeDocker) Pull(_ context.Context, ref string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.pulls = append(f.pulls, ref)
	f.images[ref] = true
	return nil
}

func (f *fakeDocker) Logs(_ context.Context, id string, _ int) (string, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if c, ok := f.byID[id]; ok {
		return c.logs, nil
	}
	return "", dockerapi.ErrNotFound
}

func (f *fakeDocker) EnsureNetwork(_ context.Context, name string) error {
	f.mu.Lock()
	f.network = name
	f.mu.Unlock()
	return nil
}

func (f *fakeDocker) byName(name string) *fakeContainer {
	f.mu.Lock()
	defer f.mu.Unlock()
	for _, c := range f.byID {
		if c.name == name {
			return c
		}
	}
	return nil
}

func (f *fakeDocker) running(name string) bool {
	f.mu.Lock()
	defer f.mu.Unlock()
	for _, c := range f.byID {
		if c.name == name {
			return c.state.Running
		}
	}
	return false
}

func (f *fakeDocker) count() int {
	f.mu.Lock()
	defer f.mu.Unlock()
	return len(f.byID)
}

type fakeCentral struct {
	mu       sync.Mutex
	queue    []api.Command
	results  []api.Result
	events   []api.Event
	requests int
	down     bool
}

func (c *fakeCentral) Sync(_ context.Context, req *api.SyncRequest) (*api.SyncResponse, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.down {
		return nil, fmt.Errorf("connection refused")
	}
	c.requests++
	resp := &api.SyncResponse{Commands: c.queue}
	c.queue = nil
	for _, r := range req.Results {
		c.results = append(c.results, r)
		resp.AckResults = append(resp.AckResults, r.ID)
	}
	for _, e := range req.Events {
		c.events = append(c.events, e)
		resp.AckEvents = append(resp.AckEvents, e.ID)
	}
	return resp, nil
}

func (c *fakeCentral) push(cmd ...api.Command) {
	c.mu.Lock()
	c.queue = append(c.queue, cmd...)
	c.mu.Unlock()
}

func (c *fakeCentral) result(requestID, phase string) (api.Result, bool) {
	c.mu.Lock()
	defer c.mu.Unlock()
	for i := len(c.results) - 1; i >= 0; i-- {
		if c.results[i].RequestID == requestID && c.results[i].Phase == phase {
			return c.results[i], true
		}
	}
	return api.Result{}, false
}

func (c *fakeCentral) countResults(requestID, phase string) int {
	c.mu.Lock()
	defer c.mu.Unlock()
	n := 0
	for _, r := range c.results {
		if r.RequestID == requestID && r.Phase == phase {
			n++
		}
	}
	return n
}

func (c *fakeCentral) eventKinds() string {
	c.mu.Lock()
	defer c.mu.Unlock()
	var k []string
	for _, e := range c.events {
		k = append(k, e.Kind)
	}
	return strings.Join(k, ",")
}

type fakeTunnels struct {
	mu   sync.Mutex
	live map[string]tunnel.Spec
	down bool // report every tunnel as not yet up
}

func (t *fakeTunnels) Ensure(id string, s tunnel.Spec) {
	t.mu.Lock()
	t.live[id] = s
	t.mu.Unlock()
}
func (t *fakeTunnels) Stop(id string) {
	t.mu.Lock()
	delete(t.live, id)
	t.mu.Unlock()
}
func (t *fakeTunnels) Status(id string) (tunnel.Status, bool) {
	t.mu.Lock()
	defer t.mu.Unlock()
	_, ok := t.live[id]
	if t.down {
		return tunnel.Status{Up: false, LastError: "remote port forwarding failed"}, ok
	}
	return tunnel.Status{Up: ok}, ok
}
func (t *fakeTunnels) StopAll() {
	t.mu.Lock()
	t.live = map[string]tunnel.Spec{}
	t.mu.Unlock()
}
func (t *fakeTunnels) has(id string) (tunnel.Spec, bool) {
	t.mu.Lock()
	defer t.mu.Unlock()
	s, ok := t.live[id]
	return s, ok
}

type fakeShaper struct {
	mu    sync.Mutex
	calls map[int]int
}

func (s *fakeShaper) Apply(_ context.Context, pid, mbps int) (string, error) {
	s.mu.Lock()
	s.calls[pid] = mbps
	s.mu.Unlock()
	return fmt.Sprintf("veth%d", pid), nil
}

type fakeHost struct {
	boot   string
	kernel string
	mem    int64
}

func (h *fakeHost) BootID() (string, error)                { return h.boot, nil }
func (h *fakeHost) Kernel() (string, error)                { return h.kernel, nil }
func (h *fakeHost) MemAvailableMiB() (int64, error)        { return h.mem, nil }
func (h *fakeHost) DefaultRouteInterface() (string, error) { return "enp4s0", nil }
func (h *fakeHost) LinkSpeedMbps(string) (int, error)      { return 100, nil }

type clock struct {
	mu sync.Mutex
	t  time.Time
}

func (c *clock) Now() time.Time {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.t
}

func (c *clock) Add(d time.Duration) {
	c.mu.Lock()
	c.t = c.t.Add(d)
	c.mu.Unlock()
}
