import { describe, expect, it } from 'vitest';
import type { InstanceUsage, UsageReport } from '@caps/shared';
import {
  aggregate,
  buckets,
  gpuHours,
  isValidPeriod,
  kstDateTime,
  labBalance,
  presetPeriod,
  previousPeriod,
  series,
  serverRows,
  shiftPeriod,
  toCsv,
} from './usage';

const labA = { id: 1, name: 'Vision Lab' };
const labB = { id: 2, name: 'NLP Lab' };

function run(over: Partial<InstanceUsage>): InstanceUsage {
  return {
    id: 1,
    sshUsername: 'u',
    user: { id: 10, studentNo: '2027000010', name: 'Kim', lab: labA },
    tier: { id: 1, name: 'g.4gb' },
    server: { id: 100, name: 'gpu1' },
    serverLab: labA,
    poolMib: 12000,
    debitMib: 4000,
    startedAt: '2026-10-10T00:00:00Z',
    endedAt: '2026-10-10T03:00:00Z',
    seconds: 3 * 3600,
    credits: 3,
    ...over,
  };
}

describe('periods (Seoul days)', () => {
  it('builds the presets around today', () => {
    expect(presetPeriod('this-month', '2026-11-30')).toEqual({ from: '2026-11-01', to: '2026-11-30' });
    expect(presetPeriod('last-month', '2026-01-15')).toEqual({ from: '2025-12-01', to: '2025-12-31' });
    expect(presetPeriod('last-30', '2026-11-30')).toEqual({ from: '2026-11-01', to: '2026-11-30' });
  });
  it('uses spring = March–August and fall = September–February, with leap years', () => {
    expect(presetPeriod('this-semester', '2026-11-30')).toEqual({ from: '2026-09-01', to: '2027-02-28' });
    expect(presetPeriod('this-semester', '2028-01-10')).toEqual({ from: '2027-09-01', to: '2028-02-29' });
    expect(presetPeriod('this-semester', '2026-05-01')).toEqual({ from: '2026-03-01', to: '2026-08-31' });
    expect(presetPeriod('last-semester', '2026-11-30')).toEqual({ from: '2026-03-01', to: '2026-08-31' });
  });
  it('steps months by month, semesters by semester and custom ranges by their length', () => {
    expect(shiftPeriod({ from: '2026-01-01', to: '2026-01-31' }, 'this-month', -1)).toEqual({ from: '2025-12-01', to: '2025-12-31' });
    expect(shiftPeriod({ from: '2026-09-01', to: '2027-02-28' }, 'this-semester', 1)).toEqual({ from: '2027-03-01', to: '2027-08-31' });
    expect(shiftPeriod({ from: '2026-11-01', to: '2026-11-07' }, 'custom', 1)).toEqual({ from: '2026-11-08', to: '2026-11-14' });
  });
  it('compares with the period of the same length right before', () => {
    expect(previousPeriod({ from: '2026-11-01', to: '2026-11-30' })).toEqual({ from: '2026-10-02', to: '2026-10-31' });
  });
  it('rejects reversed, malformed and too long periods', () => {
    expect(isValidPeriod({ from: '2026-11-02', to: '2026-11-01' })).toBe(false);
    expect(isValidPeriod({ from: '2026-1-1', to: '2026-11-01' })).toBe(false);
    expect(isValidPeriod({ from: '2025-01-01', to: '2026-11-01' })).toBe(false);
    expect(isValidPeriod({ from: '2026-11-01', to: '2026-11-01' })).toBe(true);
  });
});

describe('GPU-hours and grouping', () => {
  it('counts an instance as its share of the card times its hours', () => {
    expect(gpuHours(run({}))).toBeCloseTo(1); // 4000/12000 × 3 h
    expect(gpuHours(run({ poolMib: undefined }))).toBe(0);
  });
  it('groups by lab with a label for instances without one, largest first', () => {
    const rows = aggregate(
      [run({}), run({ id: 2, user: { id: 11, name: 'Lee', lab: labB }, seconds: 9 * 3600 }), run({ id: 3, user: { id: 12, name: 'Park' } })],
      'lab',
      'No lab',
    );
    expect(rows.map((r) => [r.label, Math.round(r.gpuHours * 100) / 100, r.users])).toEqual([
      ['NLP Lab', 3, 1],
      ['No lab', 1, 1],
      ['Vision Lab', 1, 1],
    ]);
  });
});

