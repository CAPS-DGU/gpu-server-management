import { describe, expect, it } from 'vitest';
import type { AdminTier, GpuCard } from '@caps/shared';
import { pictureOf } from './fleet';

const card = (gradeId: number, tiers: GpuCard['tiers']): GpuCard => ({
  id: 1,
  deviceIndex: 0,
  node: { id: 1, name: 'gpu1' },
  model: { id: 1, name: 'RTX 3060', vramMib: 12288, lossMib: 256, marginMib: 64, grade: { id: gradeId, name: 'Std', rank: 1 } },
  poolMib: 11800,
  tiers,
});
const g4 = { id: 7, name: 'g.4gb', color: 'BLUE' as const, slots: 2, used: 1, needMib: 4096 + 320 };
const tiers: AdminTier[] = [{ id: 7, name: 'g.4gb', usableMib: 4096, grades: [{ id: 1, name: 'Std', rank: 1 }] }];

describe('fleet picture', () => {
  it('shows seats, the part a seat still fits in, and nothing over', () => {
    const p = pictureOf(card(1, [g4]), tiers);
    expect(p.seats.map((s) => s.inUse)).toEqual([true, false]);
    expect(p.plannedMib).toBe(2 * 4416);
    expect(p.wasteMib).toBe(11800 - 2 * 4416); // 2968 MiB: smaller than one 4416 MiB seat
    expect(p.overMib).toBe(0);
  });

  it('previews a larger size overflowing the card, and a grade change removing its seats', () => {
    const bigger = pictureOf(card(1, [g4]), tiers, { id: 7, name: 'g.4gb', color: 'BLUE', usableMib: 6144, gradeIds: [1] });
    expect(bigger.overMib).toBe(2 * (6144 + 320) - 11800);
    expect(bigger.seats.every((s) => s.changed)).toBe(true);
    const moved = pictureOf(card(1, [g4]), tiers, { id: 7, name: 'g.4gb', color: 'BLUE', usableMib: 4096, gradeIds: [2] });
    expect(moved.seats).toHaveLength(0);
    expect(moved.removed).toEqual({ count: 2, inUse: 1 });
    expect(moved.draftFits).toBe(0);
  });
});
