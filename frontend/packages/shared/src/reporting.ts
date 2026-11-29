// Reporting helpers shared by the admin usage report and the user's usage statement: Seoul days and periods
// (months, semesters), GPU-hours and CSV for spreadsheets.
import type { InstanceUsage } from './api/types';

/** Days are Seoul days (UTC+9, no daylight saving), as everywhere else on the platform. */
const KST_MS = 9 * 3600 * 1000;
const DAY_MS = 24 * 3600 * 1000;

export type Period = { from: string; to: string };
export type PresetId = 'this-month' | 'last-month' | 'this-semester' | 'last-semester' | 'last-30' | 'custom';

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

/** A calendar month (m may run past 1–12; it wraps into the next or previous year). */
export function month(y: number, m: number): Period {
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
