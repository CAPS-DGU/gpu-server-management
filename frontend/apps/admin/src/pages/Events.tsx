import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Activity } from 'lucide-react';
import { Badge, EmptyState, ErrorAlert, Loading, PageHeader, Pagination, endReasonAdmin, eventType, fmt, translate, type AdminEvent, type EventType, useT } from '@caps/shared';
import { useEvents, useNodes } from '../queries';

const TYPES: EventType[] = ['INSTANCE_START_FAILED', 'INSTANCE_TERMINATED', 'INSTANCE_LOST', 'INSTANCE_REJECTED', 'INSTANCE_FORCE_STOPPED', 'NODE_OFFLINE', 'NODE_ONLINE', 'NODE_CONNECTED', 'NODE_CALIBRATED', 'NODE_CALIBRATION_FAILED', 'NODE_UPDATE_STARTED', 'NODE_UPDATED', 'NODE_UPDATE_FAILED', 'RUNNER_RELEASE_APPROVED', 'CREDIT_LOW', 'CREDIT_STOPPED', 'USER_DELETED', 'USER_SIGNUP_REQUESTED', 'SIGNIN_PAUSED', 'SSH_KEY_EXPIRING', 'SSH_KEY_EXPIRED', 'LAB_CREDIT_LOW', 'LAB_LIMIT_LOW', 'LAB_CREDIT_STOPPED', 'LAB_INVITED', 'LAB_MEMBER_REMOVED'];

/** The event's stored details. The API sends a JSON object (its schema says string), so accept both. */
function payloadOf(e: AdminEvent): any {
  const raw: unknown = e.payload;
  if (!raw) return null;
  if (typeof raw !== 'string') return raw;
  try {
    return JSON.parse(raw);
  } catch {
    return null;
  }
}

/** Details for administrators: the runner's message or the measured values stored with the event. */
function detail(e: AdminEvent) {
  const p = payloadOf(e);
  if (!p) return null;
  try {
    if (e.type === 'USER_DELETED') {
      const what = `${fmt.plural(Number(p.instances ?? 0), '{n} instance record', '{n} instance records')} · ${fmt.plural(Number(p.homes ?? 0), '{n} home', '{n} homes')}`;
      return p.adminName ? `${translate('by {name}', { name: String(p.adminName) })} · ${what}` : what;
    }
    if (e.type === 'RUN_TIME_WARNING' || e.type === 'RUN_TIME_STOPPED') {
      // which limit applies (the choice's run-time limit or the user's own automatic stop) and, for the notice, how long is left
      const which = p.own ? translate('Automatic stop setting {h} h', { h: String(p.hours) }) : translate('Run-time limit {h} h', { h: String(p.hours) });
      return e.type === 'RUN_TIME_WARNING' && p.minutes !== undefined ? `${which} · ${translate('stops in {n} min', { n: String(p.minutes) })}` : which;
    }
    if (p.endMessage) return String(p.endMessage);
    if (p.endReason) return endReasonAdmin(p.endReason);
    if (p.error) return String(p.error);
    if (p.reportedGpus) return `${p.reportedGpus}${p.host ? ` · ${p.host}` : ''}`;
    if (p.report?.gpus)
      return p.report.gpus.map((g: { model: string; poolMib: number }) => translate('{model} · pool {pool}', { model: g.model, pool: fmt.mib(g.poolMib) })).join(', ');
    if (p.reason) return String(p.reason);
    if (p.lastHeartbeatAt) return translate('Last report {time}', { time: fmt.dateTime(p.lastHeartbeatAt) });
    if (p.hoursLeft !== undefined && p.balance !== undefined)
      return Number(p.hoursLeft) > 0
        ? translate('Balance {balance} · about {hours} h left', { balance: String(p.balance), hours: String(p.hoursLeft) })
        : translate('Balance {balance} · used up', { balance: String(p.balance) });
    if (p.minutes !== undefined) return translate('Sign-in paused for {n} min', { n: String(p.minutes) });
    return null;
  } catch {
    return null;
  }
}

