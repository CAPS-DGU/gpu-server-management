// Formatting for sizes, money (credits), dates and durations. Locale-aware through Intl.
import { currentLocale, translate as t } from './i18n';

const intlLocale = () => (currentLocale() === 'ko' ? 'ko-KR' : 'en-US');

/** MiB → "4 GiB", "3.5 GiB", "512 MiB". */
export function mib(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  if (Math.abs(value) < 1024) return `${Math.round(value).toLocaleString(intlLocale())} MiB`;
  const gib = value / 1024;
  const digits = Number.isInteger(Math.round(gib * 10) / 10) ? 0 : 1;
  return `${gib.toLocaleString(intlLocale(), { maximumFractionDigits: digits, minimumFractionDigits: digits })} GiB`;
}

/** GPU memory as the menus name it: MiB → "2 GB", "0.6 GB", "512 MB" (one unit family on screen). */
export function gpuMem(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  if (Math.abs(value) < 100) return `${Math.round(value).toLocaleString(intlLocale())} MB`;
  const g = value / 1024;
  const digits = Number.isInteger(Math.round(g * 10) / 10) ? 0 : 1;
  return `${g.toLocaleString(intlLocale(), { maximumFractionDigits: digits, minimumFractionDigits: digits })} GB`;
}

/** GB (disk quotas are whole GB). */
export function gb(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  return `${value.toLocaleString(intlLocale())} GB`;
}

export function number(value: number | null | undefined, digits = 0): string {
  if (value === null || value === undefined) return '—';
  return value.toLocaleString(intlLocale(), { minimumFractionDigits: digits, maximumFractionDigits: digits });
}

/** Credits with up to two decimals: "12", "0.25". */
export function credits(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  return value.toLocaleString(intlLocale(), { maximumFractionDigits: 2 });
}

export function percent(value: number | null | undefined, digits = 0): string {
  if (value === null || value === undefined) return '—';
  return `${value.toLocaleString(intlLocale(), { maximumFractionDigits: digits })}%`;
}

export function dateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  return new Intl.DateTimeFormat(intlLocale(), { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(iso));
}

/** A moment that is usually near, for list rows: the time alone when it falls today ("3:16 PM", kept on one line),
 *  the date and time otherwise. */
export function timeOrDateTime(iso: string | null | undefined, now = Date.now()): string {
  if (!iso) return '—';
  const at = new Date(iso);
  if (at.toDateString() !== new Date(now).toDateString()) return dateTime(iso);
  return new Intl.DateTimeFormat(intlLocale(), { timeStyle: 'short' }).format(at).replace(/\s/g, '\u00a0');
}

/** A span of time, the date written once when both ends are on the same day: "Nov 30, 2026, 3:38 – 3:39 PM". */
export function dateTimeRange(startIso: string | null | undefined, endIso: string | null | undefined): string {
  if (!startIso) return '—';
  if (!endIso) return dateTime(startIso);
  const f = new Intl.DateTimeFormat(intlLocale(), { dateStyle: 'medium', timeStyle: 'short' });
  return f.formatRange(new Date(startIso), new Date(endIso));
}

export function date(iso: string | null | undefined): string {
  if (!iso) return '—';
  return new Intl.DateTimeFormat(intlLocale(), { dateStyle: 'medium' }).format(new Date(iso));
}

/** "3 min ago", "in 2 days". */
export function relative(iso: string | null | undefined, now = Date.now()): string {
  if (!iso) return '—';
  const diff = (new Date(iso).getTime() - now) / 1000;
  const abs = Math.abs(diff);
  const rtf = new Intl.RelativeTimeFormat(intlLocale(), { numeric: 'auto' });
  if (abs < 45) return t('just now');
  if (abs < 3600) return rtf.format(Math.round(diff / 60), 'minute');
  if (abs < 86400) return rtf.format(Math.round(diff / 3600), 'hour');
  if (abs < 86400 * 30) return rtf.format(Math.round(diff / 86400), 'day');
  return date(iso);
}

/** Elapsed time between two instants: "2h 14m", "35m", "40s". */
export function duration(fromIso: string | null | undefined, toIso?: string | null, now = Date.now()): string {
  if (!fromIso) return '—';
  const end = toIso ? new Date(toIso).getTime() : now;
  let s = Math.max(0, Math.floor((end - new Date(fromIso).getTime()) / 1000));
  const d = Math.floor(s / 86400);
  s -= d * 86400;
  const h = Math.floor(s / 3600);
  s -= h * 3600;
  const m = Math.floor(s / 60);
  if (d > 0) return t('{d}d {h}h', { d, h });
  if (h > 0) return t('{h}h {m}m', { h, m });
  if (m > 0) return t('{m}m', { m });
  return t('{s}s', { s });
}

/** A length of time given in seconds: "10h 40m", "42s". */
export function seconds(total: number | null | undefined): string {
  if (total === null || total === undefined) return '—';
  return duration(new Date(0).toISOString(), new Date(Math.max(0, total) * 1000).toISOString());
}

/** "1 credit/hour", "2.5 credits/hour". */
export function creditsPerHour(value: number | null | undefined, short = false): string {
  if (value === null || value === undefined) return '—';
  const v = credits(value);
  if (short) return value === 1 ? t('{v} credit/h', { v }) : t('{v} credits/h', { v });
  return value === 1 ? t('{v} credit/hour', { v }) : t('{v} credits/hour', { v });
}

/** "1 seat", "3 seats": English plural forms (a locale table can map both). */
export function plural(n: number, one: string, many: string): string {
  return t(n === 1 ? one : many, { n });
}

/** Whole days from today (Seoul) until a Seoul date (YYYY-MM-DD): 0 on the day itself, negative after it. */
export function daysUntil(date: string, now = Date.now()): number {
  const today = new Date(now + 9 * 3600 * 1000).toISOString().slice(0, 10);
  return Math.round((Date.parse(`${date}T00:00:00Z`) - Date.parse(`${today}T00:00:00Z`)) / 86400000);
}

/** The Seoul date n days from today, YYYY-MM-DD. */
export function kstDateAfterDays(n: number, now = Date.now()): string {
  return new Date(now + 9 * 3600 * 1000 + n * 86400000).toISOString().slice(0, 10);
}
