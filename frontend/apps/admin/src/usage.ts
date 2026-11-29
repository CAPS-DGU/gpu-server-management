// Usage report: periods, grouping and CSV. The API returns raw rows (instances with their seconds inside the period,
// cards with registered and offline seconds); everything shown on the page is computed here so it can be tested.
//
// Units (also explained on the page):
//   GPU-hours      an instance counts as its share of the card — the memory it takes from the card's pool ÷ the pool —
//                  times its hours inside the period (XDMoD "GPU hours" for slices). A whole card for an hour = 1.
//   instance-hours wall time of instances inside the period.
//   credits        rate × hours inside the period (computed by the API).
import type { GpuCapacity, InstanceUsage, UsageReport } from '@caps/shared';

/** Days are Seoul days (UTC+9, no daylight saving), as everywhere else on the platform. */
const KST_MS = 9 * 3600 * 1000;
const DAY_MS = 24 * 3600 * 1000;

export type Period = { from: string; to: string };
export type PresetId = 'this-month' | 'last-month' | 'this-semester' | 'last-semester' | 'last-30' | 'custom';
export type GroupBy = 'lab' | 'class' | 'user' | 'server' | 'size';

/** The Seoul date of an instant, YYYY-MM-DD. */
export function kstDate(ms: number): string {
  return new Date(ms + KST_MS).toISOString().slice(0, 10);
}

/** The instant a Seoul date starts. */
export function kstStart(date: string): number {
  return Date.parse(`${date}T00:00:00+09:00`);
}

/** Seoul date and time for spreadsheets, sortable: "2026-11-29 18:25". */
export function kstDateTime(iso: string | null | undefined): string {
  if (!iso) return '';
  return new Date(Date.parse(iso) + KST_MS).toISOString().slice(0, 16).replace('T', ' ');
}

export function addDays(date: string, n: number): string {
  return kstDate(kstStart(date) + n * DAY_MS);
}

export function daysIn({ from, to }: Period): number {
  return Math.round((kstStart(to) - kstStart(from)) / DAY_MS) + 1;
}

