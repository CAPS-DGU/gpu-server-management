// Service status, public like a cloud provider's status page: is it working now, how did it go over the last 90 days,
// what the operators announced. Signed out it shows only counts and the whole fleet (no server names); signed in it
// adds one row per server and the free seats per size.
import { CheckCircle2, AlertTriangle, XCircle, MinusCircle } from 'lucide-react';
import {
  Card,
  ErrorAlert,
  Loading,
  PageHeader,
  Stat,
  TierName,
  UptimeLegend,
  UptimeRow,
  fmt,
  gpuShortName,
  noticeTone,
  useAuth,
  useNoticeHeading,
  useNoticeText,
  useServiceStatus,
  useStatusHistory,
  useT,
  type Notice,
} from '@caps/shared';
import { useTiers } from '../queries';

export function StatusPage() {
  const t = useT();
  const { status: auth } = useAuth();
  const signedIn = auth === 'signedIn';
  const status = useServiceStatus();
  const history = useStatusHistory();
  const s = status.data?.servers;
  const notices = status.data?.notices ?? [];
  const websiteDown = !!status.error && !status.data;

  const overall = websiteDown
    ? { icon: <XCircle size={22} aria-hidden="true" />, tone: 'danger', text: t('The service cannot be reached') }
    : !s || !s.total
      ? { icon: <MinusCircle size={22} aria-hidden="true" />, tone: 'neutral', text: t('No GPU server is open for instances yet') }
      : (s.online ?? 0) >= s.total
        ? { icon: <CheckCircle2 size={22} aria-hidden="true" />, tone: 'ok', text: t('All systems working') }
        : s.online
          ? { icon: <AlertTriangle size={22} aria-hidden="true" />, tone: 'warn', text: t('Some GPU servers are not responding') }
          : { icon: <XCircle size={22} aria-hidden="true" />, tone: 'danger', text: t('No GPU server is responding') };

  const components = history.data?.components ?? [];
  const nameOf = (key?: string) => (key === 'website' ? t('Website and sign-in') : key === 'gpu' ? t('GPU servers') : key ?? '');
  // Notices that are over: past incidents and maintenance (the ones still shown under "Now" are not repeated)
  const currentIds = new Set(notices.map((n) => n.id));
  const past = (history.data?.incidents ?? []).filter((n) => !currentIds.has(n.id));

  return (
    <>
      <PageHeader
        title={t('Service status')}
        description={t('Whether the website and the GPU servers are working, how they did over the last 90 days, and notices from the operators.')}
      />
      {status.isLoading ? (
        <Loading />
      ) : (
        <div className="stack">
          <section className={`card status-overall ${overall.tone}`} aria-live="polite">
            {overall.icon}
            <div>
              <div className="title">{overall.text}</div>
              <div className="small muted">
                {status.data ? t('Checked {time}', { time: fmt.dateTime(status.data.generatedAt) }) : null}
                {s?.offlineSince ? ` · ${t('Not responding since {time}', { time: fmt.dateTime(s.offlineSince) })}` : ''}
              </div>
            </div>
          </section>

          {notices.length > 0 && (
            <Card title={t('Now')}>
              <NoticeList notices={notices} />
            </Card>
          )}

          <Card title={t('Last 90 days')}>
            {history.isLoading ? (
              <Loading />
            ) : history.error ? (
              <ErrorAlert error={history.error} />
            ) : (
              <>
                {components.map((c) => (
                  <UptimeRow key={c.key} name={nameOf(c.key)} component={c} />
                ))}
                {signedIn && (history.data?.servers ?? []).length > 0 && (
                  <div className="uptime-servers">
                    <div className="small muted" style={{ margin: '18px 0 8px' }}>{t('Each GPU server')}</div>
                    {(history.data?.servers ?? []).map((c) => (
                      <UptimeRow key={c.key} name={c.name ?? ''} component={c} />
                    ))}
                  </div>
                )}
                <UptimeLegend days={history.data?.components?.[0]?.days?.length ?? 90} />
                <p className="small muted" style={{ margin: '10px 0 0' }}>
                  {t('A GPU server counts as down while it does not report; the website while the backend is not running. Days before records began are grey.')}
                </p>
              </>
            )}
          </Card>

          {signedIn && <Seats servers={s} />}

          <Card title={t('Past incidents')}>
            {past.length === 0 ? (
              <p className="muted" style={{ margin: 0 }}>{t('No incidents in the last 90 days.')}</p>
            ) : (
              <NoticeList notices={past} />
            )}
          </Card>
        </div>
      )}
    </>
  );
}

function NoticeList({ notices }: { notices: Notice[] }) {
  const t = useT();
  const heading = useNoticeHeading();
  const text = useNoticeText();
  return (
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
  );
}

/** What can start now, per choice (signed in: the choices this user can make) */
function Seats({ servers }: { servers?: { online?: number; total?: number; maintenance?: number } }) {
  const t = useT();
  const tiers = useTiers();
  const groups = tiers.data?.tiers ?? [];
  const options = groups.flatMap((g) => g.options ?? []);
  const startable = options.filter((o) => o.state === 'AVAILABLE').length;
  return (
    <>
      <div className="grid-3 kpi-2">
        <Stat label={t('GPU servers responding')} value={servers ? `${servers.online ?? 0} / ${servers.total ?? 0}` : '—'} />
        <Stat label={t('In maintenance')} value={servers ? String(servers.maintenance ?? 0) : '—'} hint={t('Not taking new instances')} />
        <Stat label={t('Choices you can start now')} value={tiers.data ? `${startable} / ${options.length}` : '—'} hint={t('Instance tier and GPU memory')} />
      </div>
      {options.length > 0 && (
        <Card title={t('Room by instance tier')} flush>
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Choice')}</th>
                  <th>{t('Card')}</th>
                  <th className="num">{t('Can start now')}</th>
                </tr>
              </thead>
              <tbody>
                {options.map((x) => (
                  <tr key={x.id}>
                    <td data-label={t('Choice')}><TierName name={x.name} color={x.color} /></td>
                    <td data-label={t('Card')} className="muted">
                      {x.hint?.model ? `${(x.hint.cards ?? 1) > 1 ? `${x.hint.cards} × ` : ''}${gpuShortName(x.hint.model)}` : '—'}
                    </td>
                    <td className="num" data-label={t('Can start now')}>
                      {x.state === 'AVAILABLE' ? x.room : x.state === 'FULL' ? <span className="muted">{t('In use right now')}</span> : <span className="muted">{t('No server for this yet')}</span>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
      )}
    </>
  );
}
