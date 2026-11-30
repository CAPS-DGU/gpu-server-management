import { describe, expect, it } from 'vitest';
import type { GpuCard } from '@caps/shared';
import { pictureOf } from './fleet';

const card = (over: Partial<GpuCard>): GpuCard => ({
  id: 1,
  deviceIndex: 0,
  node: { id: 1, name: 'gpu1' },
  model: { id: 1, name: 'NVIDIA GeForce RTX 3060', vramMib: 12288, lossMib: 256, marginMib: 64, grade: { id: 2, name: 'Entry', rank: 2 } },
  poolMib: 11891,
  accepting: true,
  ...over,
});

describe('fleet picture', () => {
  it('shows running instances, the free part and the leftover no choice fits', () => {
    const p = pictureOf(
      card({
        slices: [
          { instanceId: 1, sshUsername: 'a', tierName: 'Entry 6 GB', color: 'GREEN', debitMib: 6464 },
          { instanceId: 2, sshUsername: 'b', tierName: 'Entry 4 GB', color: 'GREEN', debitMib: 4416 },
        ],
        freeMib: 11891 - 6464 - 4416,
        leftoverMib: 11891 - 6464 - 4416,
      }),
    );
    expect(p.segments.map((s) => s.label)).toEqual(['a', 'b']);
    expect(p.usedMib).toBe(6464 + 4416);
    expect(p.leftoverMib).toBe(1011);
    expect(p.freeMib).toBe(0);
  });

  it('a whole-card instance fills the bar', () => {
    const p = pictureOf(card({ slices: [{ instanceId: 3, sshUsername: 'w', debitMib: 11891, whole: true, cardCount: 2 }], freeMib: 0, leftoverMib: 0 }));
    expect(p.segments[0].whole).toBe(true);
    expect(p.segments[0].cards).toBe(2);
    expect(p.usedMib).toBe(11891);
  });

  it('an empty card is all free', () => {
    const p = pictureOf(card({ slices: [], freeMib: 11891, leftoverMib: 0 }));
    expect(p.freeMib).toBe(11891);
    expect(p.segments).toHaveLength(0);
  });
});