const ymd = (y: number, m: number, d: number) => `${y}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
const lastDay = (y: number, m: number) => new Date(Date.UTC(y, m, 0)).getUTCDate(); // m: 1–12

function month(y: number, m: number): Period {
  while (m < 1) { m += 12; y -= 1; }
  while (m > 12) { m -= 12; y += 1; }
  return { from: ymd(y, m, 1), to: ymd(y, m, lastDay(y, m)) };
}

/**
 * Semesters as the university reports them, with the vacation that follows: spring = March–August (1학기 and summer),
 * fall = September–February (2학기 and winter).
 */
export function semesterOf(date: string): Period {
  const [y, m] = date.split('-').map(Number);
  if (m >= 3 && m <= 8) return { from: ymd(y, 3, 1), to: ymd(y, 8, 31) };
  const start = m >= 9 ? y : y - 1;
  return { from: ymd(start, 9, 1), to: ymd(start + 1, 2, lastDay(start + 1, 2)) };
}

export function presetPeriod(id: PresetId, today: string): Period {
  const [y, m] = today.split('-').map(Number);
  switch (id) {
    case 'this-month':
      return { from: ymd(y, m, 1), to: month(y, m).to };
    case 'last-month':
      return month(y, m - 1);
    case 'this-semester':
      return semesterOf(today);
    case 'last-semester':
      return semesterOf(addDays(semesterOf(today).from, -1));
    case 'last-30':
      return { from: addDays(today, -29), to: today };
    default:
      return month(y, m);
  }
}

/** The previous (dir −1) or next (dir 1) period of the same kind: months by month, semesters by semester, others by length. */
export function shiftPeriod(p: Period, preset: PresetId, dir: -1 | 1): Period {
  if (preset === 'this-month' || preset === 'last-month') {
    const [y, m] = p.from.split('-').map(Number);
    return month(y, m + dir);
  }
  if (preset === 'this-semester' || preset === 'last-semester') {
    return semesterOf(dir < 0 ? addDays(p.from, -1) : addDays(p.to, 1));
  }
  const n = daysIn(p);
  return { from: addDays(p.from, dir * n), to: addDays(p.to, dir * n) };
}

/** The period of the same length right before — what the change figures compare against (Azure, GCP). */
export function previousPeriod(p: Period): Period {
  const n = daysIn(p);
  return { from: addDays(p.from, -n), to: addDays(p.from, -1) };
}

export function isValidPeriod(p: Period): boolean {
  return /^\d{4}-\d{2}-\d{2}$/.test(p.from) && /^\d{4}-\d{2}-\d{2}$/.test(p.to) && p.from <= p.to && daysIn(p) <= 400;
}

/** Share of the card × hours. */
export function gpuHours(i: InstanceUsage): number {
  if (!i.poolMib || !i.debitMib) return 0;
  return (Math.min(i.debitMib, i.poolMib) / i.poolMib) * ((i.seconds ?? 0) / 3600);
}

export type Group = { key: string; label: string; sub?: string };

/** Which group an instance falls in. `none` is the label for instances without one (no lab, no class). */
export function groupOf(i: InstanceUsage, by: GroupBy, none: string): Group {
  switch (by) {
    case 'lab':
      return i.user?.lab ? { key: `lab:${i.user.lab.id}`, label: i.user.lab.name ?? '' } : { key: 'lab:none', label: none };
    case 'class':
      return i.user?.roster ? { key: `class:${i.user.roster.id}`, label: i.user.roster.name ?? '' } : { key: 'class:none', label: none };
    case 'user':
      return { key: `user:${i.user?.id}`, label: i.user?.name ?? '', sub: i.user?.studentNo };
    case 'server':
      return i.server ? { key: `server:${i.server.id}`, label: i.server.name ?? '' } : { key: 'server:none', label: none };
    case 'size':
      return { key: `size:${i.tier?.id}`, label: i.tier?.name ?? '' };
  }
}

export type Totals = { gpuHours: number; instanceHours: number; credits: number; instances: number; users: number };
export type Row = Group & Totals;

function sum(list: InstanceUsage[]): Totals {
  const users = new Set<number | undefined>();
  let g = 0;
  let h = 0;
  let c = 0;
  for (const i of list) {
    g += gpuHours(i);
    h += (i.seconds ?? 0) / 3600;
    c += Number(i.credits ?? 0);
    users.add(i.user?.id);
  }
  return { gpuHours: g, instanceHours: h, credits: c, instances: list.length, users: users.size };
}

export function totals(instances: InstanceUsage[]): Totals {
  return sum(instances);
}

/** Rows of the table, largest GPU-hours first. */
export function aggregate(instances: InstanceUsage[], by: GroupBy, none: string): Row[] {
  const groups = new Map<string, { group: Group; list: InstanceUsage[] }>();
  for (const i of instances) {
    const g = groupOf(i, by, none);
    if (!groups.has(g.key)) groups.set(g.key, { group: g, list: [] });
    groups.get(g.key)!.list.push(i);
  }
  return [...groups.values()]
    .map(({ group, list }) => ({ ...group, ...sum(list) }))
    .sort((a, b) => b.gpuHours - a.gpuHours || b.instanceHours - a.instanceHours || a.label.localeCompare(b.label));
}

export type Bucket = { key: string; start: number; end: number };

/** Daily buckets up to 62 days, monthly beyond (Google Cloud's rule). The last bucket ends at the report's end. */
export function buckets(periodStart: string, periodEnd: string): Bucket[] {
  const start = Date.parse(periodStart);
  const end = Date.parse(periodEnd);
  if (!(end > start)) return [];
  const daily = (end - start) / DAY_MS <= 62;
  const out: Bucket[] = [];
  let cursor = start;
  while (cursor < end) {
    const date = kstDate(cursor);
    let next: number;
    if (daily) next = kstStart(addDays(date, 1));
    else {
      const [y, m] = date.split('-').map(Number);
      next = kstStart(month(y, m + 1).from);
    }
    out.push({ key: daily ? date : date.slice(0, 7), start: cursor, end: Math.min(next, end) });
    cursor = next;
  }
  return out;
}

export type Series = { groups: Group[]; values: number[][] };

/**
 * GPU-hours per bucket for the largest `top` groups plus one "others" group (`others` is its label).
 * Groups keep a stable order (by name) so colours follow the group, not its rank.
 */
export function series(report: UsageReport, by: GroupBy, none: string, others: string, top = 6): Series {
  const instances = report.instances ?? [];
  const bs = buckets(report.periodStart ?? '', report.periodEnd ?? '');
  const ranked = aggregate(instances, by, none);
  const shown = ranked.slice(0, ranked.length > top + 1 ? top : top + 1);
  const shownKeys = new Set(shown.map((r) => r.key));
  const groups: Group[] = [...shown].sort((a, b) => a.label.localeCompare(b.label)).map(({ key, label, sub }) => ({ key, label, sub }));
  const hasOthers = ranked.length > shown.length;
  if (hasOthers) groups.push({ key: 'others', label: others });
  const index = new Map(groups.map((g, n) => [g.key, n]));
  const values = bs.map(() => groups.map(() => 0));
  const periodEnd = Date.parse(report.periodEnd ?? '');
  const periodStart = Date.parse(report.periodStart ?? '');
  for (const i of instances) {
    if (!i.poolMib || !i.debitMib || !i.startedAt) continue;
    const share = Math.min(i.debitMib, i.poolMib) / i.poolMib;
    const runStart = Math.max(Date.parse(i.startedAt), periodStart);
    const runEnd = Math.min(i.endedAt ? Date.parse(i.endedAt) : periodEnd, periodEnd);
    const key = groupOf(i, by, none).key;
    const col = index.get(shownKeys.has(key) ? key : 'others');
    if (col === undefined) continue;
    bs.forEach((b, row) => {
      const overlap = Math.min(runEnd, b.end) - Math.max(runStart, b.start);
      if (overlap > 0) values[row][col] += (share * overlap) / 3600000;
    });
  }
  return { groups, values };
}

export type LabBalance = {
  key: string;
  label: string;
  /** Online GPU-hours of the lab's cards (each card counts 1 per hour) */
  capacity: number;
  offline: number;
  own: number;
  others: number;
  idle: number;
  /** What the lab's members used on servers of other labs or without an owner lab */
  elsewhere: number;
};

/**
 * Gave versus took, per lab (the department-meeting table). Servers without an owner lab are one row (`shared`);
 * on them every use counts as "others".
 */
export function labBalance(report: UsageReport, shared: string): LabBalance[] {
  const rows = new Map<string, LabBalance>();
  const row = (key: string, label: string) => {
    if (!rows.has(key)) rows.set(key, { key, label, capacity: 0, offline: 0, own: 0, others: 0, idle: 0, elsewhere: 0 });
    return rows.get(key)!;
  };
  for (const g of report.gpus ?? []) {
    const r = g.serverLab ? row(`lab:${g.serverLab.id}`, g.serverLab.name ?? '') : row('shared', shared);
    r.capacity += Math.max(0, (g.seconds ?? 0) - (g.offlineSeconds ?? 0)) / 3600;
    r.offline += (g.offlineSeconds ?? 0) / 3600;
  }
  for (const i of report.instances ?? []) {
    if (!i.server) continue;
    const h = gpuHours(i);
    const ownerKey = i.serverLab ? `lab:${i.serverLab.id}` : 'shared';
    const owner = i.serverLab ? row(ownerKey, i.serverLab.name ?? '') : row('shared', shared);
    const userLab = i.user?.lab ? `lab:${i.user.lab.id}` : null;
    if (userLab && userLab === ownerKey) owner.own += h;
    else {
      owner.others += h;
      if (userLab && i.user?.lab) row(userLab, i.user.lab.name ?? '').elsewhere += h;
    }
  }
  for (const r of rows.values()) r.idle = Math.max(0, r.capacity - r.own - r.others);
  return [...rows.values()].sort((a, b) => (a.key === 'shared' ? 1 : b.key === 'shared' ? -1 : a.label.localeCompare(b.label)));
}

export type ServerRow = {
  key: string;
  label: string;
  lab?: string;
  cards: string[];
  online: number;
  offline: number;
  allocated: number;
  /** allocated ÷ online, or null when the server was never online in the period */
  utilization: number | null;
};

/** Allocation utilization per GPU server — how much of its cards was handed out while it was online. */
export function serverRows(report: UsageReport): ServerRow[] {
  const rows = new Map<string, ServerRow>();
  for (const g of report.gpus ?? ([] as GpuCapacity[])) {
    const key = `server:${g.server?.id}`;
    if (!rows.has(key)) rows.set(key, { key, label: g.server?.name ?? '', lab: g.serverLab?.name, cards: [], online: 0, offline: 0, allocated: 0, utilization: null });
    const r = rows.get(key)!;
    r.cards.push(g.model ?? '');
    r.online += Math.max(0, (g.seconds ?? 0) - (g.offlineSeconds ?? 0)) / 3600;
    r.offline += (g.offlineSeconds ?? 0) / 3600;
  }
  for (const i of report.instances ?? []) {
    const r = i.server ? rows.get(`server:${i.server.id}`) : undefined;
    if (r) r.allocated += gpuHours(i);
  }
  for (const r of rows.values()) r.utilization = r.online > 0 ? Math.min(1, r.allocated / r.online) : null;
  return [...rows.values()].sort((a, b) => a.label.localeCompare(b.label));
}

/** Relative change, or null when there is nothing to compare with. */
export function change(current: number, previous: number): number | null {
  if (!previous) return null;
  return (current - previous) / previous;
}

type Cell = string | number | null | undefined;

/**
 * CSV for Excel: UTF-8 with BOM, CRLF, quoted where needed. Text cells that start like a formula (= + - @ tab CR) get
 * a leading apostrophe so a spreadsheet does not run them (CSV injection); numbers are left alone.
 */
export function toCsv(rows: Cell[][]): string {
  const cell = (v: Cell) => {
    if (v === null || v === undefined) return '';
    if (typeof v === 'number') return Number.isFinite(v) ? String(Math.round(v * 1000) / 1000) : '';
    let s = v;
    if (/^[=+\-@\t\r]/.test(s)) s = `'${s}`;
    return /[",\r\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  return '﻿' + rows.map((r) => r.map(cell).join(',')).join('\r\n') + '\r\n';
}

export function saveCsv(fileName: string, text: string) {
  const url = URL.createObjectURL(new Blob([text], { type: 'text/csv;charset=utf-8' }));
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
