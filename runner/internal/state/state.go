// Package state is the runner's small local store: request IDs already
// handled, per-session bookkeeping that labels cannot hold, undelivered
// results/events, and the last heartbeat. Everything else is rebuilt from
// Docker labels and boot_id.
package state

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"sync"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/atomicfile"
)

const (
	maxPendingEvents = 2000
	requestRetention = 14 * 24 * time.Hour
)

type Request struct {
	Type       api.CommandType `json:"type"`
	SessionID  string          `json:"session_id,omitempty"`
	At         time.Time       `json:"at"`
	LastResult *api.Result     `json:"last_result,omitempty"`
}

type Session struct {
	RequestID string    `json:"request_id"`
	CreatedAt time.Time `json:"created_at"`
	StartedAt time.Time `json:"started_at,omitempty"`
	ReadyAt   time.Time `json:"ready_at,omitempty"`
	// StopReason is set when the runner itself stops the container, so the
	// exit can be classified (cancelled, timeout, gpu_overage).
	StopReason string             `json:"stop_reason,omitempty"`
	Retries    int                `json:"retries,omitempty"`
	MiBSeconds map[string]float64 `json:"mib_seconds,omitempty"`
	PeakMiB    map[string]int64   `json:"peak_mib,omitempty"`
	Ended      bool               `json:"ended,omitempty"`
}

type State struct {
	BootID        string              `json:"boot_id"`
	Kernel        string              `json:"kernel"`
	Driver        string              `json:"driver"`
	LastHeartbeat time.Time           `json:"last_heartbeat"`
	Requests      map[string]*Request `json:"requests"`
	Sessions      map[string]*Session `json:"sessions"`
	Results       []api.Result        `json:"results,omitempty"`
	Events        []api.Event         `json:"events,omitempty"`
	EventSeq      uint64              `json:"event_seq"`
	// SmokeKernel is the kernel the last successful smoke test ran on.
	SmokeKernel string `json:"smoke_kernel,omitempty"`
	// Drains set by an operator command survive restarts.
	OperatorDrains map[string]string `json:"operator_drains,omitempty"`
}

type Store struct {
	mu   sync.Mutex
	path string
	s    State
}

func Open(path string) (*Store, error) {
	st := &Store{path: path}
	st.s = State{Requests: map[string]*Request{}, Sessions: map[string]*Session{}, OperatorDrains: map[string]string{}}
	b, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		return st, os.MkdirAll(filepath.Dir(path), 0o700)
	}
	if err != nil {
		return nil, err
	}
	if err := json.Unmarshal(b, &st.s); err != nil {
		return nil, fmt.Errorf("state %s: %w", path, err)
	}
	if st.s.Requests == nil {
		st.s.Requests = map[string]*Request{}
	}
	if st.s.Sessions == nil {
		st.s.Sessions = map[string]*Session{}
	}
	if st.s.OperatorDrains == nil {
		st.s.OperatorDrains = map[string]string{}
	}
	return st, nil
}

// View runs fn with the state locked, read-only by convention.
func (st *Store) View(fn func(*State)) {
	st.mu.Lock()
	defer st.mu.Unlock()
	fn(&st.s)
}

// Update runs fn with the state locked and persists it.
func (st *Store) Update(fn func(*State)) error {
	st.mu.Lock()
	defer st.mu.Unlock()
	fn(&st.s)
	return st.saveLocked()
}

// Mutate changes state without an immediate write (for high-frequency
// counters); the next Update or Flush persists it.
func (st *Store) Mutate(fn func(*State)) {
	st.mu.Lock()
	fn(&st.s)
	st.mu.Unlock()
}

func (st *Store) Flush() error {
	st.mu.Lock()
	defer st.mu.Unlock()
	return st.saveLocked()
}

func (st *Store) saveLocked() error {
	b, err := json.Marshal(&st.s)
	if err != nil {
		return err
	}
	return atomicfile.Write(st.path, b, 0o600)
}

// AddResult queues a result for delivery and remembers it on the request.
func (s *State) AddResult(r api.Result) {
	if r.ID == "" {
		r.ID = api.ResultID(r.RequestID, r.Phase)
	}
	replaced := false
	for i := range s.Results {
		if s.Results[i].ID == r.ID {
			s.Results[i] = r
			replaced = true
		}
	}
	if !replaced {
		s.Results = append(s.Results, r)
	}
	if q, ok := s.Requests[r.RequestID]; ok {
		rc := r
		q.LastResult = &rc
	}
}

func (s *State) AddEvent(e api.Event) {
	s.EventSeq++
	if e.ID == "" {
		e.ID = fmt.Sprintf("%s-%d", s.BootID, s.EventSeq)
	}
	s.Events = append(s.Events, e)
	if over := len(s.Events) - maxPendingEvents; over > 0 {
		s.Events = append([]api.Event(nil), s.Events[over:]...)
	}
}

func (s *State) Ack(results, events []string) {
	if len(results) > 0 {
		drop := map[string]bool{}
		for _, id := range results {
			drop[id] = true
		}
		kept := s.Results[:0]
		for _, r := range s.Results {
			if !drop[r.ID] {
				kept = append(kept, r)
			}
		}
		s.Results = kept
	}
	if len(events) > 0 {
		drop := map[string]bool{}
		for _, id := range events {
			drop[id] = true
		}
		kept := s.Events[:0]
		for _, e := range s.Events {
			if !drop[e.ID] {
				kept = append(kept, e)
			}
		}
		s.Events = kept
	}
}

// Prune forgets old request IDs and ended sessions with nothing pending.
func (s *State) Prune(now time.Time) {
	pending := map[string]bool{}
	for _, r := range s.Results {
		pending[r.RequestID] = true
	}
	for id, q := range s.Requests {
		if now.Sub(q.At) > requestRetention && !pending[id] {
			delete(s.Requests, id)
		}
	}
	for id, ss := range s.Sessions {
		if ss.Ended && !pending[ss.RequestID] {
			delete(s.Sessions, id)
		}
	}
}
