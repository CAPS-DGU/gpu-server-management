// Privileges: monthly credits for the people on a list (a class, a lab's research project agreed among the professors).
// One general mechanism (정상원, 11-30): the name says what it is for; the credits refill on the 1st of each month like
// a usage limit, unused credits do not carry over, the largest applies when someone has several, and it ends on its
// end date or when it is deleted (the accounts stay). People are added with Account lists → Grant a privilege.
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { Gift, Pencil, Plus, Trash2, Users as UsersIcon } from 'lucide-react';
import {
  Alert,
  Badge,
  ConfirmDialog,
  EmptyState,
  ErrorAlert,
  Field,
  Loading,
  Modal,
  PageHeader,
  api,
  fmt,
  userStatus,
  useT,
  type Privilege,
  type PrivilegeMember,
} from '@caps/shared';
import { useAction } from '../action';

export const usePrivileges = () => useQuery({ queryKey: ['privileges'], queryFn: () => api.get<Privilege[]>('/api/v1/admin/privileges') });

type Form = { id?: number; name: string; monthly: string; endsOn: string; note: string };

export function PrivilegesPage() {
  const t = useT();
  const privileges = usePrivileges();
  const { run, busy } = useAction();
  const [form, setForm] = useState<Form | null>(null);
  const [deleting, setDeleting] = useState<Privilege | null>(null);
  const [members, setMembers] = useState<Privilege | null>(null);
  const rows = privileges.data ?? [];

  const n = form ? Number(form.monthly) : 0;
  const error = form ? (!form.name.trim() ? t('Enter a name.') : !(Number.isFinite(n) && n > 0) ? t('Enter the monthly credits (more than 0).') : null) : null;
  const save = async () => {
    if (!form || error) return;
    const body = { name: form.name.trim(), monthlyCredits: n, endsOn: form.endsOn || null, note: form.note.trim() || null };
    const ok = form.id
      ? await run(() => api.patch(`/api/v1/admin/privileges/${form.id}`, body), t('Saved.'), ['privileges'])
      : await run(() => api.post('/api/v1/admin/privileges', body), t('Privilege created. Add people with Account lists → Grant a privilege.'), ['privileges']);
    if (ok !== undefined) setForm(null);
  };

  return (
    <>
      <PageHeader
        title={t('Privileges')}
        description={t('Monthly credits for the people on a list: a class, a lab’s research project. They refill on the 1st of each month and do not carry over; someone with several gets the largest. A privilege ends on its end date or when you delete it; the accounts stay.')}
        actions={
          <button type="button" className="btn btn-primary" onClick={() => setForm({ name: '', monthly: '', endsOn: '', note: '' })}>
            <Plus size={16} aria-hidden="true" /> {t('New privilege')}
          </button>
        }
      />
      <section className="card">
        {privileges.isLoading ? (
          <Loading />
        ) : privileges.error ? (
          <div className="card-body"><ErrorAlert error={privileges.error} /></div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<Gift size={24} />} title={t('No privileges yet')}>{t('Create one for a class or a research project, then add its people from an Excel list.')}</EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Name')}</th>
                  <th className="num">{t('Credits a month')}</th>
                  <th>{t('Until')}</th>
                  <th className="num">{t('People')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((p) => (
                  <tr key={p.id}>
                    <td className="primary-cell" data-label={t('Name')}>
                      <b>{p.name}</b> {!p.active && <Badge tone="neutral">{t('Ended')}</Badge>}
                      {p.note && <div className="small muted">{p.note}</div>}
                    </td>
                    <td className="num" data-label={t('Credits a month')}>{fmt.credits(p.monthlyCredits)}</td>
                    <td data-label={t('Until')}>{p.endsOn ? fmt.date(p.endsOn) : t('Until deleted')}</td>
                    <td className="num" data-label={t('People')}>
                      <button type="button" className="link-button" onClick={() => setMembers(p)}>{p.members ?? 0}</button>
                    </td>
                    <td className="actions">
                      <div className="row" style={{ gap: 4, justifyContent: 'flex-end' }}>
                        <Link className="btn btn-sm" to={`/account-lists?op=PRIVILEGE&privilege=${p.id}`}>
                          <UsersIcon size={15} aria-hidden="true" /> {t('Add people')}
                        </Link>
                        <button type="button" className="btn btn-ghost btn-icon btn-sm" aria-label={t('Edit {name}', { name: p.name ?? '' })} onClick={() => setForm({ id: p.id, name: p.name ?? '', monthly: String(p.monthlyCredits ?? ''), endsOn: p.endsOn ?? '', note: p.note ?? '' })}>
                          <Pencil size={15} aria-hidden="true" />
                        </button>
                        <button type="button" className="btn btn-ghost btn-icon btn-sm" aria-label={t('Delete {name}', { name: p.name ?? '' })} onClick={() => setDeleting(p)}>
                          <Trash2 size={15} aria-hidden="true" />
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {form && (
        <Modal
          title={form.id ? t('Edit privilege') : t('New privilege')}
          onClose={() => setForm(null)}
          footer={
            <>
              <button type="button" className="btn" onClick={() => setForm(null)}>{t('Cancel')}</button>
              <button type="button" className="btn btn-primary" onClick={save} disabled={busy || !!error}>{t('Save')}</button>
            </>
          }
        >
          <div className="stack">
            <Field label={t('Name')} htmlFor="pv-name" help={t('What it is for, e.g. “2027-1 Machine learning lab” or “Vision lab research project”.')}>
              <input id="pv-name" className="input" maxLength={100} value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} autoFocus />
            </Field>
            <div className="grid-2">
              <Field label={t('Credits a month')} htmlFor="pv-monthly" help={t('One credit is about one hour of the smallest size.')}>
                <input id="pv-monthly" type="number" min={1} step={1} inputMode="decimal" className="input" value={form.monthly} onChange={(e) => setForm({ ...form, monthly: e.target.value })} />
              </Field>
              <Field label={t('Last day (optional)')} htmlFor="pv-ends" help={t('E.g. the last day of the semester. Empty: until you delete it.')}>
                <input id="pv-ends" type="date" className="input" value={form.endsOn} onChange={(e) => setForm({ ...form, endsOn: e.target.value })} />
              </Field>
            </div>
            <Field label={t('Note (optional)')} htmlFor="pv-note" help={t('Who asked for it, what was agreed.')}>
              <input id="pv-note" className="input" maxLength={500} value={form.note} onChange={(e) => setForm({ ...form, note: e.target.value })} />
            </Field>
            {error && <div className="small" style={{ color: 'var(--danger)' }}>{error}</div>}
          </div>
        </Modal>
      )}

      {deleting && (
        <ConfirmDialog
          title={t('Delete “{name}”?', { name: deleting.name ?? '' })}
          confirmLabel={t('Delete')}
          danger
          busy={busy}
          onConfirm={() => run(() => api.del(`/api/v1/admin/privileges/${deleting.id}`), t('Privilege deleted.'), ['privileges']).then(() => setDeleting(null))}
          onClose={() => setDeleting(null)}
        >
          {t('Its {n} people stop getting its monthly credits from their next use. Their accounts and past usage stay.', { n: deleting.members ?? 0 })}
        </ConfirmDialog>
      )}

      {members && <MembersDialog privilege={members} onClose={() => setMembers(null)} />}
    </>
  );
}

function MembersDialog({ privilege, onClose }: { privilege: Privilege; onClose: () => void }) {
  const t = useT();
  const { run, busy } = useAction();
  const list = useQuery({ queryKey: ['privilege-members', privilege.id], queryFn: () => api.get<PrivilegeMember[]>(`/api/v1/admin/privileges/${privilege.id}/members`) });
  const rows = list.data ?? [];
  return (
    <Modal title={t('People in “{name}”', { name: privilege.name ?? '' })} wide onClose={onClose} footer={<button type="button" className="btn btn-primary" onClick={onClose}>{t('Close')}</button>}>
      {list.isLoading ? (
        <Loading />
      ) : list.error ? (
        <ErrorAlert error={list.error} />
      ) : rows.length === 0 ? (
        <Alert tone="info">{t('Nobody yet. Add people with Account lists → Grant a privilege.')}</Alert>
      ) : (
        <div className="table-wrap" style={{ maxHeight: 420, overflowY: 'auto' }}>
          <table className="table">
            <thead><tr><th>{t('Student ID')}</th><th>{t('Name')}</th><th>{t('Status')}</th><th className="actions"><span className="sr-only">{t('Actions')}</span></th></tr></thead>
            <tbody>
              {rows.map((m) => {
                const s = userStatus(m.status);
                return (
                  <tr key={m.userId}>
                    <td className="mono">{m.studentNo}</td>
                    <td>{m.name}</td>
                    <td><Badge tone={s.tone}>{s.label}</Badge></td>
                    <td className="actions">
                      <button
                        type="button"
                        className="btn btn-sm btn-ghost"
                        disabled={busy}
                        onClick={() => run(() => api.del(`/api/v1/admin/privileges/${privilege.id}/members/${m.userId}`), t('Removed {id}.', { id: m.studentNo ?? '' }), ['privilege-members', 'privileges'])}
                      >
                        {t('Remove from privilege')}
                      </button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </Modal>
  );
}
