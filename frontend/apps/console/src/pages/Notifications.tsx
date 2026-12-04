import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Bell } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { Badge, EmptyState, ErrorAlert, Loading, PageHeader, Pagination, api, eventType, fmt, type NotificationRow, useT } from '@caps/shared';
import { useCredits, useNotifications } from '../queries';

/** English text for a notification, from its type (the stored message is in Korean). */
function notificationText(n: NotificationRow, t: (s: string, v?: Record<string, string | number>) => string, stopsAtZero: boolean) {
  const name = n.instance?.sshUsername ?? '';
  switch (n.type) {
    case 'INSTANCE_REJECTED':
      return t('{name} did not start: every GPU of its tier was in use.', { name });
    case 'INSTANCE_START_FAILED':
      return t('{name} failed to start.', { name });
    case 'INSTANCE_TERMINATED':
      return t('{name} ended unexpectedly.', { name });
    case 'INSTANCE_FORCE_STOPPED':
      return t('An administrator stopped {name}.', { name });
    case 'INSTANCE_LOST':
      return t('{name} ended because its GPU server went offline.', { name });
    case 'RUN_TIME_WARNING':
      return t('{name} stops automatically soon. Save your work; files in your home (~) are kept.', { name });
    case 'RUN_TIME_STOPPED':
      return t('{name} was stopped automatically. Files in your home (~) are kept, and you can start it again.', { name });
    case 'CREDIT_LOW':
      return stopsAtZero
        ? t('Your credits will run out within an hour. Running instances stop then; files in your home (~) are kept.')
        : t('Your credits will run out within an hour.');
    case 'CREDIT_STOPPED':
      return t('{name} was stopped because your credits ran out. Files in your home (~) are kept.', { name });
    case 'LAB_CREDIT_LOW':
      return t('The credits of your lab will run out within an hour. Instances running on them stop then; files in homes (~) are kept.');
    case 'LAB_LIMIT_LOW':
      return t('You will reach your weekly limit of the lab credits within an hour. Instances running on them stop then; files in your home (~) are kept.');
    case 'LAB_CREDIT_STOPPED':
      return n.instance?.endReason === 'LAB_LIMIT_REACHED'
        ? t('{name} was stopped because you reached your weekly limit of the lab credits. Files in your home (~) are kept.', { name })
        : n.instance?.endReason === 'LAB_REMOVED'
          ? t('{name} was stopped because you are no longer a member of the lab that paid for it. Files in your home (~) are kept.', { name })
          : t('{name} was stopped because the lab credits ran out. Files in your home (~) are kept.', { name });
    case 'LAB_INVITED':
      return t('A lab invited you. You can accept or decline on the Lab page.');
    case 'LAB_MEMBER_REMOVED':
      return t('You are no longer a member of your lab. Instances running on its credits stop one hour after that; files in your home (~) are kept.');
    case 'ACCESS_ENDING':
      return t('The access period of your account is ending. Account settings shows the date.');
    case 'SSH_KEY_EXPIRING':
      return t('One of your SSH keys expires soon. Add a new key before then.');
    case 'SSH_KEY_EXPIRED':
      return t('One of your SSH keys has expired and can no longer be used.');
    case 'SIGNIN_PAUSED':
      return t('Sign-in was paused for a while after several wrong passwords. If this was not you, change your password.');
    default:
      return eventType(n.type);
  }
}

export function NotificationsPage() {
  const t = useT();
  const [page, setPage] = useState(0);
  const list = useNotifications(page);
  // With the credit rule on, the platform stops the instances when the credits run out: the warning says so
  const stopsAtZero = !!useCredits().data?.enforced;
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
      <PageHeader title={t('Notifications')} />
      <section className="card">
        {list.isLoading ? (
          <Loading />
        ) : list.error ? (
          <div className="card-body">
            <ErrorAlert error={list.error} />
          </div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<Bell size={24} />} title={t('No notifications')} />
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
                    {notificationText(n, t, stopsAtZero)}{' '}
                    {n.instance && (
                      <Link to={`/instances/${n.instance.id}`} className="small">
                        {t('View instance')}
                      </Link>
                    )}
                    {(n.type === 'LAB_INVITED' || n.type === 'LAB_CREDIT_LOW' || n.type === 'LAB_LIMIT_LOW' || n.type === 'LAB_MEMBER_REMOVED') && (
                      <Link to="/lab" className="small">
                        {t('Lab')}
                      </Link>
                    )}
                    {(n.type === 'SSH_KEY_EXPIRING' || n.type === 'SSH_KEY_EXPIRED') && (
                      <Link to="/ssh-keys" className="small">
                        {t('SSH keys')}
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
