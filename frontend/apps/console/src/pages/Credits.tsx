import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Coins } from 'lucide-react';
import { Alert, Card, EmptyState, ErrorAlert, Loading, PageHeader, Pagination, Stat, fmt, type CreditType, useT } from '@caps/shared';
import { useCreditTransactions, useCredits } from '../queries';

export function creditTypeLabel(type: CreditType | undefined, t: (s: string) => string) {
  return type === 'GRANT' ? t('Granted') : type === 'USAGE' ? t('Usage') : type === 'ADJUST' ? t('Adjustment') : '—';
}

export function CreditsPage() {
  const t = useT();
  const credits = useCredits();
  const [page, setPage] = useState(0);
  const tx = useCreditTransactions(page);
  const c = credits.data;
  const rows = tx.data?.content ?? [];

  return (
    <>
      <PageHeader title={t('Credits')} description={t('Instances use credits while they run, at the hourly price of their size. Administrators grant credits.')} />
      <div className="stack">
        <ErrorAlert error={credits.error} />
        {c && (c.balance ?? 0) < 0 && (
          <Alert tone={c.enforced ? 'warn' : 'info'} title={t('Your balance is below zero')}>
            {c.enforced
              ? t('You have used more than you were granted. Running instances continue, but new ones cannot start until an administrator grants credits.')
              : t('You have used more than you were granted. Nothing is stopped for this: usage is recorded, and administrators grant credits for courses and research.')}
          </Alert>
        )}
        <div className="grid-3">
          <Stat label={t('Balance')} value={c ? fmt.credits(c.balance) : '—'} hint={c?.balance !== c?.settledBalance ? t('Includes what running instances have used so far') : undefined} />
          <Stat label={t('Using now')} value={c ? t('{rate}/h', { rate: fmt.credits(c.burnRatePerHour) }) : '—'} hint={t('Sum of the prices of your running instances')} />
          <Stat
            label={t('Lasts about')}
            value={c?.hoursLeft !== undefined && c?.hoursLeft !== null && c.hoursLeft > 0 ? t('{h} h', { h: fmt.number(c.hoursLeft, 1) }) : '—'}
            hint={c?.enforced ? t('New instances need a positive balance') : t('Instances keep running at zero; usage is recorded')}
          />
        </div>
        <Card title={t('History')} flush>
          {tx.isLoading ? (
            <Loading />
          ) : rows.length === 0 ? (
            <EmptyState icon={<Coins size={24} />} title={t('No credit activity yet')} />
          ) : (
            <div className="table-wrap">
              <table className="table responsive">
                <thead>
                  <tr>
                    <th>{t('Date')}</th>
                    <th>{t('Type')}</th>
                    <th>{t('Details')}</th>
                    <th style={{ textAlign: 'right' }}>{t('Amount')}</th>
                    <th style={{ textAlign: 'right' }}>{t('Balance')}</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((r) => (
                    <tr key={r.id}>
                      <td data-label={t('Date')}>{fmt.dateTime(r.createdAt)}</td>
                      <td data-label={t('Type')}>{creditTypeLabel(r.type, t)}</td>
                      <td data-label={t('Details')}>
                        {r.instance ? <Link to={`/instances/${r.instance.id}`} className="mono">{r.instance.sshUsername}</Link> : r.memo === 'Starting credits' ? t('Starting credits') : r.memo ?? '—'}
                      </td>
                      <td className="num" data-label={t('Amount')} style={{ textAlign: 'right', color: (r.amount ?? 0) < 0 ? 'var(--danger)' : 'var(--ok)' }}>
                        {(r.amount ?? 0) > 0 ? '+' : ''}
                        {fmt.credits(r.amount)}
                      </td>
                      <td className="num" data-label={t('Balance')} style={{ textAlign: 'right' }}>
                        {fmt.credits(r.balanceAfter)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <Pagination page={page} totalPages={tx.data?.totalPages ?? 0} total={tx.data?.totalElements ?? 0} onPage={setPage} />
            </div>
          )}
        </Card>
      </div>
    </>
  );
}
