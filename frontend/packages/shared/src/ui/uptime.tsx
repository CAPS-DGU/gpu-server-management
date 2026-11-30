// 90-day history for the service status page, in the style of public status pages: one bar per day per component
// (green: no outage, amber: under 30 minutes, red: 30 minutes or more, grey: no record yet) and the uptime percentage.
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import type { StatusComponent, StatusDay, StatusHistory } from '../api/types';
import * as fmt from '../format';
import { useT } from '../i18n';

/** Signed-in requests also get one row per server */
export function useStatusHistory() {
  return useQuery({
    queryKey: ['status-history'],
    queryFn: () => api.get<StatusHistory>('/api/v1/status/history'),
    refetchInterval: 120_000,
    staleTime: 60_000,
  });
}

export function UptimeRow({ name, component }: { name: string; component: StatusComponent }) {
  const t = useT();
  const days = component.days ?? [];
  const bad = days.filter((d) => d.level === 'MINOR' || d.level === 'MAJOR').length;
  const recorded = days.filter((d) => d.level !== 'NONE').length;
  const pct = component.uptimePct;
  const dayText = (d: StatusDay) => {
    switch (d.level) {
      case 'NONE':
        return t('{date}: no record', { date: fmt.date(d.date) });
      case 'OK':
        return t('{date}: no outage', { date: fmt.date(d.date) });
      default:
        return t('{date}: down {time}', { date: fmt.date(d.date), time: fmt.seconds(d.downSeconds) });
    }
  };
  const summary =
    recorded === 0
      ? t('{name}: no record yet', { name })
      : t('{name}: {pct}% uptime; {bad} of the last {days} days had an outage', { name, pct: pct ?? '—', bad, days: recorded });
  return (
    <div className="uptime-row">
      <div className="row-between uptime-head">
        <span className="uptime-name">{name}</span>
        <span className="small muted num">{pct === null || pct === undefined ? t('No record yet') : t('{pct}% uptime', { pct })}</span>
      </div>
      <div className="uptime-bars" role="img" aria-label={summary}>
        {days.map((d) => (
          <span key={d.date} className={`uptime-bar ${(d.level ?? 'NONE').toLowerCase()}`} title={dayText(d)} />
        ))}
      </div>
    </div>
  );
}

export function UptimeLegend({ days }: { days: number }) {
  const t = useT();
  return (
    <div className="uptime-axis small subtle">
      <span className="uptime-from">{t('{n} days ago', { n: days })}</span>
      <span className="uptime-from-short">{t('{n} days ago', { n: 30 })}</span>
      <span className="row" style={{ gap: 10 }}>
        <span><span className="uptime-key ok" /> {t('No outage')}</span>
        <span><span className="uptime-key minor" /> {t('Under 30 min')}</span>
        <span><span className="uptime-key major" /> {t('30 min or more')}</span>
      </span>
      <span>{t('Today')}</span>
    </div>
  );
}
