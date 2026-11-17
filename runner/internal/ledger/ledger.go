// Package ledger is the per-device accounting the runner uses to accept or
// reject placements made by the central server. It is the final authority:
// central picks a device, the ledger may still refuse.
package ledger

import (
	"errors"
	"fmt"
	"sort"
	"strings"
	"sync"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/profile"
)

// Drain reasons. A device with any drain reason accepts no new shares.
const (
	DrainNeedsCalibration = "needs_calibration"
	DrainSmokePending     = "smoke_pending"
	DrainExternalProcess  = "external_process"
	DrainOverage          = "overage"
	DrainXid              = "xid"
	DrainOperator         = "operator"
)

var (
	ErrUnknownDevice = errors.New("unknown device")
	ErrDrained       = errors.New("device drained")
	ErrNoCapacity    = errors.New("insufficient capacity")
	ErrExclusive     = errors.New("device reserved for a multi-device session")
	ErrNotEmpty      = errors.New("multi-device sessions need empty devices")
	ErrOverShare     = errors.New("a session on this device is over its share")
	ErrNodeFull      = errors.New("node headcount cap reached")
	ErrDuplicate     = errors.New("session already allocated")
)

// Alloc is one session's share on one device.
type Alloc struct {
	Session   string
	LimitMiB  int64
	MarginMiB int64
	// ObservedMiB is the latest host-side physical usage (NVML v2) of the
	// session's processes on this device.
	ObservedMiB int64
	PeakMiB     int64
	Exclusive   bool
}

// Debit = max(limit + margin, observed).
func (a *Alloc) Debit() int64 {
	d := a.LimitMiB + a.MarginMiB
	if a.ObservedMiB > d {
		return a.ObservedMiB
	}
	return d
}

// Over reports whether physical usage exceeds the share.
func (a *Alloc) Over() bool { return a.ObservedMiB > a.LimitMiB+a.MarginMiB }

type Device struct {
	UUID        string
	Index       int
	Model       string
	PoolMiB     int64
	ExternalMiB int64
	Drains      map[string]string
	Allocs      map[string]*Alloc
}

func (d *Device) used() int64 {
	var u int64
	for _, a := range d.Allocs {
		u += a.Debit()
	}
	return u
}

// FreeMiB is what is left for new shares.
func (d *Device) FreeMiB() int64 { return d.PoolMiB - d.ExternalMiB - d.used() }

func (d *Device) anyOver() bool {
	for _, a := range d.Allocs {
		if a.Over() {
			return true
		}
	}
	return false
}

func (d *Device) exclusiveHeld() bool {
	for _, a := range d.Allocs {
		if a.Exclusive {
			return true
		}
	}
	return false
}

// Request asks for one share on each listed device. More than one device
// makes the request exclusive on all of them: HAMi's initialisation briefly
// touches device 0 of a multi-device container, so until that is shown to
// be harmless on a full card, multi-device sessions get emptied devices.
type Request struct {
	Session string
	Shares  []Share
}

type Share struct {
	UUID      string
	LimitMiB  int64
	MarginMiB int64
}

type Ledger struct {
	mu      sync.Mutex
	devices map[string]*Device
	cap     int // node headcount cap, 0 = unlimited
}

func New() *Ledger { return &Ledger{devices: map[string]*Device{}} }

// SetDevice registers or refreshes a device's pool. Existing allocations
// and drains are kept.
func (l *Ledger) SetDevice(uuid string, index int, model string, poolMiB int64) {
	l.mu.Lock()
	defer l.mu.Unlock()
	d, ok := l.devices[uuid]
	if !ok {
		d = &Device{UUID: uuid, Drains: map[string]string{}, Allocs: map[string]*Alloc{}}
		l.devices[uuid] = d
	}
	d.Index, d.Model, d.PoolMiB = index, model, poolMiB
}

func (l *Ledger) SetHeadcountCap(n int) {
	l.mu.Lock()
	l.cap = n
	l.mu.Unlock()
}

func (l *Ledger) Drain(uuid, reason, detail string) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	d, ok := l.devices[uuid]
	if !ok {
		return false
	}
	_, had := d.Drains[reason]
	d.Drains[reason] = detail
	return !had
}

func (l *Ledger) Undrain(uuid, reason string) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	d, ok := l.devices[uuid]
	if !ok {
		return false
	}
	_, had := d.Drains[reason]
	delete(d.Drains, reason)
	return had
}

func (l *Ledger) SetExternal(uuid string, mib int64) {
	l.mu.Lock()
	defer l.mu.Unlock()
	if d, ok := l.devices[uuid]; ok {
		d.ExternalMiB = mib
	}
}

func (l *Ledger) sessionsLocked() int {
	seen := map[string]bool{}
	for _, d := range l.devices {
		for s := range d.Allocs {
			seen[s] = true
		}
	}
	return len(seen)
}

func (l *Ledger) hasSessionLocked(s string) bool {
	for _, d := range l.devices {
		if _, ok := d.Allocs[s]; ok {
			return true
		}
	}
	return false
}

// Check reports whether Reserve would succeed, without changing anything.
func (l *Ledger) Check(r Request) error {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.checkLocked(r)
}

