import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Bell } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { Badge, EmptyState, ErrorAlert, Loading, PageHeader, Pagination, api, eventType, fmt, type NotificationRow, useT } from '@caps/shared';
import { useNotifications } from '../queries';

/** English text for a notification, from its type (the stored message is in Korean). */
function notificationText(n: NotificationRow, t: (s: string, v?: Record<string, string | number>) => string) {
  const name = n.instance?.sshUsername ?? '';
  switch (n.type) {
    case 'INSTANCE_REJECTED':
      return t('{name} did not start: no GPU server of its tier had room for it.', { name });
    case 'INSTANCE_START_FAILED':
      return t('{name} failed to start.', { name });
    case 'INSTANCE_TERMINATED':
      return t('{name} ended unexpectedly.', { name });
    case 'INSTANCE_FORCE_STOPPED':
      return t('An administrator stopped {name}.', { name });
    case 'INSTANCE_LOST':
      return t('{name} ended because its GPU server went offline.', { name });
    case 'CREDIT_LOW':
      return t('Your credits will run out within an hour.');
    case 'ACCESS_ENDING':
      return t('The access period of your account is ending (see Account settings for the date). Ask your instructor or an administrator if you need longer, and copy what you need from your home before then.');
    case 'SIGNIN_PAUSED':
      return t('Sign-in to your account was paused for a while after several wrong passwords. If this was not you, change your password and turn on two-step sign-in (Account settings).');
    default:
      return eventType(n.type);
  }
}

export function NotificationsPage() {
  const t = useT();
  const [page, setPage] = useState(0);
  const list = useNotifications(page);
  const qc = useQueryClient();

  // Opening the page marks everything as read (the badge in the top bar clears)
  useEffect(() => {
    if ((list.data?.unreadCount ?? 0) > 0) {
      api.post('/api/v1/notifications/read').then(() => qc.invalidateQueries({ queryKey: ['notifications'] }));
    }
  }, [list.data?.unreadCount, qc]);

  const rows = list.data?.content ?? [];
  return (
    <>
      <PageHeader title={t('Notifications')} description={t('Things that happened to your instances and credits.')} />
      <section className="card">
        {list.isLoading ? (
          <Loading />
        ) : list.error ? (
          <div className="card-body">
            <ErrorAlert error={list.error} />
          </div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<Bell size={24} />} title={t('No notifications')}>
            {t('You will be told here if an instance fails to start, ends unexpectedly or your credits run low.')}
          </EmptyState>
        ) : (
          <ul style={{ listStyle: 'none', margin: 0, padding: 0 }}>
            {rows.map((n) => (
              <li key={n.id} className="row-between" style={{ padding: '12px 18px', borderBottom: '1px solid var(--border)', background: n.unread ? 'var(--accent-soft)' : undefined }}>
                <div className="stack-sm" style={{ gap: 2 }}>
                  <div className="row">
                    <Badge tone={n.severity === 'CRITICAL' ? 'danger' : n.severity === 'WARNING' ? 'warn' : 'info'}>{eventType(n.type)}</Badge>
                    {n.unread && <span className="small" style={{ color: 'var(--accent)', fontWeight: 600 }}>{t('New')}</span>}
                  </div>
                  <div>
                    {notificationText(n, t)}{' '}
                    {n.instance && (
                      <Link to={`/instances/${n.instance.id}`} className="small">
                        {t('View instance')}
                      </Link>
                    )}
                  </div>
                </div>
                <span className="small muted nowrap" title={fmt.dateTime(n.createdAt)}>
                  {fmt.relative(n.createdAt)}
                </span>
              </li>
            ))}
          </ul>
        )}
        <Pagination page={page} totalPages={list.data?.totalPages ?? 0} total={list.data?.totalElements ?? 0} onPage={setPage} />
      </section>
    </>
  );
}
