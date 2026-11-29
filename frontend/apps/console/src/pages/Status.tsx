// Service status: are the GPU servers answering, how many seats are free per size, and what the operators announced.
// The same notices appear as banners on every page; here they are all listed, including dismissed ones.
import { CheckCircle2, AlertTriangle, XCircle, MinusCircle } from 'lucide-react';
import { Card, ErrorAlert, Loading, PageHeader, Stat, TierName, fmt, noticeTone, useNoticeHeading, useNoticeText, useServiceStatus, useT } from '@caps/shared';
import { useTiers } from '../queries';

export function StatusPage() {
  const t = useT();
  const status = useServiceStatus();
  const tiers = useTiers();
  const heading = useNoticeHeading();
  const text = useNoticeText();
  const s = status.data?.servers;
  const notices = status.data?.notices ?? [];

  const overall = !s || !s.total
    ? { icon: <MinusCircle size={22} aria-hidden="true" />, tone: 'neutral', text: t('No GPU server is open for instances yet') }
    : (s.online ?? 0) >= s.total
      ? { icon: <CheckCircle2 size={22} aria-hidden="true" />, tone: 'ok', text: t('All GPU servers are responding') }
      : s.online
        ? { icon: <AlertTriangle size={22} aria-hidden="true" />, tone: 'warn', text: t('Some GPU servers are not responding') }
        : { icon: <XCircle size={22} aria-hidden="true" />, tone: 'danger', text: t('No GPU server is responding') };

  return (
    <>
      <PageHeader title={t('Service status')} description={t('Whether the GPU servers are answering, how many seats are free, and notices from the operators. Updated every minute.')} />
      {status.isLoading ? (
        <Loading />
      ) : status.error ? (
        <ErrorAlert error={status.error} />
      ) : (
        <div className="stack">
          <section className={`card status-overall ${overall.tone}`} aria-live="polite">
            {overall.icon}
            <div>
              <div className="title">{overall.text}</div>
              <div className="small muted">
                {t('Checked {time}', { time: fmt.dateTime(status.data?.generatedAt) })}
                {s?.offlineSince ? ` · ${t('Not responding since {time}', { time: fmt.dateTime(s.offlineSince) })}` : ''}
              </div>
            </div>
          </section>

          <div className="grid-3 kpi-2">
            <Stat label={t('GPU servers responding')} value={s ? `${s.online ?? 0} / ${s.total ?? 0}` : '—'} />
            <Stat label={t('In maintenance')} value={s ? String(s.maintenance ?? 0) : '—'} hint={t('Not taking new instances')} />
            <Stat
              label={t('Free seats')}
              value={tiers.data ? String((tiers.data.tiers ?? []).reduce((n, x) => n + (x.availableSlots ?? 0), 0)) : '—'}
              hint={t('All sizes you can choose')}
            />
          </div>

          {(tiers.data?.tiers ?? []).length > 0 && (
            <Card title={t('Seats by size')} flush>
              <div className="table-wrap">
                <table className="table responsive">
                  <thead>
                    <tr>
                      <th>{t('Size')}</th>
                      <th>{t('GPU memory')}</th>
                      <th className="num">{t('Free seats')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(tiers.data?.tiers ?? []).map((x) => (
                      <tr key={x.id}>
                        <td data-label={t('Size')}><TierName name={x.name} color={x.color} /></td>
                        <td data-label={t('GPU memory')}>{fmt.mib(x.usableMib)}</td>
                        <td className="num" data-label={t('Free seats')}>
                          {(x.totalSlots ?? 0) === 0 ? <span className="muted">{t('No GPU server online')}</span> : `${x.availableSlots ?? 0} / ${x.totalSlots}`}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </Card>
          )}

          <Card title={t('Notices')}>
            {notices.length === 0 ? (
              <p className="muted" style={{ margin: 0 }}>{t('No notices right now.')}</p>
            ) : (
              <ul className="notice-list">
                {notices.map((n) => (
                  <li key={n.id} className={`notice-item ${noticeTone(n)}`}>
                    <div className="notice-kind">{heading(n)}</div>
                    <div className="title">{text(n).title}</div>
                    {text(n).body && <p style={{ whiteSpace: 'pre-line', margin: '4px 0 0' }}>{text(n).body}</p>}
                    <div className="small subtle" style={{ marginTop: 4 }}>{t('Updated {time}', { time: fmt.dateTime(n.updatedAt) })}</div>
                  </li>
                ))}
              </ul>
            )}
          </Card>
        </div>
      )}
    </>
  );
}
