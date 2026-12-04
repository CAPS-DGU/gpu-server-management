import { useState } from 'react';
import { Coins, Plus } from 'lucide-react';
import { EmptyState, ErrorAlert, Field, Loading, Modal, PageHeader, Pagination, api, fmt, type AdminUser, type CreditType, type Page, useT } from '@caps/shared';
import { useQuery } from '@tanstack/react-query';
import { useAction } from '../action';
import { useCreditTransactions } from '../queries';

export function CreditsPage() {
  const t = useT();
  const [q, setQ] = useState('');
  const [type, setType] = useState('');
  const [page, setPage] = useState(0);
  const tx = useCreditTransactions({ q: q || undefined, type: type || undefined, page });
  const [granting, setGranting] = useState(false);
  const rows = tx.data?.content ?? [];
  const typeLabel = (x?: CreditType) => (x === 'GRANT' ? t('Granted') : x === 'USAGE' ? t('Usage') : x === 'ADJUST' ? t('Adjustment') : '—');
  return (
    <>
      <PageHeader
        title={t('Credits')}
        description={t('Grant credits to users and see every change. Usage is settled when an instance ends.')}
        actions={<button type="button" className="btn btn-primary" onClick={() => setGranting(true)}><Plus size={16} aria-hidden="true" />{t('Grant credits')}</button>}
      />
      <section className="card">
        <div className="card-header">
          <div className="row">
            <input className="input" style={{ width: 220 }} placeholder={t('Search user')} value={q} onChange={(e) => { setQ(e.target.value); setPage(0); }} aria-label={t('Search')} />
            <select className="select" style={{ width: 170 }} value={type} onChange={(e) => { setType(e.target.value); setPage(0); }} aria-label={t('Type')}>
              <option value="">{t('All types')}</option>
              <option value="GRANT">{t('Granted')}</option>
              <option value="USAGE">{t('Usage')}</option>
              <option value="ADJUST">{t('Adjustment')}</option>
            </select>
          </div>
        </div>
        {tx.isLoading ? (
          <Loading />
        ) : tx.error ? (
          <div className="card-body"><ErrorAlert error={tx.error} /></div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<Coins size={24} />} title={t('No credit activity')} />
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Date')}</th>
                  <th>{t('User')}</th>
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
                    <td data-label={t('User')}>{r.user?.name} <span className="small muted">{r.user?.studentNo}</span></td>
                    <td data-label={t('Type')}>{typeLabel(r.type)}</td>
                    <td data-label={t('Details')} className="small">
                      {r.instance ? <span className="mono">{r.instance.sshUsername}</span> : r.memo ?? '—'}
                      {r.lab && <div className="small muted">{t('{n} from the credits of {lab}', { n: fmt.credits(-(r.labAmount ?? 0)), lab: r.lab.name ?? '' })}</div>}
                      {r.createdBy && <div className="muted">{t('by {name}', { name: r.createdBy.name })}</div>}
                    </td>
                    <td className="num" data-label={t('Amount')} style={{ textAlign: 'right', color: (r.amount ?? 0) < 0 ? 'var(--danger)' : (r.amount ?? 0) > 0 ? 'var(--ok)' : undefined }}>
                      {(r.amount ?? 0) > 0 ? '+' : ''}{fmt.credits(r.amount)}
                    </td>
                    <td className="num" data-label={t('Balance')} style={{ textAlign: 'right' }}>{fmt.credits(r.balanceAfter)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <Pagination page={page} totalPages={tx.data?.totalPages ?? 0} total={tx.data?.totalElements ?? 0} onPage={setPage} />
          </div>
        )}
      </section>
      {granting && <GrantDialog onClose={() => setGranting(false)} />}
    </>
  );
}

function GrantDialog({ onClose }: { onClose: () => void }) {
  const t = useT();
  const { run, busy } = useAction();
  const [q, setQ] = useState('');
  const [picked, setPicked] = useState<AdminUser[]>([]);
  const [type, setType] = useState<'GRANT' | 'ADJUST'>('GRANT');
  const [amount, setAmount] = useState('10');
  const [memo, setMemo] = useState('');
  const search = useQuery({
    queryKey: ['users', 'grant-search', q],
    queryFn: () => api.get<Page<AdminUser>>('/api/v1/admin/users', { q, status: 'ACTIVE', size: 8 }),
    enabled: q.trim().length > 0,
  });
  const n = Number(amount);
  const valid = picked.length > 0 && Number.isFinite(n) && n !== 0 && (type === 'ADJUST' || n > 0) && memo.trim().length > 0;
  const save = async () => {
    const ok = await run(
      () => api.post('/api/v1/admin/credits/grants', { userIds: picked.map((u) => u.id), type, amount: n, memo: memo.trim() }),
      fmt.plural(picked.length, 'Credits updated for {n} user.', 'Credits updated for {n} users.'),
      ['credits', 'users', 'labs'],
    );
    if (ok !== undefined) onClose();
  };
  return (
    <Modal
      title={t('Grant credits')}
      wide
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !valid}>{t('Apply')}</button>
        </>
      }
    >
      <div className="stack">
        <Field label={t('Users')} htmlFor="gr-q" help={t('Search by student ID or name and pick one or more.')}>
          <input id="gr-q" className="input" value={q} onChange={(e) => setQ(e.target.value)} />
        </Field>
        {q && (
          <div className="row" style={{ flexWrap: 'wrap' }}>
            {(search.data?.content ?? []).filter((u) => !picked.some((p) => p.id === u.id)).map((u) => (
              <button key={u.id} type="button" className="btn btn-sm" onClick={() => setPicked([...picked, u])}>+ {u.name} ({u.studentNo})</button>
            ))}
          </div>
        )}
        {picked.length > 0 && (
          <div className="row" style={{ flexWrap: 'wrap' }}>
            {picked.map((u) => (
              <span key={u.id} className="badge accent">{u.name} ({u.studentNo}) <button type="button" className="link-btn" onClick={() => setPicked(picked.filter((p) => p.id !== u.id))} aria-label={t('Remove')}>×</button></span>
            ))}
          </div>
        )}
        <div className="grid-2">
          <Field label={t('Type')} htmlFor="gr-type" help={type === 'ADJUST' ? t('An adjustment may be negative, to correct a mistake. It cannot take a balance below zero.') : undefined}>
            <select id="gr-type" className="select" value={type} onChange={(e) => setType(e.target.value as 'GRANT' | 'ADJUST')}>
              <option value="GRANT">{t('Grant')}</option>
              <option value="ADJUST">{t('Adjustment')}</option>
            </select>
          </Field>
          <Field label={t('Amount per user')} htmlFor="gr-amount">
            <input id="gr-amount" type="number" step={0.01} className="input" value={amount} onChange={(e) => setAmount(e.target.value)} />
          </Field>
        </div>
        <Field label={t('Memo')} htmlFor="gr-memo" help={t('Shown in the users’ credit history.')}>
          <input id="gr-memo" className="input" maxLength={200} value={memo} onChange={(e) => setMemo(e.target.value)} />
        </Field>
      </div>
    </Modal>
  );
}
