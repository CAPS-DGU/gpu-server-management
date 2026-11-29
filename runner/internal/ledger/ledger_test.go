package ledger

import (
	"errors"
	"testing"
)

func newLedger() *Ledger {
	l := New()
	l.SetDevice("GPU-a", 0, "RTX A6000", 48538)
	l.SetDevice("GPU-b", 1, "RTX A6000", 48538)
	return l
}

func one(session, uuid string, limit int64) Request {
	return Request{Session: session, Shares: []Share{{UUID: uuid, LimitMiB: limit, MarginMiB: 64}}}
}

func TestReserveAndFree(t *testing.T) {
	l := newLedger()
	if err := l.Reserve(one("s1", "GPU-a", 2048)); err != nil {
		t.Fatal(err)
	}
	v := l.Devices()[0]
	if v.FreeMiB != 48538-2112 {
		t.Fatalf("free = %d", v.FreeMiB)
	}
	l.Release("s1")
	if got := l.Devices()[0].FreeMiB; got != 48538 {
		t.Fatalf("free after release = %d", got)
	}
}

func TestNoOvercommit(t *testing.T) {
	l := New()
	l.SetDevice("GPU-c", 0, "RTX 3060", 11891)
	// Tier for 8 users on a 3060 is 1408 MiB: eight fit, a ninth does not.
	for i := 0; i < 8; i++ {
		if err := l.Reserve(one(string(rune('a'+i)), "GPU-c", 1408)); err != nil {
			t.Fatalf("share %d: %v", i, err)
		}
	}
	if err := l.Reserve(one("z", "GPU-c", 1408)); !errors.Is(err, ErrNoCapacity) {
		t.Fatalf("9th share: %v", err)
	}
}

func TestObservedRaisesDebitAndBlocksDevice(t *testing.T) {
	l := newLedger()
	_ = l.Reserve(one("s1", "GPU-a", 2048))
	// A 2 GiB share on an A6000 reached ~10 GB physical after the CUDA stack limit was raised.
	a, ok := l.Observe("GPU-a", "s1", 10010)
	if !ok || !a.Over() {
		t.Fatalf("alloc %+v", a)
	}
	if got := l.Devices()[0].FreeMiB; got != 48538-10010 {
		t.Fatalf("free = %d", got)
	}
	if err := l.Reserve(one("s2", "GPU-a", 2048)); !errors.Is(err, ErrOverShare) {
		t.Fatalf("expected over-share rejection, got %v", err)
	}
	if err := l.Reserve(one("s2", "GPU-b", 2048)); err != nil {
		t.Fatalf("other device should accept: %v", err)
	}
	l.Observe("GPU-a", "s1", 2070)
	if err := l.Reserve(one("s3", "GPU-a", 2048)); err != nil {
		t.Fatalf("after usage dropped: %v", err)
	}
}

func TestDrainAndExternal(t *testing.T) {
	l := newLedger()
	l.Drain("GPU-a", DrainExternalProcess, "pid 1234")
	if err := l.Reserve(one("s1", "GPU-a", 1024)); !errors.Is(err, ErrDrained) {
		t.Fatalf("got %v", err)
	}
	l.Undrain("GPU-a", DrainExternalProcess)
	l.SetExternal("GPU-a", 48000)
	if err := l.Reserve(one("s1", "GPU-a", 1024)); !errors.Is(err, ErrNoCapacity) {
		t.Fatalf("got %v", err)
	}
}

func TestMultiDeviceExclusive(t *testing.T) {
	l := newLedger()
	two := Request{Session: "ddp", Shares: []Share{{"GPU-a", 4096, 64}, {"GPU-b", 8192, 64}}}
	_ = l.Reserve(one("s1", "GPU-a", 1024))
	if err := l.Reserve(two); !errors.Is(err, ErrNotEmpty) {
		t.Fatalf("got %v", err)
	}
	l.Release("s1")
	if err := l.Reserve(two); err != nil {
		t.Fatal(err)
	}
	if err := l.Reserve(one("s2", "GPU-b", 1024)); !errors.Is(err, ErrExclusive) {
		t.Fatalf("got %v", err)
	}
	if l.Sessions() != 1 {
		t.Fatalf("sessions = %d", l.Sessions())
	}
}

func TestHeadcountCapAndDuplicate(t *testing.T) {
	l := newLedger()
	l.SetHeadcountCap(1)
	if err := l.Reserve(one("s1", "GPU-a", 1024)); err != nil {
		t.Fatal(err)
	}
	if err := l.Reserve(one("s1", "GPU-b", 1024)); !errors.Is(err, ErrDuplicate) {
		t.Fatalf("got %v", err)
	}
	if err := l.Reserve(one("s2", "GPU-b", 1024)); !errors.Is(err, ErrNodeFull) {
		t.Fatalf("got %v", err)
	}
}
