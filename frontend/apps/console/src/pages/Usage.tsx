// Usage statement (a tab of Credits): the signed-in user's GPU use in a period.
// Same periods and units as the admin usage report; printable with the user's name, student ID and the period.
import { useMemo } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { ChevronLeft, ChevronRight, Download, Printer } from 'lucide-react';
import {
  Alert,
  Card,
  ErrorAlert,
  Loading,
  Stat,
  TierName,
  api,
  fmt,
  gpuHours,
  isValidPeriod,
  kstDate,
  kstDateTime,
  presetPeriod,
  saveCsv,
  shiftPeriod,
  toCsv,
  useAuth,
  useT,
  type Period,
  type PresetId,
  type UsageReport,
} from '@caps/shared';

const PRESETS: PresetId[] = ['this-month', 'last-month', 'this-semester', 'last-semester', 'last-30', 'custom'];
const h = (v: number) => (v >= 100 ? fmt.number(v) : fmt.number(v, v >= 10 ? 1 : 2));

export function UsageStatement() {
  const t = useT();
  const { me } = useAuth();
  const [params, setParams] = useSearchParams();
  const today = kstDate(Date.now());
  const preset = (PRESETS.includes(params.get('preset') as PresetId) ? params.get('preset') : 'this-month') as PresetId;
  const fallback = presetPeriod(preset, today);
  const period: Period = { from: params.get('from') ?? fallback.from, to: params.get('to') ?? fallback.to };
  const valid = isValidPeriod(period);
  const set = (next: Partial<{ preset: PresetId; from: string; to: string }>) => {
    const m = { preset, ...period, ...next };
    setParams({ preset: m.preset, from: m.from, to: m.to }, { replace: true });
  };
  const report = useQuery({
    queryKey: ['my-usage', period.from, period.to],
    queryFn: () => api.get<UsageReport>('/api/v1/users/me/usage', { from: period.from, to: period.to }),
    enabled: valid,
    placeholderData: (prev) => prev,
  });
  const rows = useMemo(() => report.data?.instances ?? [], [report.data]);
  const sum = useMemo(
    () => rows.reduce((a, i) => ({ g: a.g + gpuHours(i), h: a.h + (i.seconds ?? 0) / 3600, c: a.c + Number(i.credits ?? 0) }), { g: 0, h: 0, c: 0 }),
    [rows],
  );
  const presetLabel: Record<PresetId, string> = {
    'this-month': t('This month'),
    'last-month': t('Last month'),
    'this-semester': t('This semester'),
    'last-semester': t('Last semester'),
    'last-30': t('Last 30 days'),
    custom: t('Custom'),
  };
  const download = () =>
    saveCsv(
      `usage-${me?.studentNo ?? 'me'}-${period.from}_${period.to}.csv`,
      toCsv([
        [t('Instance'), t('Instance tier'), t('GPU server'), t('Started'), t('Ended'), t('Hours in period'), t('GPU-hours'), t('Credits')],
        ...rows.map((i) => [i.sshUsername, i.tier?.name, i.server?.name ?? '', kstDateTime(i.startedAt), kstDateTime(i.endedAt), (i.seconds ?? 0) / 3600, gpuHours(i), Number(i.credits ?? 0)]),
        [t('Total'), '', '', '', '', sum.h, sum.g, sum.c],
      ]),
    );

  return (
    <>
      <div className="card filter-row no-print">
        <div className="filter-group">
          <label className="sr-only" htmlFor="mu-preset">{t('Period')}</label>
          <select id="mu-preset" className="select" style={{ width: 'auto' }} value={preset} onChange={(e) => { const id = e.target.value as PresetId; set(id === 'custom' ? { preset: id } : { preset: id, ...presetPeriod(id, today) }); }}>
            {PRESETS.map((p) => (
              <option key={p} value={p}>{presetLabel[p]}</option>
            ))}
          </select>
          <button type="button" className="btn btn-icon" aria-label={t('Previous period')} onClick={() => set(shiftPeriod(period, preset, -1))}>
            <ChevronLeft size={16} aria-hidden="true" />
          </button>
          <button type="button" className="btn btn-icon" aria-label={t('Next period')} onClick={() => set(shiftPeriod(period, preset, 1))}>
            <ChevronRight size={16} aria-hidden="true" />
          </button>
        </div>
        <div className="filter-group">
          <input type="date" className="input" style={{ width: 'auto' }} aria-label={t('From')} value={period.from} max={period.to} onChange={(e) => e.target.value && set({ preset: 'custom', from: e.target.value })} />
          <span className="muted" aria-hidden="true">–</span>
          <input type="date" className="input" style={{ width: 'auto' }} aria-label={t('To')} value={period.to} min={period.from} onChange={(e) => e.target.value && set({ preset: 'custom', to: e.target.value })} />
        </div>
        <div className="filter-group filter-end">
          <button type="button" className="btn" onClick={() => window.print()} disabled={!report.data}>
            <Printer size={16} aria-hidden="true" /> {t('Print')}
          </button>
          <button type="button" className="btn" onClick={download} disabled={!rows.length}>
            <Download size={16} aria-hidden="true" /> {t('CSV')}
          </button>
        </div>
      </div>

      <section className="card statement-head">
        <dl className="kv">
          <dt>{t('Name')}</dt>
          <dd>{me?.name} <span className="muted mono">{me?.studentNo}</span></dd>
          <dt>{t('Lab')}</dt>
          <dd>{me?.lab?.name ?? t('No lab')}</dd>
          <dt>{t('Period')}</dt>
          <dd>{period.from} – {period.to}</dd>
          {report.data && (
            <>
              <dt>{t('Counted up to')}</dt>
              <dd>{fmt.dateTime(report.data.periodEnd)}</dd>
            </>
          )}
        </dl>
      </section>

      {!valid ? (
        <Alert tone="warn" title={t('Check the period')}>{t('The end must not be before the start, and a report covers at most 400 days.')}</Alert>
      ) : report.isLoading ? (
        <Loading />
      ) : report.error ? (
        <ErrorAlert error={report.error} />
      ) : (
        <div className="stack" style={{ opacity: report.isFetching ? 0.6 : 1 }}>
          <div className="grid-4 kpi-2">
            <Stat label={<span title={t('One GPU for one hour is one GPU-hour.')}>{t('GPU-hours')}</span>} value={h(sum.g)} />
            <Stat label={t('Instance-hours')} value={h(sum.h)} />
            <Stat label={t('Credits used')} value={fmt.number(sum.c, 2)} />
            <Stat label={t('Instances')} value={fmt.number(rows.length)} />
          </div>
          {rows.length === 0 ? (
            <Alert tone="info">{t('No usage in this period.')}</Alert>
          ) : (
            <Card title={t('Instances')} flush>
              <div className="table-wrap">
                <table className="table responsive">
                  <thead>
                    <tr>
                      <th>{t('Instance')}</th>
                      <th>{t('Instance tier')}</th>
                      <th>{t('Started')}</th>
                      <th>{t('Ended')}</th>
                      <th className="num">{t('Hours in period')}</th>
                      <th className="num" title={t('One GPU for one hour is one GPU-hour.')}>{t('GPU-hours')}</th>
                      <th className="num">{t('Credits')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {rows.map((i) => (
                      <tr key={i.id}>
                        <td data-label={t('Instance')}>
                          <Link to={`/instances/${i.id}`} className="mono">{i.sshUsername}</Link>
                          {i.server && <div className="small muted">{i.server.name}</div>}
                        </td>
                        <td data-label={t('Instance tier')}><TierName name={i.tier?.name} /></td>
                        <td data-label={t('Started')} className="small">{kstDateTime(i.startedAt)}</td>
                        <td data-label={t('Ended')} className="small">{i.endedAt ? kstDateTime(i.endedAt) : t('Running')}</td>
                        <td className="num" data-label={t('Hours in period')}>{h((i.seconds ?? 0) / 3600)}</td>
                        <td className="num" data-label={t('GPU-hours')}>{h(gpuHours(i))}</td>
                        <td className="num" data-label={t('Credits')}>{fmt.number(Number(i.credits ?? 0), 2)}</td>
                      </tr>
                    ))}
                  </tbody>
                  <tfoot>
                    <tr>
                      <th scope="row" colSpan={4}>{t('Total')}</th>
                      <td className="num" data-label={t('Hours in period')}><b>{h(sum.h)}</b></td>
                      <td className="num" data-label={t('GPU-hours')}><b>{h(sum.g)}</b></td>
                      <td className="num" data-label={t('Credits')}><b>{fmt.number(sum.c, 2)}</b></td>
                    </tr>
                  </tfoot>
                </table>
              </div>
            </Card>
          )}
          <p className="small muted print-only" style={{ margin: 0 }}>
            {t('Computed from the platform’s records. Times are Seoul time. Not an official certificate of the department.')}
          </p>
        </div>
      )}
    </>
  );
}
