// Usage report for department meetings, lab reports and the TF: one period for the whole page, KPIs with the change
// against the period before, GPU-hours over time by group, the same grouping as a table, what each lab gave and took,
// and how much of each GPU server was handed out. CSV downloads and a print layout for the meeting.
import { useMemo } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { ChevronLeft, ChevronRight, Download, Printer } from 'lucide-react';
import { Alert, Card, ErrorAlert, Loading, PageHeader, Stat, api, fmt, instanceStatus, type UsageReport, useT } from '@caps/shared';
import {
  aggregate,
  buckets,
  change,
  gpuHours,
  isValidPeriod,
  kstDate,
  kstDateTime,
  labBalance,
  presetPeriod,
  previousPeriod,
  saveCsv,
  series,
  serverRows,
  shiftPeriod,
  toCsv,
  totals,
  type GroupBy,
  type Period,
  type PresetId,
} from '../usage';
import { UsageChart } from '../usage-chart';

const PRESETS: PresetId[] = ['this-month', 'last-month', 'this-semester', 'last-semester', 'last-30', 'custom'];
const GROUPS: GroupBy[] = ['lab', 'class', 'user', 'server', 'size'];

const fetchReport = (p: Period) => api.get<UsageReport>('/api/v1/admin/reports/usage', { from: p.from, to: p.to });
const h = (v: number) => (v >= 100 ? fmt.number(v) : fmt.number(v, v >= 10 ? 1 : 2));

