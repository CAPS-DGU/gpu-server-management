// Usage report: periods, grouping and CSV. The API returns raw rows (instances with their seconds inside the period,
// cards with registered and offline seconds); everything shown on the page is computed here so it can be tested.
//
// Units (also explained on the page):
//   GPU-hours      an instance counts as its share of the card — the memory it takes from the card's pool ÷ the pool —
//                  times its hours inside the period (XDMoD "GPU hours" for slices). A whole card for an hour = 1.
//   instance-hours wall time of instances inside the period.
//   credits        rate × hours inside the period (computed by the API).
import { addDays, gpuHours, kstDate, kstStart, month, type GpuCapacity, type InstanceUsage, type UsageReport } from '@caps/shared';
// Periods, GPU-hours and CSV live in the shared package (the user console's usage statement uses them too)
export {
  addDays,
  daysIn,
  gpuHours,
  isValidPeriod,
  kstDate,
  kstDateTime,
  kstStart,
  presetPeriod,
  previousPeriod,
  saveCsv,
  semesterOf,
  shiftPeriod,
  toCsv,
  type Period,
  type PresetId,
} from '@caps/shared';

const DAY_MS = 24 * 3600 * 1000;

export type GroupBy = 'lab' | 'class' | 'user' | 'server' | 'size';

export type Group = { key: string; label: string; sub?: string };

/** Which group an instance falls in. `none` is the label for instances without one (no lab, no class). */
export function groupOf(i: InstanceUsage, by: GroupBy, none: string): Group {
  switch (by) {
    case 'lab':
      return i.user?.lab ? { key: `lab:${i.user.lab.id}`, label: i.user.lab.name ?? '' } : { key: 'lab:none', label: none };
    case 'class':
      return i.user?.privilege ? { key: `class:${i.user.privilege.id}`, label: i.user.privilege.name ?? '' } : { key: 'class:none', label: none };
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

