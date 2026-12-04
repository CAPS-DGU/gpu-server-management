import { useState } from 'react';
import { Link, NavLink } from 'react-router-dom';
import { Coins } from 'lucide-react';
import { Card, EmptyState, ErrorAlert, Loading, PageHeader, Pagination, Stat, creditsLeft, fmt, type CreditType, useT } from '@caps/shared';
import { NoCreditsNotice } from '../credits';
import { useCreditTransactions, useCredits } from '../queries';
import { UsageStatement } from './Usage';

export function creditTypeLabel(type: CreditType | undefined, t: (s: string) => string) {
  return type === 'GRANT' ? t('Granted') : type === 'USAGE' ? t('Usage') : type === 'ADJUST' ? t('Adjustment') : '—';
}

export function CreditsPage({ tab }: { tab: 'credits' | 'usage' }) {
  const t = useT();
  return (
    <>
      <PageHeader title={t('Credits')} />
      <div className="tabs no-print" role="tablist" aria-label={t('Credits')}>
        <NavLink to="/credits" end role="tab" aria-selected={tab === 'credits'}>
          {t('Credits')}
        </NavLink>
        <NavLink to="/credits/usage" role="tab" aria-selected={tab === 'usage'}>
          {t('Usage statement')}
        </NavLink>
      </div>
      {tab === 'usage' ? <UsageStatement /> : <CreditsTab />}
    </>
  );
}

function CreditsTab() {
  const t = useT();
  const credits = useCredits();
  const [page, setPage] = useState(0);
  const tx = useCreditTransactions(page);
  const c = credits.data;
  const rows = tx.data?.content ?? [];
  const total = creditsLeft(c);
  const weekly = (c?.weeklyAllowance ?? 0) > 0;

  return (
      <div className="stack">
        <ErrorAlert error={credits.error} />
        <NoCreditsNotice />
        <div className="grid-3">
          <Stat label={t('Credits left')} value={total === null ? '—' : fmt.credits(total)} />
          <Stat label={t('Using now')} value={c ? fmt.creditsPerHour(c.burnRatePerHour ?? 0) : '—'} />
          <Stat label={t('Lasts about')} value={c?.hoursLeft !== undefined && c?.hoursLeft !== null && c.hoursLeft > 0 ? t('{h} h', { h: fmt.number(c.hoursLeft, 1) }) : '—'} />
        </div>
        {c && weekly && (
          <Card title={t('Active credits')} flush>
            <div className="table-wrap">
              <table className="table responsive">
                <thead>
                  <tr>
                    <th>{t('Source')}</th>
                    <th style={{ textAlign: 'right' }}>{t('Amount')}</th>
                    <th style={{ textAlign: 'right' }}>{t('Remaining')}</th>
                    <th>{t('Refills on')}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr>
                    <td className="primary-cell" data-label={t('Source')}>
                      {t('Weekly credits')}
                      <div className="small muted">{(c.privileges ?? []).join(', ')}</div>
                    </td>
                    <td className="num" data-label={t('Amount')} style={{ textAlign: 'right' }}>{fmt.credits(c.weeklyAllowance)}</td>
                    <td className="num" data-label={t('Remaining')} style={{ textAlign: 'right' }}>{fmt.credits(c.allowanceLeft)}</td>
                    <td data-label={t('Refills on')}>{fmt.date(c.allowanceResetsOn)}</td>
                  </tr>
                  <tr>
                    <td className="primary-cell" data-label={t('Source')}>{t('Own credits')}</td>
                    <td className="num" data-label={t('Amount')} style={{ textAlign: 'right' }}>—</td>
                    <td className="num" data-label={t('Remaining')} style={{ textAlign: 'right' }}>{fmt.credits(c.balance)}</td>
                    <td data-label={t('Refills on')}>—</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </Card>
        )}
        <Card title={t('History')} flush>
          {tx.isLoading ? (
            <Loading />
          ) : rows.length === 0 ? (
            <EmptyState icon={<Coins size={24} />} title={t('No credit history')} />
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
                        {r.lab && <div className="small muted">{t('{n} from the credits of {lab}', { n: fmt.credits(-(r.labAmount ?? 0)), lab: r.lab.name ?? '' })}</div>}
                        {(r.allowanceAmount ?? 0) < 0 && (
                          <div className="small muted">{t('{n} from the weekly credits', { n: fmt.credits(-(r.allowanceAmount ?? 0)) })}</div>
                        )}
                      </td>
                      <td className="num" data-label={t('Amount')} style={{ textAlign: 'right', color: (r.amount ?? 0) < 0 ? 'var(--danger)' : (r.amount ?? 0) > 0 ? 'var(--ok)' : undefined }}>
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
  );
}
