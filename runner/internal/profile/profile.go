// Package profile holds per-(card model, driver, image digest) calibration
// results and the formulas the ledger uses to turn them into debits.
package profile

import (
	"encoding/json"
	"errors"
	"fmt"
	"math"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/atomicfile"
)

// MinMarginMiB is the smallest per-share margin kept between the limit and
// what is debited. It covers context growth that HAMi does not account for.
const MinMarginMiB = 64

// Key identifies a calibration. Cards of the same model share a profile.
type Key struct {
	Model       string `json:"model"`
	Driver      string `json:"driver"`
	ImageDigest string `json:"image_digest"`
}

func (k Key) String() string {
	return k.Model + "|" + k.Driver + "|" + k.ImageDigest
}

func ParseKey(s string) (Key, error) {
	p := strings.Split(s, "|")
	if len(p) != 3 || p[0] == "" || p[1] == "" || p[2] == "" {
		return Key{}, fmt.Errorf("invalid profile key %q", s)
	}
	return Key{Model: p[0], Driver: p[1], ImageDigest: p[2]}, nil
}

// Profile is the result of `tfx-runner calibrate` for one key.
// All sizes are MiB.
type Profile struct {
	Key Key `json:"key"`

	PoolMiB         int64 `json:"pool_mib"`          // idle free memory (NVML v2)
	ReservedMiB     int64 `json:"reserved_mib"`      // driver reservation
	ContextDebitMiB int64 `json:"context_debit_mib"` // what HAMi subtracts per context
	LossColdMiB     int64 `json:"loss_cold_mib"`     // setting - usable, no warm-up
	LossWarmMiB     int64 `json:"loss_warm_mib"`     // setting - usable after cuBLAS/cuDNN warm-up
	OverageMiB      int64 `json:"overage_mib"`       // physical peak - setting
	MarginMiB       int64 `json:"margin_mib"`

	SMCount         int `json:"sm_count,omitempty"`
	MaxThreadsPerSM int `json:"max_threads_per_sm,omitempty"`

	// IdleHostAvailMiB is MemAvailable on the host with no sessions running,
	// used for the node headcount cap.
	IdleHostAvailMiB int64 `json:"idle_host_avail_mib,omitempty"`

	Estimated  bool      `json:"estimated,omitempty"`
	MeasuredAt time.Time `json:"measured_at"`
	Notes      []string  `json:"notes,omitempty"`
}

func ceil32(v int64) int64 {
	if v <= 0 {
		return 0
	}
	return (v + 31) / 32 * 32
}

// Margin implements max(64, ceil32(overage + 32)).
func Margin(overageMiB int64) int64 {
	m := ceil32(overageMiB + 32)
	if m < MinMarginMiB {
		return MinMarginMiB
	}
	return m
}

// Debit is what one share of `limit` MiB takes from the device pool when the
// container is within its share: limit + margin. The ledger raises this to
// the observed physical usage when that is larger.
func (p *Profile) Debit(limitMiB int64) int64 {
	return limitMiB + p.MarginMiB
}

// Usable is the amount shown to the user: setting − warm-up loss.
func (p *Profile) Usable(limitMiB int64) int64 {
	u := limitMiB - p.LossWarmMiB
	if u < 0 {
		return 0
	}
	return u
}

// EstimateContextDebit predicts the context debit from the card's thread
// count. The fit matched every measured card within 2 MiB:
// 26 MiB + 1.87 KiB × (SM count × max threads per SM).
func EstimateContextDebit(smCount, maxThreadsPerSM int) int64 {
	threads := float64(smCount * maxThreadsPerSM)
	return int64(math.Round(26 + 1.87*threads/1024))
}

// Estimate builds a profile without measurement. Usable is then
// setting − (debit + 90). The overage is unknown, so the margin is the minimum.
func Estimate(key Key, poolMiB int64, smCount, maxThreadsPerSM int) Profile {
	d := EstimateContextDebit(smCount, maxThreadsPerSM)
	return Profile{
		Key:             key,
		PoolMiB:         poolMiB,
		ContextDebitMiB: d,
		LossColdMiB:     d,
		LossWarmMiB:     d + 90,
		MarginMiB:       MinMarginMiB,
		SMCount:         smCount,
		MaxThreadsPerSM: maxThreadsPerSM,
		Estimated:       true,
		MeasuredAt:      time.Now().UTC(),
		Notes:           []string{"estimated from SM count; run calibrate before production use"},
	}
}

// Tier is the largest 64 MiB aligned share such that n × (tier + 64) ≤ pool,
// i.e. the share size that lets n users fit on one card.
func Tier(poolMiB int64, n int) int64 {
	if n <= 0 {
		return 0
	}
	per := poolMiB/int64(n) - MinMarginMiB
	if per <= 0 {
		return 0
	}
	return per / 64 * 64
}

// NodeHeadcountCap implements floor((idle available RAM − 0.5 GB) ÷ 1.2 GB):
// a training job needed about 1.0–1.2 GB of host RAM, and 0.5 GB is kept
// for the host. The VRAM side of the limit is enforced by the ledger.
func NodeHeadcountCap(idleAvailMiB int64) int {
	const gb = 1000.0 * 1000 * 1000 / (1024 * 1024) // MiB per GB
	v := (float64(idleAvailMiB) - 0.5*gb) / (1.2 * gb)
	if v <= 0 {
		return 0
	}
	return int(math.Floor(v))
}

// Store persists profiles as one JSON file.
type Store struct {
	mu       sync.RWMutex
	path     string
	profiles map[string]Profile
}

func OpenStore(path string) (*Store, error) {
	s := &Store{path: path, profiles: map[string]Profile{}}
	b, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		return s, nil
	}
	if err != nil {
		return nil, err
	}
	var list []Profile
	if err := json.Unmarshal(b, &list); err != nil {
		return nil, fmt.Errorf("profiles %s: %w", path, err)
	}
	for _, p := range list {
		s.profiles[p.Key.String()] = p
	}
	return s, nil
}

func (s *Store) Get(k Key) (Profile, bool) {
	s.mu.RLock()
	defer s.mu.RUnlock()
	p, ok := s.profiles[k.String()]
	return p, ok
}

func (s *Store) All() []Profile {
	s.mu.RLock()
	defer s.mu.RUnlock()
	out := make([]Profile, 0, len(s.profiles))
	for _, p := range s.profiles {
		out = append(out, p)
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Key.String() < out[j].Key.String() })
	return out
}

func (s *Store) Put(p Profile) error {
	s.mu.Lock()
	s.profiles[p.Key.String()] = p
	s.mu.Unlock()
	return s.save()
}

func (s *Store) save() error {
	b, err := json.MarshalIndent(s.All(), "", "  ")
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(s.path), 0o755); err != nil {
		return err
	}
	return atomicfile.Write(s.path, append(b, '\n'), 0o644)
}
