import { describe, expect, it } from 'vitest';
import type { Incident } from '@caps/shared';
import { groupIncidents } from './incidents';

const server = (id: string, name: string, alsoSilent: string[] = []): Incident => ({
  id,
  kind: 'SERVER',
  node: { id: Number(id.slice(7)), name },
  startedAt: '2026-11-30T06:38:51Z',
  durationSeconds: 34,
  alsoSilent,
  instances: [],
  chargingPaused: true,
});

describe('groupIncidents', () => {
  it('puts servers that stopped together in one group and keeps others apart', () => {
    const groups = groupIncidents([
      server('server-4', 'gpu2', ['gpu1']),
      server('server-3', 'gpu1', ['gpu2']),
      server('server-2', 'gpu1'),
      { id: 'backend-7', kind: 'BACKEND', startedAt: '2026-11-30T05:00:00Z', durationSeconds: 30, chargingPaused: false },
    ]);
    expect(groups.map((g) => g.map((i) => i.id))).toEqual([['server-4', 'server-3'], ['server-2'], ['backend-7']]);
  });
});
