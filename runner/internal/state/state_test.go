package state

import (
	"path/filepath"
	"testing"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
)

func TestResultsAckAndPersist(t *testing.T) {
	path := filepath.Join(t.TempDir(), "s", "state.json")
	st, err := Open(path)
	if err != nil {
		t.Fatal(err)
	}
	now := time.Date(2026, 11, 17, 0, 0, 0, 0, time.UTC)
	_ = st.Update(func(s *State) {
		s.Requests["r1"] = &Request{Type: api.CmdCreate, At: now}
		s.AddResult(api.Result{RequestID: "r1", Phase: api.PhaseAccepted})
		s.AddResult(api.Result{RequestID: "r1", Phase: api.PhaseAccepted, Detail: "replaced"})
		s.AddResult(api.Result{RequestID: "r1", Phase: api.PhaseReady})
		s.AddEvent(api.Event{Kind: api.EvRunnerStart})
	})
	st2, err := Open(path)
	if err != nil {
		t.Fatal(err)
	}
	st2.View(func(s *State) {
		if len(s.Results) != 2 || s.Results[0].Detail != "replaced" {
			t.Errorf("results %+v", s.Results)
		}
		if s.Requests["r1"].LastResult.Phase != api.PhaseReady {
			t.Errorf("last result %+v", s.Requests["r1"].LastResult)
		}
		if len(s.Events) != 1 || s.Events[0].ID == "" {
			t.Errorf("events %+v", s.Events)
		}
	})
	_ = st2.Update(func(s *State) { s.Ack([]string{"r1:accepted"}, []string{s.Events[0].ID}) })
	st2.View(func(s *State) {
		if len(s.Results) != 1 || len(s.Events) != 0 {
			t.Errorf("after ack: %d results %d events", len(s.Results), len(s.Events))
		}
	})
}

func TestPruneKeepsPending(t *testing.T) {
	st, _ := Open(filepath.Join(t.TempDir(), "state.json"))
	old := time.Date(2026, 1, 1, 0, 0, 0, 0, time.UTC)
	now := old.Add(30 * 24 * time.Hour)
	st.Mutate(func(s *State) {
		s.Requests["done"] = &Request{At: old}
		s.Requests["pending"] = &Request{At: old}
		s.Sessions["ended"] = &Session{RequestID: "done", Ended: true}
		s.Sessions["live"] = &Session{RequestID: "x"}
		s.AddResult(api.Result{RequestID: "pending", Phase: api.PhaseEnded})
		s.Prune(now)
		if _, ok := s.Requests["done"]; ok {
			t.Error("old request kept")
		}
		if _, ok := s.Requests["pending"]; !ok {
			t.Error("request with undelivered result pruned")
		}
		if _, ok := s.Sessions["ended"]; ok {
			t.Error("ended session kept")
		}
		if _, ok := s.Sessions["live"]; !ok {
			t.Error("live session pruned")
		}
	})
}
