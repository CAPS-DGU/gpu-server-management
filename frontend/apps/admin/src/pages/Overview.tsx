import { Link } from 'react-router-dom';
import { Badge, Card, Loading, PageHeader, Stat, eventType, fmt, nodeStatus, useServiceStatus, useT } from '@caps/shared';
import { useEvents, useInstances, useNodes, useUsers } from '../queries';

export function OverviewPage() {
  const t = useT();
  const nodes = useNodes();
  const running = useInstances({ status: 'RUNNING', page: 0 });
  const pending = useUsers({ status: 'PENDING', page: 0 });
  // Only accounts still running that end within 14 days (ended accounts are not news on the overview)
  const ending = useUsers({ accessEndsFrom: fmt.kstDateAfterDays(0), accessEndsBy: fmt.kstDateAfterDays(14), page: 0 });
  const events = useEvents({ page: 0 });
  const status = useServiceStatus();

  const list = nodes.data ?? [];
  const online = list.filter((n) => n.online).length;
  const gpus = list.flatMap((n) => n.gpus ?? []);
  const attention = [
    ...list.filter((n) => n.status === 'DISCOVERED').map((n) => ({ key: `d${n.id}`, text: t('{name} connected and is waiting for registration', { name: n.name }), to: `/servers/${n.id}`, tone: 'accent' as const })),
    ...list
      .filter((n) => !n.online && ['ACTIVE', 'DRAINING', 'READY'].includes(n.status ?? ''))
      .map((n) => ({ key: `o${n.id}`, text: t('{name} stopped reporting', { name: n.name }), to: `/servers/${n.id}`, tone: 'danger' as const })),
    ...list.filter((n) => n.status === 'CALIBRATION_FAILED').map((n) => ({ key: `c${n.id}`, text: t('Calibration of {name} failed', { name: n.name }), to: `/servers/${n.id}`, tone: 'danger' as const })),
    ...list.filter((n) => n.status === 'READY').map((n) => ({ key: `r${n.id}`, text: t('{name} is calibrated but not in service', { name: n.name }), to: `/servers/${n.id}`, tone: 'warn' as const })),
    ...list.flatMap((n) => (n.gpus ?? []).filter((g) => g.unavailableReason).map((g) => ({ key: `g${g.id}`, text: t('{name} GPU {index} is unavailable: {reason}', { name: n.name, index: g.deviceIndex ?? 0, reason: g.unavailableReason ?? '' }), to: `/servers/${n.id}`, tone: 'warn' as const }))),
    // Instances still counted as running (and charged) on servers that stopped reporting
    ...((() => {
      const silentIds = new Set(list.filter((n) => !n.online).map((n) => n.id));
      const stuck = (running.data?.content ?? []).filter((i) => i.node && silentIds.has(i.node.id)).length;
      return stuck > 0
        ? [{ key: 'stuck', text: fmt.plural(stuck, '{n} instance is still running and charged on a server that does not respond', '{n} instances are still running and charged on servers that do not respond'), to: '/instances?status=RUNNING', tone: 'warn' as const }]
        : [];
    })()),
    // Users already see an automatic warning; an operator's notice says what is being done
    ...(list.some((n) => !n.online && ['ACTIVE', 'DRAINING'].includes(n.status ?? '')) &&
    status.data &&
    !(status.data.notices ?? []).some((x) => x.kind === 'INCIDENT' && x.stage === 'ONGOING')
      ? [{ key: 'notice', text: t('Post a notice about the silent servers'), to: '/notices?new=incident', tone: 'warn' as const }]
      : []),
    ...((ending.data?.totalElements ?? 0) > 0
      ? [{ key: 'ending', text: fmt.plural(ending.data?.totalElements ?? 0, "{n} account's access ends within 14 days", "{n} accounts' access ends within 14 days"), to: '/users?ending=1', tone: 'warn' as const }]
      : []),
    ...((pending.data?.totalElements ?? 0) > 0 ? [{ key: 'u', text: fmt.plural(pending.data?.totalElements ?? 0, '{n} sign-up request is waiting for approval', '{n} sign-up requests are waiting for approval'), to: '/users?status=PENDING', tone: 'accent' as const }] : []),
  ];

  return (
    <>
      <PageHeader title={t('Overview')} description={t('The state of the GPU servers, instances and requests.')} />
      {nodes.isLoading ? (
        <Loading />
      ) : (
        <div className="stack">
          <div className="grid-4">
            <Stat label={t('GPU servers online')} value={`${online} / ${list.length}`} hint={t('{n} in service', { n: list.filter((n) => n.status === 'ACTIVE' && n.online).length })} />
            <Stat label={t('GPUs')} value={gpus.length} hint={fmt.mib(gpus.reduce((s, g) => s + (g.poolMib ?? 0), 0)) + ' ' + t('in total')} />
            <Stat label={t('Running instances')} value={running.data?.totalElements ?? '—'} hint={<Link to="/instances">{t('View all')}</Link>} />
            <Stat label={t('Sign-up requests')} value={pending.data?.totalElements ?? '—'} hint={<Link to="/users?status=PENDING">{t('Review')}</Link>} />
          </div>
          <div className="grid-2">
            <Card title={t('Needs attention')} flush>
              {attention.length === 0 ? (
                <div className="card-body muted">{t('Nothing needs attention.')}</div>
              ) : (
                <ul style={{ listStyle: 'none', margin: 0, padding: 0 }}>
                  {attention.map((a) => (
                    <li key={a.key} style={{ padding: '10px 18px', borderBottom: '1px solid var(--border)' }}>
                      <Link to={a.to} className="row" style={{ color: 'inherit' }}>
                        <Badge tone={a.tone}> </Badge>
                        <span>{a.text}</span>
                      </Link>
                    </li>
                  ))}
                </ul>
              )}
            </Card>
            <Card title={t('Recent events')} actions={<Link to="/events" className="small">{t('All events')}</Link>} flush>
              <ul style={{ listStyle: 'none', margin: 0, padding: 0 }}>
                {(events.data?.content ?? []).slice(0, 8).map((e) => (
                  <li key={e.id} className="row-between" style={{ padding: '9px 18px', borderBottom: '1px solid var(--border)' }}>
                    <span className="row">
                      <Badge tone={e.severity === 'CRITICAL' ? 'danger' : e.severity === 'WARNING' ? 'warn' : 'info'}>{eventType(e.type)}</Badge>
                      <span className="small muted">{e.node?.name ?? e.instance?.sshUsername ?? e.user?.studentNo ?? ''}</span>
                    </span>
                    <span className="small subtle nowrap" title={fmt.dateTime(e.createdAt)}>{fmt.relative(e.createdAt)}</span>
                  </li>
                ))}
              </ul>
            </Card>
          </div>
          <Card title={t('GPU servers')} flush>
            <div className="table-wrap">
              <table className="table responsive">
                <thead>
                  <tr>
                    <th>{t('Server')}</th>
                    <th>{t('Status')}</th>
                    <th>{t('GPUs')}</th>
                    <th>{t('Seats used')}</th>
                    <th>{t('Last report')}</th>
                  </tr>
                </thead>
                <tbody>
                  {list.map((n) => {
                    const s = nodeStatus(n.status, n.online);
                    const total = (n.capacity ?? []).reduce((a, c) => a + (c.total ?? 0), 0);
                    return (
                      <tr key={n.id}>
                        <td className="primary-cell" data-label={t('Server')}>
                          <Link to={`/servers/${n.id}`}>{n.name}</Link>
                          <div className="small muted">{n.lab?.name ?? t('No owner lab')}</div>
                        </td>
                        <td data-label={t('Status')}>
                          <Badge tone={s.tone}>{s.label}</Badge>
                        </td>
                        <td data-label={t('GPUs')}>{n.reportedGpus ?? '—'}</td>
                        <td className="num" data-label={t('Seats used')}>
                          {n.activeInstances ?? 0} / {total}
                        </td>
                        <td data-label={t('Last report')}>{fmt.relative(n.lastHeartbeatAt)}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </Card>
        </div>
      )}
    </>
  );
}