func (l *Ledger) checkLocked(r Request) error {
	if len(r.Shares) == 0 {
		return fmt.Errorf("%w: no devices requested", ErrNoCapacity)
	}
	if l.hasSessionLocked(r.Session) {
		return ErrDuplicate
	}
	if l.cap > 0 && l.sessionsLocked() >= l.cap {
		return fmt.Errorf("%w (%d)", ErrNodeFull, l.cap)
	}
	multi := len(r.Shares) > 1
	seen := map[string]bool{}
	for _, s := range r.Shares {
		d, ok := l.devices[s.UUID]
		if !ok {
			return fmt.Errorf("%w %s", ErrUnknownDevice, s.UUID)
		}
		if seen[s.UUID] {
			return fmt.Errorf("device %s listed twice", s.UUID)
		}
		seen[s.UUID] = true
		if len(d.Drains) > 0 {
			return fmt.Errorf("%w %s: %s", ErrDrained, s.UUID, drainList(d.Drains))
		}
		if d.anyOver() {
			return fmt.Errorf("%w (%s)", ErrOverShare, s.UUID)
		}
		if d.exclusiveHeld() {
			return fmt.Errorf("%w (%s)", ErrExclusive, s.UUID)
		}
		if multi && len(d.Allocs) > 0 {
			return fmt.Errorf("%w (%s)", ErrNotEmpty, s.UUID)
		}
		if need := s.LimitMiB + s.MarginMiB; d.FreeMiB() < need {
			return fmt.Errorf("%w on %s: need %d MiB, free %d MiB", ErrNoCapacity, s.UUID, need, d.FreeMiB())
		}
	}
	return nil
}

// Reserve atomically checks and records a request.
func (l *Ledger) Reserve(r Request) error {
	l.mu.Lock()
	defer l.mu.Unlock()
	if err := l.checkLocked(r); err != nil {
		return err
	}
	l.addLocked(r)
	return nil
}

// Adopt records a request without checks, for containers that already exist
// (runner restart). Over-commit found this way shows up in FreeMiB < 0.
func (l *Ledger) Adopt(r Request) {
	l.mu.Lock()
	defer l.mu.Unlock()
	l.addLocked(r)
}

func (l *Ledger) addLocked(r Request) {
	multi := len(r.Shares) > 1
	for _, s := range r.Shares {
		d, ok := l.devices[s.UUID]
		if !ok {
			d = &Device{UUID: s.UUID, Index: -1, Drains: map[string]string{}, Allocs: map[string]*Alloc{}}
			l.devices[s.UUID] = d
		}
		d.Allocs[r.Session] = &Alloc{Session: r.Session, LimitMiB: s.LimitMiB, MarginMiB: s.MarginMiB, Exclusive: multi}
	}
}

func (l *Ledger) Release(session string) {
	l.mu.Lock()
	defer l.mu.Unlock()
	for _, d := range l.devices {
		delete(d.Allocs, session)
	}
}

// Observe sets the latest physical usage of a session on a device.
// It returns the allocation state after the update (zero value if unknown).
func (l *Ledger) Observe(uuid, session string, mib int64) (Alloc, bool) {
	l.mu.Lock()
	defer l.mu.Unlock()
	d, ok := l.devices[uuid]
	if !ok {
		return Alloc{}, false
	}
	a, ok := d.Allocs[session]
	if !ok {
		return Alloc{}, false
	}
	a.ObservedMiB = mib
	if mib > a.PeakMiB {
		a.PeakMiB = mib
	}
	return *a, true
}

// DeviceView is a copy of a device for reporting.
type DeviceView struct {
	UUID        string
	Index       int
	Model       string
	PoolMiB     int64
	ExternalMiB int64
	FreeMiB     int64
	Drains      map[string]string
	Allocs      []Alloc
}

func (l *Ledger) Devices() []DeviceView {
	l.mu.Lock()
	defer l.mu.Unlock()
	out := make([]DeviceView, 0, len(l.devices))
	for _, d := range l.devices {
		v := DeviceView{UUID: d.UUID, Index: d.Index, Model: d.Model, PoolMiB: d.PoolMiB,
			ExternalMiB: d.ExternalMiB, FreeMiB: d.FreeMiB(), Drains: map[string]string{}}
		for k, x := range d.Drains {
			v.Drains[k] = x
		}
		for _, a := range d.Allocs {
			v.Allocs = append(v.Allocs, *a)
		}
		sort.Slice(v.Allocs, func(i, j int) bool { return v.Allocs[i].Session < v.Allocs[j].Session })
		out = append(out, v)
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].Index != out[j].Index {
			return out[i].Index < out[j].Index
		}
		return out[i].UUID < out[j].UUID
	})
	return out
}

func (l *Ledger) Sessions() int {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.sessionsLocked()
}

func (l *Ledger) HeadcountCap() int {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.cap
}

func drainList(m map[string]string) string {
	keys := make([]string, 0, len(m))
	for k := range m {
		keys = append(keys, k)
	}
	sort.Strings(keys)
	return strings.Join(keys, ",")
}

// ShareFor builds a Share from a profile.
func ShareFor(uuid string, limitMiB int64, p *profile.Profile) Share {
	return Share{UUID: uuid, LimitMiB: limitMiB, MarginMiB: p.MarginMiB}
}
