import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router-dom';
import { Users as UsersIcon } from 'lucide-react';
import { Alert, Badge, ConfirmDialog, CopyBox, EmptyState, ErrorAlert, Field, Loading, Modal, PageHeader, Pagination, api, fmt, role, userStatus, type AdminUser, type Role, type SshKeyPolicy, type UserStatus, useT } from '@caps/shared';
import { useAction } from '../action';
import { useCreditRule, useLabs, useUsers } from '../queries';

export function UsersPage() {
  const t = useT();
  const [params, setParams] = useSearchParams();
  const status = params.get('status') ?? '';
  // ?q= opens the page searched (links from the activity log)
  const [q, setQ] = useState(() => params.get('q') ?? '');
  const [page, setPage] = useState(0);
  const users = useUsers({ q: q || undefined, status: status || undefined, page });
  const [editing, setEditing] = useState<AdminUser | null>(null);
  const rows = users.data?.content ?? [];
  return (
    <>
      <PageHeader
        title={t('Users')}
        description={t('Approve sign-up requests and manage roles, labs and access. For many people at once (freshmen, graduates, a leave of absence) use Account lists.')}
        actions={<Link className="btn" to="/account-lists">{t('Account lists')}</Link>}
      />
      <section className="card">
        <div className="card-header">
          <div className="tabs" role="tablist" style={{ margin: 0, border: 0 }}>
            {[
              ['', t('All')],
              ['PENDING', t('Awaiting approval')],
              ['ACTIVE', t('Active')],
              ['DORMANT', t('Dormant')],
              ['DISABLED', t('Disabled')],
            ].map(([v, label]) => (
              <button key={v} type="button" role="tab" aria-selected={status === v} onClick={() => { setParams(v ? { status: v } : {}); setPage(0); }}>
                {label}
              </button>
            ))}
          </div>
          <input className="input" style={{ width: 220 }} placeholder={t('Search ID or name')} value={q} onChange={(e) => { setQ(e.target.value); setPage(0); }} aria-label={t('Search')} />
        </div>
        {users.isLoading ? (
          <Loading />
        ) : users.error ? (
          <div className="card-body"><ErrorAlert error={users.error} /></div>
        ) : rows.length === 0 ? (
          <EmptyState icon={<UsersIcon size={24} />} title={status === 'PENDING' ? t('No requests waiting') : t('No users match')} />
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('User')}</th>
                  <th>{t('Status')}</th>
                  <th>{t('Role')}</th>
                  <th>{t('Lab')}</th>
                  <th>{t('Credits')}</th>
                  <th>{t('Instances')}</th>
                  <th>{t('Last sign-in')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((u) => {
                  const s = userStatus(u.status);
                  return (
                    <tr key={u.id}>
                      <td data-label={t('User')}><b>{u.name}</b><div className="small muted mono">{u.studentNo}</div></td>
                      <td data-label={t('Status')}>
                        <Badge tone={s.tone}>{s.label}</Badge>
                        <StatusDetail user={u} />
                      </td>
                      <td data-label={t('Role')}>{role(u.role)}</td>
                      <td data-label={t('Lab')}>
                        {u.lab?.name ?? <span className="subtle">—</span>}
                        {u.labHead && <> <Badge tone="accent" dot={false}>{t('Head')}</Badge></>}
                      </td>
                      <td className="num" data-label={t('Credits')}>{fmt.credits(u.creditBalance)}</td>
                      <td className="num" data-label={t('Instances')}>{u.activeInstances ?? 0}</td>
                      <td data-label={t('Last sign-in')}>{u.lastLoginAt ? fmt.relative(u.lastLoginAt) : t('Never')}</td>
                      <td className="actions">
                        <button type="button" className={`btn btn-sm${u.status === 'PENDING' ? ' btn-primary' : ''}`} onClick={() => setEditing(u)}>
                          {u.status === 'PENDING' ? t('Review') : t('Manage')}
                        </button>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
            <Pagination page={page} totalPages={users.data?.totalPages ?? 0} total={users.data?.totalElements ?? 0} onPage={setPage} />
          </div>
        )}
      </section>
      <SshKeyLifetimeCard />
      {editing && <UserDialog user={editing} onClose={() => setEditing(null)} />}
    </>
  );
}

/** Under the status: why and since when an account is dormant, or that an initial password is still unused */
/**
 * How long an SSH key can be used (정상원, 12-04: users swap their key every 60 days or so). As GitLab's
 * "Maximum allowable lifetime for SSH keys": one number of days for everyone, set by an administrator.
 */
function SshKeyLifetimeCard() {
  const t = useT();
  const { run, busy } = useAction();
  const policy = useQuery({ queryKey: ['ssh-key-policy'], queryFn: () => api.get<SshKeyPolicy>('/api/v1/admin/settings/ssh-keys') });
  const [form, setForm] = useState<string | null>(null);
  const shown = form ?? String(policy.data?.lifetimeDays ?? '');
  const days = Number(shown);
  const valid = shown.trim() !== '' && Number.isInteger(days) && days >= 0 && days <= 365;
  const save = () => run(() => api.put('/api/v1/admin/settings/ssh-keys', { lifetimeDays: days }), t('Saved.'), ['ssh-key-policy']).then((ok) => ok !== undefined && setForm(null));
  return (
    <section className="card">
      <div className="card-header">
        <h2 className="card-title">{t('SSH key lifetime')}</h2>
      </div>
      <div className="card-body stack">
        <p className="muted" style={{ margin: 0 }}>
          {t('A user’s SSH key can be used for this many days after it is added. Then it stops working and the user adds a new key; the same key cannot be added again. Users are told 7 days before and on the day. Keys already added are shortened to a new, shorter lifetime but not extended by a longer one.')}
        </p>
        {policy.error ? <ErrorAlert error={policy.error} /> : null}
        <div className="row" style={{ gap: 12, flexWrap: 'wrap', alignItems: 'flex-end' }}>
          <Field label={t('Lifetime (days, 0 = no expiry)')} htmlFor="skl-days">
            <input id="skl-days" type="number" min={0} max={365} className="input" style={{ width: 140 }} value={shown} onChange={(e) => setForm(e.target.value)} />
          </Field>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || form === null || !valid}>
            {t('Save')}
          </button>
        </div>
      </div>
    </section>
  );
}

function StatusDetail({ user }: { user: AdminUser }) {
  const t = useT();
  if (user.status === 'DORMANT')
    return <div className="small muted">{t('{reason} · since {date}', { reason: user.dormantReason ?? '—', date: fmt.date(user.dormantSince) })}</div>;
  if (user.initialPasswordExpiresAt) {
    const expired = new Date(user.initialPasswordExpiresAt).getTime() < Date.now();
    return (
      <div className="small" style={expired ? { color: 'var(--warn)', fontWeight: 600 } : { color: 'var(--text-muted)' }}>
        {expired ? t('Initial password expired') : t('Not signed in yet · initial password until {date}', { date: fmt.date(user.initialPasswordExpiresAt) })}
      </div>
    );
  }
  return null;
}

function UserDialog({ user, onClose }: { user: AdminUser; onClose: () => void }) {
  const t = useT();
  const labs = useLabs();
  const { run, busy } = useAction();
  const pending = user.status === 'PENDING';
  const [r, setR] = useState<Role>(user.role ?? 'STUDENT');
  const [labId, setLabId] = useState(user.lab?.id ? String(user.lab.id) : '');
  const [head, setHead] = useState(!!user.labHead);
  const leavesLab = !!user.lab?.id && labId !== String(user.lab.id);
  const [st, setSt] = useState<UserStatus>(user.status ?? 'ACTIVE');
  const [reason, setReason] = useState('');
  const [temp, setTemp] = useState<string | null>(null);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [typedId, setTypedId] = useState('');
  const creditRule = useCreditRule();
  const [start, setStart] = useState('');
  const startN = start.trim() === '' ? 0 : Number(start);
  const startValid = Number.isFinite(startN) && startN >= 0;
  const keys = ['users', 'labs', 'credits'];

  const approve = () =>
    run(
      async () => {
        await api.post(`/api/v1/admin/users/${user.id}/approve`, { role: r, labId: labId ? Number(labId) : null });
        if (startN > 0) await api.post('/api/v1/admin/credits/grants', { userIds: [user.id], type: 'GRANT', amount: startN, memo: 'Starting credits' });
        return true;
      },
      startN > 0 ? t('Approved {id} with {n} starting credits.', { id: user.studentNo ?? '', n: fmt.credits(startN) }) : t('Approved {id}.', { id: user.studentNo }),
      keys,
    ).then((ok) => ok !== undefined && onClose());
  const save = () =>
    run(
      () =>
        api.patch(`/api/v1/admin/users/${user.id}`, {
          role: r,
          labId: labId ? Number(labId) : null,
          labHead: !!labId && head,
          status: st,
          dormantReason: st === 'DORMANT' && st !== user.status ? reason.trim() || null : undefined,
        }),
      t('Saved.'),
      keys,
    ).then((ok) => ok !== undefined && onClose());
  const reset = async () => {
    const res = await run(() => api.post<{ temporaryPassword?: string }>(`/api/v1/admin/users/${user.id}/reset-password`), t('Password reset.'), keys);
    if (res?.temporaryPassword) setTemp(res.temporaryPassword);
  };
  const remove = () => run(() => api.del(`/api/v1/admin/users/${user.id}`), pending ? t('Request declined.') : t('Account deleted.'), keys).then((ok) => ok !== undefined && onClose());

  if (confirmDelete) {
    const active = user.activeInstances ?? 0;
    return (
      <ConfirmDialog
        title={t('Delete the account {id}?', { id: user.studentNo ?? '' })}
        confirmLabel={t('Delete account')}
        danger
        busy={busy}
        confirmDisabled={active > 0 || typedId.trim() !== user.studentNo}
        onConfirm={remove}
        onClose={() => {
          setConfirmDelete(false);
          setTypedId('');
        }}
      >
        <div className="stack">
          {active > 0 && (
            <Alert tone="warn" title={t('This account has an active instance')}>
              {t('Stop its instances first, then delete the account.')}
            </Alert>
          )}
          <p>{t('The following are deleted together with the account of {name}. This cannot be undone.', { name: user.name ?? '' })}</p>
          <ul>
            <li>{t('Instance records')}</li>
            <li>{t('Credit history and the remaining credits')}</li>
            <li>{t('SSH keys')}</li>
            <li>{t('Homes on the storage, with every file in them')}</li>
          </ul>
          <p className="small muted">{t('For a graduate or someone on a leave of absence, set the status to Dormant instead. The files are kept and the account can be reactivated.')}</p>
          <Field label={t('To confirm, enter the student ID {id}.', { id: user.studentNo ?? '' })} htmlFor="u-del-id">
            <input id="u-del-id" className="input mono" value={typedId} onChange={(e) => setTypedId(e.target.value)} autoComplete="off" disabled={active > 0} />
          </Field>
        </div>
      </ConfirmDialog>
    );
  }

  return (
    <Modal
      title={pending ? t('Sign-up request from {name}', { name: user.name }) : t('{name} ({id})', { name: user.name, id: user.studentNo })}
      wide
      onClose={onClose}
      footer={
        pending ? (
          <>
            <button type="button" className="btn btn-danger-outline" onClick={remove} disabled={busy}>{t('Decline')}</button>
            <button type="button" className="btn btn-primary" onClick={approve} disabled={busy || !startValid}>{t('Approve')}</button>
          </>
        ) : (
          <>
            <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
            <button type="button" className="btn btn-primary" onClick={save} disabled={busy}>{t('Save')}</button>
          </>
        )
      }
    >
      <div className="stack">
        {pending && <p className="muted">{t('Student ID {id}, requested {when}. Declining deletes the request.', { id: user.studentNo, when: fmt.relative(user.createdAt) })}</p>}
        {!pending && user.approval && (
          <p className="small muted">
            {user.approval.via
              ? t('Created on {when} from the list “{list}”.', { when: fmt.dateTime(user.approval.at), list: (user.approval.via ?? '').replace(/^명단: /, '') })
              : t('Approved by {who} on {when}.', { who: user.approval.by ?? '—', when: fmt.dateTime(user.approval.at) })}
          </p>
        )}
        <div className="grid-2">
          <Field label={t('Role')} htmlFor="u-role" help={r === 'STUDENT' ? t('Students see course tiers only and run one instance at a time.') : undefined}>
            <select id="u-role" className="select" value={r} onChange={(e) => setR(e.target.value as Role)}>
              <option value="STUDENT">{t('Student')}</option>
              <option value="RESEARCHER">{t('Researcher')}</option>
              <option value="ADMIN">{t('Administrator')}</option>
            </select>
          </Field>
          <Field label={t('Lab')} htmlFor="u-lab">
            <select id="u-lab" className="select" value={labId} onChange={(e) => setLabId(e.target.value)}>
              <option value="">{t('None')}</option>
              {(labs.data ?? []).map((l) => <option key={l.id} value={l.id}>{l.name}</option>)}
            </select>
          </Field>
          {!pending && labId && (
            <div className="field">
              <label className="check">
                <input type="checkbox" checked={head} onChange={(e) => setHead(e.target.checked)} />
                <span>{t('Head of this lab')}</span>
              </label>
              <div className="help">{t('A head invites and removes members of the lab and sets how much of the lab credits each may use in a week.')}</div>
            </div>
          )}
          {!pending && leavesLab && (
            <Alert tone="warn">{t('Instances this user runs on the credits of {lab} stop one hour after the change. The user is told.', { lab: user.lab?.name ?? '' })}</Alert>
          )}
          {pending && (
            <Field
              label={t('Starting credits (optional)')}
              htmlFor="u-start"
              error={startValid ? undefined : t('Enter zero or a positive number.')}
              help={
                creditRule.data
                  ? t('Granted right after approval; the user sees it as “Starting credits” in their history. Without credits the user cannot start an instance.')
                  : t('Granted right after approval; the user sees it as “Starting credits” in their history.')
              }
            >
              <input id="u-start" type="number" min={0} step={1} inputMode="decimal" className="input" placeholder="0" value={start} onChange={(e) => setStart(e.target.value)} />
            </Field>
          )}
          {!pending && (
            <Field
              label={t('Status')}
              htmlFor="u-status"
              help={
                st === 'DISABLED'
                  ? t('A disabled user cannot sign in. Running instances are not stopped automatically.')
                  : st === 'DORMANT'
                    ? t('Dormant: for someone who left for now (graduation, leave of absence). Sign-in is refused and running instances stop; the files are kept and the account can be reactivated.')
                    : undefined
              }
            >
              <select id="u-status" className="select" value={st} onChange={(e) => setSt(e.target.value as UserStatus)}>
                <option value="ACTIVE">{t('Active')}</option>
                <option value="DORMANT">{t('Dormant')}</option>
                <option value="DISABLED">{t('Disabled')}</option>
              </select>
            </Field>
          )}
          {!pending && st === 'DORMANT' && st !== user.status && (
            <Field label={t('Reason')} htmlFor="u-reason" help={t('Kept with the account, e.g. graduation, leave of absence.')}>
              <input id="u-reason" className="input" maxLength={100} value={reason} placeholder={t('e.g. Graduation 2026')} onChange={(e) => setReason(e.target.value)} />
            </Field>
          )}
        </div>
        {!pending && (
          <>
            <div className="divider" />
            <div className="row-between">
              <div>
                <b>{t('Reset password')}</b>
                <p className="small muted">{t('Gives a temporary password; the user must change it at the next sign-in.')}</p>
              </div>
              <button type="button" className="btn" onClick={reset} disabled={busy}>{t('Reset password')}</button>
            </div>
            {temp && (
              <Alert tone="warn" title={t('Temporary password (shown once)')}>
                <CopyBox text={temp} />
              </Alert>
            )}
            {user.twoFactorEnabled && (
              <div className="row-between">
                <div>
                  <b>{t('Reset two-step sign-in')}</b>
                  <p className="small muted">{t('For someone who lost both the phone and the recovery codes. Check who you are talking to first; they can set it up again after signing in with the password.')}</p>
                </div>
                <button type="button" className="btn" onClick={() => run(() => api.post(`/api/v1/admin/users/${user.id}/2fa/reset`), t('Two-step sign-in turned off for {id}.', { id: user.studentNo ?? '' }), keys)} disabled={busy}>
                  {t('Reset')}
                </button>
              </div>
            )}
            <div className="row-between">
              <div>
                <b>{t('Delete account')}</b>
                <p className="small muted">{t('Deletes the account with its instance records, credit history and homes. For a graduate or someone on a leave of absence, use Dormant instead.')}</p>
              </div>
              <button type="button" className="btn btn-danger-outline" onClick={() => setConfirmDelete(true)}>{t('Delete')}</button>
            </div>
          </>
        )}
      </div>
    </Modal>
  );
}
