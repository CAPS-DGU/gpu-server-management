// Stacked columns of GPU-hours per day or month, one colour per group (top six + others).
// Follows the team's chart rules: thin bars (≤ 24 px) with a 4 px rounded top and a square baseline, a 2 px surface
// gap between segments, hairline grid, a legend, one tooltip per column listing every group (hover and keyboard
// focus), and a table view with the same numbers. Colours are the validated categorical slots in tokens.css.
import { useEffect, useRef, useState } from 'react';
import { fmt, useT } from '@caps/shared';
import type { Bucket, Group, Series } from './usage';

const COLORS = ['var(--series-1)', 'var(--series-2)', 'var(--series-3)', 'var(--series-4)', 'var(--series-5)', 'var(--series-6)'];
const colorOf = (g: Group, n: number) => (g.key === 'others' ? 'var(--series-other)' : COLORS[n % COLORS.length]);

const H = 220;
const M = { top: 8, right: 8, bottom: 26, left: 44 };

/** Clean axis: a step of 1, 2 or 5 × 10ⁿ and a maximum that is a whole number of steps (about four). */
function niceAxis(v: number): { max: number; step: number } {
  if (v <= 0) return { max: 1, step: 0.25 };
  const raw = v / 4;
  const p = 10 ** Math.floor(Math.log10(raw));
  const step = [1, 2, 5, 10].map((m) => m * p).find((s) => s >= raw) ?? 10 * p;
  return { max: Math.ceil(v / step - 1e-9) * step, step };
}

const hours = (v: number) => (v >= 100 ? fmt.number(v) : fmt.number(v, v >= 10 ? 1 : 2));
/** Tick labels without trailing zeros: 0, 0.5, 1, 1.5 */
const tick = (v: number) => String(Math.round(v * 1000) / 1000);

function useWidth() {
  const ref = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(640);
  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    const ro = new ResizeObserver(([e]) => setWidth(Math.max(280, Math.floor(e.contentRect.width))));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  return [ref, width] as const;
}

function bucketLabel(b: Bucket) {
  const [y, m, d] = b.key.split('-');
  return d ? `${Number(m)}/${Number(d)}` : `${y}.${m}`;
}

/** Path of a column segment: rounded top corners only when it is the top of the stack. */
function segment(x: number, y: number, w: number, h: number, roundTop: boolean) {
  const r = roundTop ? Math.min(4, w / 2, h) : 0;
  return `M${x},${y + h}V${y + r}Q${x},${y} ${x + r},${y}H${x + w - r}Q${x + w},${y} ${x + w},${y + r}V${y + h}Z`;
}

export function UsageChart({ buckets, series, unit }: { buckets: Bucket[]; series: Series; unit: string }) {
  const t = useT();
  const [ref, width] = useWidth();
  const [active, setActive] = useState<number | null>(null);
  const plotW = width - M.left - M.right;
  const plotH = H - M.top - M.bottom;
  const stackTotals = series.values.map((row) => row.reduce((a, b) => a + b, 0));
  const { max, step } = niceAxis(Math.max(0, ...stackTotals));
  const band = buckets.length ? plotW / buckets.length : plotW;
  const barW = Math.max(2, Math.min(24, band * 0.7));
  const y = (v: number) => M.top + plotH - (v / max) * plotH;
  const ticks = Array.from({ length: Math.round(max / step) + 1 }, (_, i) => i * step);
  const labelEvery = Math.max(1, Math.ceil(44 / band));

  if (!buckets.length) return null;
  return (
    <div className="usage-chart">
      <ul className="chart-legend" aria-label={t('Legend')}>
        {series.groups.map((g, n) => (
          <li key={g.key}>
            <span className="swatch" style={{ background: colorOf(g, n) }} aria-hidden="true" />
            {g.label}
          </li>
        ))}
      </ul>
      <div ref={ref} className="chart-frame">
        <svg width={width} height={H} role="group" aria-label={t('GPU-hours over time')}>
          {ticks.map((v) => (
            <g key={v}>
              <line x1={M.left} x2={width - M.right} y1={y(v)} y2={y(v)} className="chart-grid" />
              <text x={M.left - 6} y={y(v)} dy="0.32em" textAnchor="end" className="chart-tick">
                {tick(v)}
              </text>
            </g>
          ))}
          {buckets.map((b, i) => {
            const x = M.left + i * band + (band - barW) / 2;
            let base = M.top + plotH;
            const top = series.values[i].reduce((last, v, n) => (v > 0 ? n : last), -1);
            return (
              <g
                key={b.key}
                tabIndex={0}
                role="img"
                aria-label={`${b.key}: ${series.groups.map((g, n) => `${g.label} ${hours(series.values[i][n])}`).join(', ')} ${unit}`}
                onPointerEnter={() => setActive(i)}
                onPointerLeave={() => setActive(null)}
                onFocus={() => setActive(i)}
                onBlur={() => setActive(null)}
                className={active === i ? 'chart-col active' : 'chart-col'}
              >
                <rect x={M.left + i * band} y={M.top} width={band} height={plotH} fill="transparent" />
                {series.values[i].map((v, n) => {
                  if (v <= 0) return null;
                  const h = (v / max) * plotH;
                  base -= h;
                  const gap = n === top ? 0 : 2; // surface gap above every segment but the top one
                  const drawn = Math.max(0, h - gap);
                  if (drawn < 0.5) return null;
                  return <path key={n} d={segment(x, base + gap, barW, drawn, n === top)} fill={colorOf(series.groups[n], n)} />;
                })}
                {i % labelEvery === 0 && (
                  <text x={M.left + i * band + band / 2} y={H - 8} textAnchor="middle" className="chart-tick">
                    {bucketLabel(b)}
                  </text>
                )}
              </g>
            );
          })}
          <line x1={M.left} x2={width - M.right} y1={M.top + plotH} y2={M.top + plotH} className="chart-axis" />
        </svg>
        {active !== null && (
          <div
            className="chart-tooltip"
            style={{ left: Math.min(width - 200, Math.max(0, M.left + active * band + band / 2 - 100)) }}
            role="status"
          >
            <div className="small muted">{buckets[active].key}</div>
            <div>
              <b>{hours(stackTotals[active])}</b> <span className="small muted">{unit}</span>
            </div>
            {series.groups.map((g, n) =>
              series.values[active][n] > 0 ? (
                <div key={g.key} className="row-between small">
                  <span>
                    <span className="line-key" style={{ background: colorOf(g, n) }} aria-hidden="true" />
                    {g.label}
                  </span>
                  <b>{hours(series.values[active][n])}</b>
                </div>
              ) : null,
            )}
          </div>
        )}
      </div>
      <details className="chart-table">
        <summary className="small">{t('Show the numbers as a table')}</summary>
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>{t('Date')}</th>
                {series.groups.map((g) => (
                  <th key={g.key} className="num">{g.label}</th>
                ))}
                <th className="num">{t('Total')}</th>
              </tr>
            </thead>
            <tbody>
              {buckets.map((b, i) => (
                <tr key={b.key}>
                  <td className="nowrap">{b.key}</td>
                  {series.values[i].map((v, n) => (
                    <td key={n} className="num">{v > 0 ? hours(v) : '—'}</td>
                  ))}
                  <td className="num"><b>{hours(stackTotals[i])}</b></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </div>
  );
}