/**
 * A sign-up request has no account link (declining deletes the account) and neither has a deleted account;
 * the name and student ID are in the payload.
 */
function applicant(e: AdminEvent): { name?: string; studentNo?: string } | null {
  if (e.type !== 'USER_SIGNUP_REQUESTED' && e.type !== 'USER_DELETED') return null;
  const p = payloadOf(e);
  return p?.studentNo ? { name: p.name, studentNo: String(p.studentNo) } : null;
}

export function EventsPage() {
  const t = useT();
  const [type, setType] = useState('');
  const [severity, setSeverity] = useState('');
  const [nodeId, setNodeId] = useState('');
  const [page, setPage] = useState(0);
  const events = useEvents({ type: type || undefined, severity: severity || undefined, nodeId: nodeId ? Number(nodeId) : undefined, page });
  const nodes = useNodes();
  const rows = events.data?.content ?? [];
  return (
    <>
      <PageHeader title={t('Events')} description={t('What happened on the platform, newest first. Look here when a user reports a problem.')} />
      <section className="card">
        <div className="card-header">
          <div className="row">
            <select className="select" style={{ width: 230 }} value={type} onChange={(e) => { setType(e.target.value); setPage(0); }} aria-label={t('Type')}>
              <option value="">{t('All events')}</option>
              {TYPES.map((x) => <option key={x} value={x}>{eventType(x)}</option>)}
            </select>
            <select className="select" style={{ width: 150 }} value={severity} onChange={(e) => { setSeverity(e.target.value); setPage(0); }} aria-label={t('Severity')}>
              <option value="">{t('All severities')}</option>
              <option value="CRITICAL">{t('Critical')}</option>
              <option value="WARNING">{t('Warning')}</option>
              <option value="INFO">{t('Info')}</option>
            </select>
            <select className="select" style={{ width: 170 }} value={nodeId} onChange={(e) => { setNodeId(e.target.value); setPage(0); }} aria-label={t('Server')}>
              <option value="">{t('All servers')}</option>
              {(nodes.data ?? []).map((n) => <option key={n.id} value={n.id}>{n.name}</option>)}
            </select>
          </div>
        </div>
        {events.isLoading ? (
          <Loading />
        ) : events.error ? (
          <div className="card-body"><ErrorAlert error={events.error} /></div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<Activity size={24} />} title={t('No events match')} />
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('When')}</th>
                  <th>{t('Event')}</th>
                  <th>{t('Subject')}</th>
                  <th>{t('Details')}</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((e) => (
                  <tr key={e.id}>
                    <td data-label={t('When')} className="nowrap" title={fmt.dateTime(e.createdAt)}>{fmt.relative(e.createdAt)}</td>
                    <td data-label={t('Event')}>
                      <Badge tone={e.severity === 'CRITICAL' ? 'danger' : e.severity === 'WARNING' ? 'warn' : 'info'}>{eventType(e.type)}</Badge>
                    </td>
                    <td data-label={t('Subject')} className="small">
                      {e.node && <div><Link to={`/servers/${e.node.id}`}>{e.node.name}</Link></div>}
                      {e.instance && <div className="mono">{e.instance.sshUsername}</div>}
                      {e.user && <div>{e.user.name} <span className="muted">{e.user.studentNo}</span></div>}
                      {!e.user && applicant(e) && (
                        <div>
                          <Link to={`/users?q=${encodeURIComponent(applicant(e)!.studentNo ?? '')}`}>{applicant(e)!.name}</Link>{' '}
                          <span className="muted">{applicant(e)!.studentNo}</span>
                        </div>
                      )}
                    </td>
                    <td data-label={t('Details')} className="small muted" style={{ maxWidth: 420, overflowWrap: 'anywhere' }}>{detail(e) ?? '—'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <Pagination page={page} totalPages={events.data?.totalPages ?? 0} total={events.data?.totalElements ?? 0} onPage={setPage} />
          </div>
        )}
      </section>
    </>
  );
}
