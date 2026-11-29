package profile

import (
	"path/filepath"
	"testing"
)

func TestMargin(t *testing.T) {
	// Overages measured on real cards.
	cases := map[int64]int64{-5: 64, 0: 64, 14: 64, 26: 64, 32: 64, 33: 96, 64: 96, 65: 128}
	for over, want := range cases {
		if got := Margin(over); got != want {
			t.Errorf("Margin(%d) = %d, want %d", over, got, want)
		}
	}
}

func TestEstimateContextDebit(t *testing.T) {
	// Measured debits. The A6000 was not used to fit the formula.
	cases := []struct {
		name      string
		sm, tpsm  int
		want, tol int64
	}{
		{"2060 SUPER", 34, 1024, 90, 2},
		{"3060", 28, 1536, 104, 2},
		{"4080 SUPER", 80, 1536, 250, 2},
		{"A6000", 84, 1536, 262, 1},
	}
	for _, c := range cases {
		got := EstimateContextDebit(c.sm, c.tpsm)
		if d := got - c.want; d < -c.tol || d > c.tol {
			t.Errorf("%s: got %d, want %d±%d", c.name, got, c.want, c.tol)
		}
	}
}

func TestTier(t *testing.T) {
	// Share sizes that fit n users on each card.
	cases := []struct {
		pool int64
		n    int
		want int64
	}{
		{11891, 1, 11776}, {11891, 2, 5824}, {11891, 8, 1408},
		{7784, 4, 1856}, {7784, 8, 896},
		{48538, 1, 48448}, {48538, 6, 8000},
		{15904, 8, 1920},
	}
	for _, c := range cases {
		if got := Tier(c.pool, c.n); got != c.want {
			t.Errorf("Tier(%d,%d) = %d, want %d", c.pool, c.n, got, c.want)
		}
	}
}

func TestDebitAndUsable(t *testing.T) {
	p := Profile{MarginMiB: Margin(26), LossWarmMiB: 352}
	if got := p.Debit(2048); got != 2112 {
		t.Errorf("Debit = %d", got)
	}
	if got := p.Usable(2048); got != 1696 {
		t.Errorf("Usable = %d", got)
	}
}

func TestHeadcountCap(t *testing.T) {
	// (6400 MiB − 0.5 GB) ÷ 1.2 GB ≈ 5.18
	if got := NodeHeadcountCap(6400); got != 5 {
		t.Errorf("cap(6400MiB) = %d, want 5", got)
	}
	if got := NodeHeadcountCap(100); got != 0 {
		t.Errorf("cap(100MiB) = %d, want 0", got)
	}
}

func TestStoreRoundTrip(t *testing.T) {
	path := filepath.Join(t.TempDir(), "profiles.json")
	s, err := OpenStore(path)
	if err != nil {
		t.Fatal(err)
	}
	k := Key{Model: "NVIDIA GeForce RTX 3060", Driver: "580.178.04", ImageDigest: "sha256:abc"}
	if err := s.Put(Profile{Key: k, PoolMiB: 11891, MarginMiB: 64}); err != nil {
		t.Fatal(err)
	}
	s2, err := OpenStore(path)
	if err != nil {
		t.Fatal(err)
	}
	p, ok := s2.Get(k)
	if !ok || p.PoolMiB != 11891 {
		t.Fatalf("got %+v %v", p, ok)
	}
	if k2, err := ParseKey(k.String()); err != nil || k2 != k {
		t.Fatalf("ParseKey: %v %v", k2, err)
	}
}