describe('buckets and series', () => {
  const report = (instances: InstanceUsage[]): UsageReport => ({
    periodStart: '2026-09-30T15:00:00Z',
    periodEnd: '2026-10-31T15:00:00Z',
    instances,
    gpus: [],
  });
  it('splits a month into Seoul days and a semester into months', () => {
    const days = buckets('2026-09-30T15:00:00Z', '2026-10-31T15:00:00Z');
    expect(days).toHaveLength(31);
    expect(days[0].key).toBe('2026-10-01');
    const months = buckets('2026-08-31T15:00:00Z', '2027-02-28T15:00:00Z');
    expect(months.map((b) => b.key)).toEqual(['2026-09', '2026-10', '2026-11', '2026-12', '2027-01', '2027-02']);
  });
  it('spreads a run over the days it touches', () => {
    // 22:00–02:00 Seoul across midnight on 10-10/10-11, a third of the card
    const s = series(report([run({ startedAt: '2026-10-10T13:00:00Z', endedAt: '2026-10-10T17:00:00Z', seconds: 4 * 3600 })]), 'lab', 'No lab', 'Others');
    expect(s.groups.map((g) => g.label)).toEqual(['Vision Lab']);
    expect(s.values[9][0]).toBeCloseTo(2 / 3); // 10-10, 2 h
    expect(s.values[10][0]).toBeCloseTo(2 / 3); // 10-11, 2 h
  });
  it('folds groups beyond the top six into one "Others" group', () => {
    const many = Array.from({ length: 9 }, (_, n) => run({ id: n, user: { id: n, name: `U${n}`, lab: { id: n, name: `Lab ${n}` } }, seconds: (n + 1) * 3600 }));
    const s = series(report(many), 'lab', 'No lab', 'Others');
    expect(s.groups).toHaveLength(7);
    expect(s.groups[6].label).toBe('Others');
  });
});

describe('lab balance and servers', () => {
  const report: UsageReport = {
    periodStart: '2026-09-30T15:00:00Z',
    periodEnd: '2026-10-31T15:00:00Z',
    gpus: [
      { id: 1, model: 'RTX 3060', poolMib: 12000, server: { id: 100, name: 'gpu1' }, serverLab: labA, seconds: 100 * 3600, offlineSeconds: 10 * 3600 },
      { id: 2, model: 'RTX 2060', poolMib: 8000, server: { id: 200, name: 'gpu2' }, seconds: 100 * 3600, offlineSeconds: 0 },
    ],
    instances: [
      run({}), // Vision Lab on its own server: 1 GPU-h own
      run({ id: 2, user: { id: 11, name: 'Lee', lab: labB } }), // NLP Lab on Vision's server: 1 GPU-h others, 1 elsewhere for NLP
      run({ id: 3, server: { id: 200, name: 'gpu2' }, serverLab: undefined, poolMib: 8000, debitMib: 8000 }), // whole shared card 3 h
    ],
  };
  it('shows what each lab gave and took', () => {
    const rows = labBalance(report, 'Shared servers');
    const vision = rows.find((r) => r.label === 'Vision Lab')!;
    expect(vision.capacity).toBe(90);
    expect(vision.offline).toBe(10);
    expect(vision.own).toBeCloseTo(1);
    expect(vision.others).toBeCloseTo(1);
    expect(vision.idle).toBeCloseTo(88);
    expect(vision.elsewhere).toBeCloseTo(3); // its member used the shared server
    expect(rows.find((r) => r.label === 'NLP Lab')!.elsewhere).toBeCloseTo(1);
    expect(rows[rows.length - 1].label).toBe('Shared servers');
  });
  it('computes allocation utilization per server', () => {
    const rows = serverRows(report);
    expect(rows.map((r) => [r.label, Math.round(r.online), Math.round(r.allocated * 100) / 100])).toEqual([
      ['gpu1', 90, 2],
      ['gpu2', 100, 3],
    ]);
    expect(rows[1].utilization).toBeCloseTo(0.03);
  });
});

describe('CSV', () => {
  it('writes Seoul times in a sortable form', () => {
    expect(kstDateTime('2026-11-29T09:25:00Z')).toBe('2026-11-29 18:25');
    expect(kstDateTime(undefined)).toBe('');
  });
  it('adds a BOM, quotes where needed and defuses formulas in text but not negative numbers', () => {
    const text = toCsv([
      ['name', 'hours'],
      ['=HYPERLINK("x")', -1.23456],
      ['Kim, A', 2],
    ]);
    expect(text.startsWith('﻿')).toBe(true);
    expect(text).toContain(`"'=HYPERLINK(""x"")",-1.235`);
    expect(text).toContain('"Kim, A",2');
    expect(text.endsWith('\r\n')).toBe(true);
  });
});

describe('daysUntil (Seoul days)', () => {
  it('counts whole Seoul days, 0 on the day, negative after', async () => {
    const { fmt } = await import('@caps/shared');
    const at = Date.parse('2026-11-30T15:30:00Z'); // 2026-12-01 00:30 in Seoul
    expect(fmt.daysUntil('2026-12-01', at)).toBe(0);
    expect(fmt.daysUntil('2026-12-15', at)).toBe(14);
    expect(fmt.daysUntil('2026-11-30', at)).toBe(-1);
  });
});