export function UsagePage() {
  const t = useT();
  const [params, setParams] = useSearchParams();
  const today = kstDate(Date.now());
  const preset = (PRESETS.includes(params.get('preset') as PresetId) ? params.get('preset') : 'this-month') as PresetId;
  const fallback = presetPeriod(preset, today);
  const period: Period = { from: params.get('from') ?? fallback.from, to: params.get('to') ?? fallback.to };
  const valid = isValidPeriod(period);
  const by = (GROUPS.includes(params.get('by') as GroupBy) ? params.get('by') : 'lab') as GroupBy;

  const set = (next: Partial<{ preset: PresetId; from: string; to: string; by: GroupBy }>) => {
    const merged = { preset, ...period, by, ...next };
    setParams({ preset: merged.preset, from: merged.from, to: merged.to, by: merged.by }, { replace: true });
  };
  const choosePreset = (id: PresetId) => (id === 'custom' ? set({ preset: id }) : set({ preset: id, ...presetPeriod(id, today) }));

  const report = useQuery({ queryKey: ['usage', period.from, period.to], queryFn: () => fetchReport(period), enabled: valid, placeholderData: (prev) => prev });
  const prev = previousPeriod(period);
  const before = useQuery({ queryKey: ['usage', prev.from, prev.to], queryFn: () => fetchReport(prev), enabled: valid });

  const presetLabel: Record<PresetId, string> = {
    'this-month': t('This month'),
    'last-month': t('Last month'),
    'this-semester': t('This semester'),
    'last-semester': t('Last semester'),
    'last-30': t('Last 30 days'),
    custom: t('Custom'),
  };
  const groupLabel: Record<GroupBy, string> = { lab: t('Lab'), class: t('Privilege (class, project)'), user: t('User'), server: t('GPU server'), size: t('Instance tier') };
  const chartTitle: Record<GroupBy, string> = {
    lab: t('GPU-hours by lab'),
    class: t('GPU-hours by class'),
    user: t('GPU-hours by user'),
    server: t('GPU-hours by GPU server'),
    size: t('GPU-hours by choice'),
  };
  const tableTitle: Record<GroupBy, string> = { lab: t('By lab'), class: t('By class'), user: t('By user'), server: t('By GPU server'), size: t('By choice') };
  const none: Record<GroupBy, string> = { lab: t('No lab'), class: t('No privilege'), user: '—', server: t('Not placed'), size: '—' };

  const data = report.data;
  const instances = useMemo(() => data?.instances ?? [], [data]);
  const sum = useMemo(() => totals(instances), [instances]);
  const sumBefore = useMemo(() => totals(before.data?.instances ?? []), [before.data]);
  const rows = useMemo(() => aggregate(instances, by, none[by]), [instances, by, t]); // none[by] changes only with the language
  const chart = useMemo(() => (data ? series(data, by, none[by], t('Others')) : null), [data, by, t]);
  const chartBuckets = useMemo(() => (data ? buckets(data.periodStart ?? '', data.periodEnd ?? '') : []), [data]);
  const labs = useMemo(() => (data ? labBalance(data, t('Servers without an owner lab')) : []), [data, t]);
  const servers = useMemo(() => (data ? serverRows(data) : []), [data]);
  const notStarted = (data?.notStarted ?? []).reduce((n, r) => n + (r.count ?? 0), 0);

  const delta = (cur: number, old: number) => {
    const c = before.data ? change(cur, old) : null;
    if (c === null) return t('No earlier data to compare');
    const pct = `${c >= 0 ? '+' : '−'}${fmt.number(Math.abs(c) * 100)}%`;
    return t('{change} vs the {days} days before', { change: pct, days: fmt.number((Date.parse(`${period.to}T00:00:00+09:00`) - Date.parse(`${period.from}T00:00:00+09:00`)) / 86400000 + 1) });
  };

  const fileBase = `usage-${period.from}_${period.to}`;
  const downloadTable = () =>
    saveCsv(
      `${fileBase}-by-${by}.csv`,
      toCsv([
        [groupLabel[by], ...(by === 'user' ? [t('Student ID')] : []), t('GPU-hours'), t('Instance-hours'), t('Credits'), t('Instances'), ...(by === 'user' ? [] : [t('Users')])],
        ...rows.map((r) => [r.label, ...(by === 'user' ? [r.sub ?? ''] : []), r.gpuHours, r.instanceHours, r.credits, r.instances, ...(by === 'user' ? [] : [r.users])]),
      ]),
    );
  const downloadRecords = () =>
    saveCsv(
      `${fileBase}-instances.csv`,
      toCsv([
        [t('Instance'), t('Student ID'), t('Name'), t('Lab'), t('Privilege'), t('Instance tier'), t('GPU server'), t('Owner lab'), t('Started'), t('Ended'), t('Hours in period'), t('GPU-hours'), t('Credits'), t('Status')],
        ...instances.map((i) => [
          i.sshUsername,
          i.user?.studentNo,
          i.user?.name,
          i.user?.lab?.name ?? '',
          i.user?.privilege?.name ?? '',
          i.tier?.name,
          i.server?.name ?? '',
          i.serverLab?.name ?? '',
          kstDateTime(i.startedAt),
          kstDateTime(i.endedAt),
          (i.seconds ?? 0) / 3600,
          gpuHours(i),
          Number(i.credits ?? 0),
          instanceStatus(i.status).label,
        ]),
      ]),
    );

  return (
    <>
      <PageHeader
        title={t('Usage report')}
        description={t('How much the shared GPUs were used, by whom, and how much of each GPU server was handed out — for department meetings and lab reports.')}
        actions={
          <div className="no-print" style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
            <button type="button" className="btn" onClick={() => window.print()} disabled={!data}>
              <Printer size={16} aria-hidden="true" /> {t('Print')}
            </button>
            <button type="button" className="btn" onClick={downloadRecords} disabled={!instances.length}>
              <Download size={16} aria-hidden="true" /> {t('Instance records (CSV)')}
            </button>
          </div>
        }
      />

      <div className="card filter-row no-print">
        <div className="filter-group">
          <label className="sr-only" htmlFor="us-preset">{t('Period')}</label>
          <select id="us-preset" className="select" style={{ width: 'auto' }} value={preset} onChange={(e) => choosePreset(e.target.value as PresetId)}>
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
          <label className="small muted" htmlFor="us-by">{t('Group by')}</label>
          <select id="us-by" className="select" style={{ width: 'auto' }} value={by} onChange={(e) => set({ by: e.target.value as GroupBy })}>
            {GROUPS.map((g) => (
              <option key={g} value={g}>{groupLabel[g]}</option>
            ))}
          </select>
        </div>
      </div>

      <p className="small muted" style={{ margin: '8px 0 16px' }}>
        {t('{from} to {to}, Seoul time, both days included.', { from: period.from, to: period.to })}{' '}
        {data && t('Counted up to {time}.', { time: fmt.dateTime(data.periodEnd) })}
      </p>

      {!valid ? (
        <Alert tone="warn" title={t('Check the period')}>{t('The end must not be before the start, and a report covers at most 400 days.')}</Alert>
      ) : report.isLoading ? (
        <Loading />
      ) : report.error ? (
        <ErrorAlert error={report.error} />
      ) : (
        <div style={{ opacity: report.isFetching ? 0.6 : 1, transition: 'opacity .15s' }}>
          <div className="grid-4 kpi-2">
            <Stat label={t('GPU-hours')} value={h(sum.gpuHours)} hint={delta(sum.gpuHours, sumBefore.gpuHours)} />
            <Stat label={t('Instance-hours')} value={h(sum.instanceHours)} hint={delta(sum.instanceHours, sumBefore.instanceHours)} />
            <Stat label={t('Credits used')} value={fmt.number(sum.credits, 2)} hint={delta(sum.credits, sumBefore.credits)} />
            <Stat label={t('Active users')} value={fmt.number(sum.users)} hint={t('{n} instances', { n: fmt.number(sum.instances) })} />
          </div>
          {notStarted > 0 && (
            <p className="small muted" style={{ marginTop: 8 }}>
              {t('{n} requests could not start for lack of room. The console does not let people ask while every choice is in use, so real demand was higher.', { n: notStarted })}
            </p>
          )}

          {instances.length === 0 ? (
            <div style={{ marginTop: 16 }}>
              <Alert tone="info" title={t('No usage in this period')}>{t('No instance ran between these dates. Choose another period.')}</Alert>
            </div>
          ) : (
            <>
              <div style={{ marginTop: 16 }}>
                <Card title={chartTitle[by]}>
                  {chart && <UsageChart buckets={chartBuckets} series={chart} unit={t('GPU-hours')} />}
                </Card>
              </div>

              <div style={{ marginTop: 16 }}>
                <Card
                  title={tableTitle[by]}
                  actions={
                    <button type="button" className="btn btn-sm no-print" onClick={downloadTable}>
                      <Download size={14} aria-hidden="true" /> {t('CSV')}
                    </button>
                  }
                  flush
                >
                  <div className="table-wrap">
                    <table className="table responsive">
                      <thead>
                        <tr>
                          <th>{groupLabel[by]}</th>
                          <th className="num">{t('GPU-hours')}</th>
                          <th className="num">{t('Share')}</th>
                          <th className="num">{t('Instance-hours')}</th>
                          <th className="num">{t('Credits')}</th>
                          <th className="num">{t('Instances')}</th>
                          {by !== 'user' && <th className="num">{t('Users')}</th>}
                        </tr>
                      </thead>
                      <tbody>
                        {rows.map((r) => (
                          <tr key={r.key}>
                            <td data-label={groupLabel[by]}>
                              {r.label} {r.sub && <span className="small muted">{r.sub}</span>}
                            </td>
                            <td className="num" data-label={t('GPU-hours')}><b>{h(r.gpuHours)}</b></td>
                            <td className="num" data-label={t('Share')}>{sum.gpuHours ? fmt.percent((r.gpuHours / sum.gpuHours) * 100) : '—'}</td>
                            <td className="num" data-label={t('Instance-hours')}>{h(r.instanceHours)}</td>
                            <td className="num" data-label={t('Credits')}>{fmt.number(r.credits, 2)}</td>
                            <td className="num" data-label={t('Instances')}>{r.instances}</td>
                            {by !== 'user' && <td className="num" data-label={t('Users')}>{r.users}</td>}
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </Card>
              </div>
            </>
          )}

          <div style={{ marginTop: 16 }}>
            <Card title={t('What each lab gave and used')} flush>
              <p className="small muted" style={{ padding: '12px 18px 0', margin: 0 }}>
                {t('Capacity is the time the lab’s GPU servers were online, one GPU-hour per card per hour. “Used by others” is use by people from other labs, classes or without a lab. “Used elsewhere” is what the lab’s members used on other servers.')}
              </p>
              {labs.length === 0 ? (
                <p className="small muted" style={{ padding: 18, margin: 0 }}>{t('No lab has a GPU server or usage in this period.')}</p>
              ) : (
                <div className="table-wrap">
                  <table className="table responsive">
                    <thead>
                      <tr>
                        <th>{t('Lab')}</th>
                        <th className="num">{t('Capacity')}</th>
                        <th className="num">{t('Own use')}</th>
                        <th className="num">{t('Used by others')}</th>
                        <th className="num">{t('Idle')}</th>
                        <th className="num">{t('Offline')}</th>
                        <th className="num">{t('Used elsewhere')}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {labs.map((l) => (
                        <tr key={l.key}>
                          <td data-label={t('Lab')}>{l.label}</td>
                          <td className="num" data-label={t('Capacity')}>{l.capacity || l.offline ? h(l.capacity) : '—'}</td>
                          <td className="num" data-label={t('Own use')}>{l.key === 'shared' ? '—' : h(l.own)}</td>
                          <td className="num" data-label={t('Used by others')}>{h(l.others)}</td>
                          <td className="num" data-label={t('Idle')}>{l.capacity ? h(l.idle) : '—'}</td>
                          <td className="num" data-label={t('Offline')}>{l.offline ? h(l.offline) : '—'}</td>
                          <td className="num" data-label={t('Used elsewhere')}>{l.key === 'shared' ? '—' : h(l.elsewhere)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </Card>
          </div>

          <div style={{ marginTop: 16 }}>
            <Card title={t('GPU servers')} flush>
              <p className="small muted" style={{ padding: '12px 18px 0', margin: 0 }}>
                {t('Allocation is the share of the cards handed out to instances while the server was online. It is not how busy the GPU was: instances on one card share its compute.')}
              </p>
              {servers.length === 0 ? (
                <p className="small muted" style={{ padding: 18, margin: 0 }}>{t('No GPU server is open for instances.')}</p>
              ) : (
                <div className="table-wrap">
                  <table className="table responsive">
                    <thead>
                      <tr>
                        <th>{t('GPU server')}</th>
                        <th>{t('GPU')}</th>
                        <th className="num">{t('Online hours')}</th>
                        <th className="num">{t('Offline hours')}</th>
                        <th className="num">{t('Allocated GPU-hours')}</th>
                        <th style={{ minWidth: 160 }}>{t('Allocation')}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {servers.map((s) => (
                        <tr key={s.key}>
                          <td data-label={t('GPU server')}>
                            {s.label} <div className="small muted">{s.lab ?? t('No owner lab')}</div>
                          </td>
                          <td data-label={t('GPU')} className="small">{s.cards.join(', ')}</td>
                          <td className="num" data-label={t('Online hours')}>{h(s.online)}</td>
                          <td className="num" data-label={t('Offline hours')}>{s.offline ? h(s.offline) : '—'}</td>
                          <td className="num" data-label={t('Allocated GPU-hours')}>{h(s.allocated)}</td>
                          <td data-label={t('Allocation')}>
                            {s.utilization === null ? (
                              <span className="subtle">—</span>
                            ) : (
                              <div className="alloc">
                                <div className="alloc-track" aria-hidden="true">
                                  <div className="alloc-fill" style={{ width: `${Math.max(1, s.utilization * 100)}%` }} />
                                </div>
                                <span className="num">{fmt.percent(s.utilization * 100)}</span>
                              </div>
                            )}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </Card>
          </div>

          <section className="card usage-notes" style={{ marginTop: 16 }}>
            <h2 className="small" style={{ fontWeight: 600 }}>{t('How the numbers are counted')}</h2>
            <ul className="small">
              <li>{t('GPU-hours: an instance counts as its share of the card (the GPU memory it takes from the card, including the card’s margin, divided by what the card can hand out) times its hours. A whole card for one hour is one GPU-hour, so different cards add up.')}</li>
              <li>{t('Instance-hours: how long instances ran inside the period, whatever their tier.')}</li>
              <li>{t('Credits: each instance’s hourly price times its hours inside the period. Credits are settled when an instance ends, so a running instance shows what it has used so far.')}</li>
              <li>{t('Privilege: the class or project whose monthly credits the person gets (the largest, if several). Lab: the account’s lab now.')}</li>
              <li>{t('Offline time starts at the server’s last report. Only servers open for instances now are counted as capacity; earlier status changes are not recorded.')}</li>
            </ul>
          </section>
        </div>
      )}
    </>
  );
}

