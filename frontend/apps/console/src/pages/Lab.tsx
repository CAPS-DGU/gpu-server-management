import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQueryClient } from '@tanstack/react-query';
import { UserPlus, Users } from 'lucide-react';
import {
  Alert,
  Badge,
  Card,
  ConfirmDialog,
  EmptyState,
  ErrorAlert,
  Field,
  Loading,
  Modal,
  PageHeader,
  Pagination,
  Stat,
  Summary,
  api,
  errorMessage,
  fmt,
  type LabInvitationReceived,
  type LabMember,
  type MyLab,
  useAuth,
  useT,
  useToast,
} from '@caps/shared';
import { labBlock, labPays } from '../lab';
import { useLabUsage, useMyLab } from '../queries';

/** Runs one change to the lab, says the result, and reads the lab (and the signed-in user, whose lab may have changed) again */
function useLabAction() {
  const qc = useQueryClient();
  const toast = useToast();
  const { reloadMe } = useAuth();
  const [busy, setBusy] = useState(false);
  const run = async (fn: () => Promise<unknown>, done: string, onError?: (message: string) => void): Promise<boolean> => {
    setBusy(true);
    try {
      await fn();
      toast.show(done);
      await Promise.all([qc.invalidateQueries({ queryKey: ['lab'] }), qc.invalidateQueries({ queryKey: ['notifications'] }), reloadMe()]);
      qc.invalidateQueries({ queryKey: ['instances'] });
      qc.invalidateQueries({ queryKey: ['instance'] });
      return true;
    } catch (e) {
      if (onError) onError(errorMessage(e));
      else toast.show(errorMessage(e), 'danger');
      qc.invalidateQueries({ queryKey: ['lab'] });
      return false;
    } finally {
      setBusy(false);
    }
  };
  return { run, busy };
}

/**
 * The user's lab: the credits its members share this week, who its heads are, the user's own limit and use, and the
 * usage the lab paid. A head also manages it here: invites by student ID, sets a weekly limit per member, hands the
 * head role over, removes a member. Invitations the user received are answered here, in a lab or not.
 */
export function LabPage() {
  const t = useT();
  const lab = useMyLab();
  const d = lab.data;
  if (lab.isLoading) return <Loading />;
  return (
    <>
      <PageHeader title={d?.lab?.name ?? t('Lab')} />
      <div className="stack">
        <ErrorAlert error={lab.error} />
        {(d?.received ?? []).map((r) => (
          <Received key={r.id} invitation={r} current={d?.lab?.name ?? null} head={!!d?.head} />
        ))}
        {d && !d.lab && (d.received ?? []).length === 0 && (
          <section className="card">
            <EmptyState icon={<Users size={24} />} title={t('You are not in a lab')}>
              {t('The head of a lab invites its members by student ID. An invitation appears here and in your notifications.')}
            </EmptyState>
          </section>
        )}
        {d?.lab && <MyLabView lab={d} />}
      </div>
    </>
  );
}

function Received({ invitation, current, head }: { invitation: LabInvitationReceived; current: string | null; head: boolean }) {
  const t = useT();
  const { run, busy } = useLabAction();
  const [confirming, setConfirming] = useState(false);
  const name = invitation.lab?.name ?? '';
  const accept = async () => {
    await run(() => api.post(`/api/v1/labs/invitations/${invitation.id}/accept`), t('You joined {lab}.', { lab: name }));
    setConfirming(false);
  };
  const decline = () => run(() => api.post(`/api/v1/labs/invitations/${invitation.id}/decline`), t('Invitation declined.'));
  return (
    <>
      <Alert
        tone="info"
        title={t('{lab} invited you', { lab: name })}
        action={
          <span className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
            <button type="button" className="btn btn-sm btn-primary" disabled={busy} onClick={() => (current ? setConfirming(true) : accept())}>
              {t('Accept')}
            </button>
            <button type="button" className="btn btn-sm" disabled={busy} onClick={decline}>
              {t('Decline invitation')}
            </button>
          </span>
        }
      >
        {invitation.invitedBy ? t('Invited by {name}.', { name: invitation.invitedBy }) + ' ' : ''}
        {t('You can accept until {date}.', { date: fmt.dateTime(invitation.expiresAt) })}
      </Alert>
      {confirming && (
        <ConfirmDialog title={t('Move to {lab}?', { lab: name })} confirmLabel={t('Move')} busy={busy} confirmDisabled={head} onConfirm={accept} onClose={() => setConfirming(false)}>
          <p>{t('A person belongs to one lab. You leave {current} and join {lab}.', { current: current ?? '', lab: name })}</p>
          {head ? (
            <p>{t('You are a head of {current}: hand the head role over to another member first.', { current: current ?? '' })}</p>
          ) : (
            <p>{t('Instances running on the credits of {current} stop one hour after you move. Files in your homes (~) are kept.', { current: current ?? '' })}</p>
          )}
        </ConfirmDialog>
      )}
    </>
  );
}

function MyLabView({ lab }: { lab: MyLab }) {
  const t = useT();
  const [usagePage, setUsagePage] = useState(0);
  const usage = useLabUsage(usagePage, true);
  const pays = labPays(lab);
  const block = labBlock(lab);
  const heads = (lab.heads ?? []).map((h) => h.name).join(', ');
  const usageRows = usage.data?.content ?? [];
  return (
    <>
      {!pays && <Alert tone="info">{t('This lab has no credits. An administrator sets the weekly credits of a lab.')}</Alert>}
      {block === 'lab' && (
        <Alert tone="warn" title={t('The lab credits for this week are used up')}>
          {t('They refill on {date}. Until then an instance can run on your own credits.', { date: fmt.date(lab.resetsOn) })}
        </Alert>
      )}
      {block === 'limit' && (
        <Alert tone="warn" title={t('You have used up your weekly limit of the lab credits')}>
          {t('It starts again on {date}. Until then an instance can run on your own credits. The head of the lab sets the limit.', { date: fmt.date(lab.resetsOn) })}
        </Alert>
      )}
      {pays && (
        <div className="grid-3">
          <Stat label={t('Lab credits left this week')} value={fmt.credits(lab.remaining)} hint={t('of {n}', { n: fmt.credits(lab.weeklyCredits) })} />
          <Stat
            label={t('Using now')}
            value={fmt.creditsPerHour(lab.burnRatePerHour ?? 0)}
            hint={lab.hoursLeft !== undefined && lab.hoursLeft !== null ? t('Lasts about {h} h at this rate', { h: fmt.number(lab.hoursLeft, 1) }) : undefined}
          />
          <Stat label={t('Refills on')} value={fmt.date(lab.resetsOn)} hint={t('Every Monday. Unused credits are not carried over.')} />
        </div>
      )}
      <Card title={t('Your use of the lab credits')}>
        <Summary
          items={[
            { label: t('Lab head'), value: heads || t('None yet. An administrator appoints the head.') },
            { label: t('Used by you this week'), value: fmt.credits(lab.myUsed) },
            { label: t('Your weekly limit'), value: lab.myWeeklyLimit === undefined || lab.myWeeklyLimit === null ? t('No limit') : fmt.credits(lab.myWeeklyLimit) },
            ...(pays ? [{ label: t('You can still use'), value: fmt.credits(lab.myAvailable) }] : []),
          ]}
        />
        {pays && (
          <p className="small muted" style={{ marginTop: 12 }}>
            {t('A new instance runs on the lab credits unless you choose your own. An instance’s settings show which credits it uses.')}
          </p>
        )}
      </Card>
      {lab.head && <Members lab={lab} />}
      <Card title={lab.head ? t('Usage paid by the lab') : t('Your usage paid by the lab')} flush>
        {usage.isLoading ? (
          <Loading />
        ) : usageRows.length === 0 ? (
          <EmptyState title={t('No usage yet')}>{t('Usage appears here when an instance that runs on the lab credits stops.')}</EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Date')}</th>
                  {lab.head && <th>{t('Member')}</th>}
                  <th>{t('Instance')}</th>
                  <th style={{ textAlign: 'right' }}>{t('Amount')}</th>
                </tr>
              </thead>
              <tbody>
                {usageRows.map((r) => (
                  <tr key={r.id}>
                    <td data-label={t('Date')}>{fmt.dateTime(r.createdAt)}</td>
                    {lab.head && <td data-label={t('Member')}>{r.member?.name ?? '—'}</td>}
                    <td data-label={t('Instance')} className="mono">
                      {r.instance ? lab.head ? r.instance.sshUsername : <Link to={`/instances/${r.instance.id}`}>{r.instance.sshUsername}</Link> : '—'}
                    </td>
                    <td className="num" data-label={t('Amount')} style={{ textAlign: 'right' }}>{fmt.credits(-(r.amount ?? 0))}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <Pagination page={usagePage} totalPages={usage.data?.totalPages ?? 0} total={usage.data?.totalElements ?? 0} onPage={setUsagePage} />
          </div>
        )}
      </Card>
    </>
  );
}

function Members({ lab }: { lab: MyLab }) {
  const t = useT();
  const { me } = useAuth();
  const { run, busy } = useLabAction();
  const [inviting, setInviting] = useState(false);
  const [limitOf, setLimitOf] = useState<LabMember | null>(null);
  const [handingTo, setHandingTo] = useState<LabMember | null>(null);
  const [removing, setRemoving] = useState<LabMember | null>(null);
  const members = lab.members ?? [];
  const invitations = lab.invitations ?? [];
  return (
    <>
      <Card
        title={t('Members')}
        flush
        actions={
          <button type="button" className="btn btn-sm btn-primary" onClick={() => setInviting(true)}>
            <UserPlus size={14} aria-hidden="true" />
            {t('Invite a member')}
          </button>
        }
      >
        <div className="table-wrap">
          <table className="table responsive">
            <thead>
              <tr>
                <th>{t('Member')}</th>
                <th style={{ textAlign: 'right' }}>{t('Used this week')}</th>
                <th style={{ textAlign: 'right' }}>{t('Weekly limit')}</th>
                <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
              </tr>
            </thead>
            <tbody>
              {members.map((m) => (
                <tr key={m.id}>
                  <td className="primary-cell" data-label={t('Member')}>
                    <b>{m.name}</b> {m.head && <Badge tone="accent" dot={false}>{t('Head')}</Badge>}
                    <div className="small muted mono">{m.studentNo}</div>
                  </td>
                  <td className="num" data-label={t('Used this week')} style={{ textAlign: 'right' }}>
                    {fmt.credits(m.used)}
                    {(m.running ?? 0) > 0 && <div className="small muted">{t('{n} running', { n: m.running ?? 0 })}</div>}
                  </td>
                  <td className="num" data-label={t('Weekly limit')} style={{ textAlign: 'right' }}>
                    {m.weeklyLimit === undefined || m.weeklyLimit === null ? t('No limit') : fmt.credits(m.weeklyLimit)}
                  </td>
                  <td className="actions">
                    <span style={{ display: 'inline-flex', gap: 6, flexWrap: 'wrap' }}>
                      <button type="button" className="btn btn-sm" onClick={() => setLimitOf(m)}>{t('Set limit')}</button>
                      {m.id !== me?.id && !m.head && <button type="button" className="btn btn-sm" onClick={() => setHandingTo(m)}>{t('Make head')}</button>}
                      {!m.head && <button type="button" className="btn btn-sm btn-danger-outline" onClick={() => setRemoving(m)}>{t('Remove from lab')}</button>}
                    </span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Card>
      {invitations.length > 0 && (
        <Card title={t('Pending invitations')} flush>
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Invited')}</th>
                  <th>{t('Invited by')}</th>
                  <th>{t('Expires')}</th>
                  <th className="actions"><span className="sr-only">{t('Actions')}</span></th>
                </tr>
              </thead>
              <tbody>
                {invitations.map((i) => (
                  <tr key={i.id}>
                    <td className="primary-cell" data-label={t('Invited')}>
                      <b>{i.name}</b>
                      <div className="small muted mono">{i.studentNo}</div>
                    </td>
                    <td data-label={t('Invited by')}>{i.invitedBy ?? '—'}</td>
                    <td data-label={t('Expires')}>{fmt.dateTime(i.expiresAt)}</td>
                    <td className="actions">
                      <button type="button" className="btn btn-sm" disabled={busy} onClick={() => run(() => api.del(`/api/v1/labs/mine/invitations/${i.id}`), t('Invitation canceled.'))}>
                        {t('Cancel invitation')}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
      )}
      {inviting && <InviteDialog onClose={() => setInviting(false)} />}
      {limitOf && <LimitDialog member={limitOf} onClose={() => setLimitOf(null)} />}
      {handingTo && (
        <ConfirmDialog
          title={t('Make {name} the head of the lab?', { name: handingTo.name ?? '' })}
          confirmLabel={t('Hand over')}
          busy={busy}
          onConfirm={async () => {
            await run(() => api.post(`/api/v1/labs/mine/members/${handingTo.id}/head`), t('Head role handed over.'));
            setHandingTo(null);
          }}
          onClose={() => setHandingTo(null)}
        >
          <p>{t('The head role moves from you to {name}. You stay in the lab as a member and can no longer invite, remove or set limits.', { name: handingTo.name ?? '' })}</p>
        </ConfirmDialog>
      )}
      {removing && (
        <ConfirmDialog
          title={t('Remove {name} from the lab?', { name: removing.name ?? '' })}
          confirmLabel={t('Remove from lab')}
          danger
          busy={busy}
          onConfirm={async () => {
            await run(() => api.del(`/api/v1/labs/mine/members/${removing.id}`), t('Removed from the lab.'));
            setRemoving(null);
          }}
          onClose={() => setRemoving(null)}
        >
          <p>{t('{name} can no longer use the lab credits. The account, its instances and its files stay.', { name: removing.name ?? '' })}</p>
          {(removing.running ?? 0) > 0 && <p>{t('Instances {name} runs on the lab credits stop in one hour. {name} is told now.', { name: removing.name ?? '' })}</p>}
        </ConfirmDialog>
      )}
    </>
  );
}

function InviteDialog({ onClose }: { onClose: () => void }) {
  const t = useT();
  const { run, busy } = useLabAction();
  const [studentNo, setStudentNo] = useState('');
  // The answer about this student ID (no such account, already a member, already invited) belongs under the field
  const [error, setError] = useState<string | null>(null);
  const send = async () => {
    setError(null);
    if (await run(() => api.post('/api/v1/labs/mine/invitations', { studentNo: studentNo.trim() }), t('Invitation sent.'), setError)) onClose();
  };
  return (
    <Modal
      title={t('Invite a member')}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={send} disabled={busy || !studentNo.trim()}>{t('Send invitation')}</button>
        </>
      }
    >
      <Field
        label={t('Student ID')}
        htmlFor="invite-student-no"
        help={t('The person sees the invitation in their console and joins by accepting it. It can be accepted for 7 days.')}
        error={error ?? undefined}
      >
        <input id="invite-student-no" className="input" inputMode="numeric" autoComplete="off" maxLength={20} value={studentNo} onChange={(e) => { setStudentNo(e.target.value); setError(null); }} onKeyDown={(e) => e.key === 'Enter' && studentNo.trim() && send()} />
      </Field>
    </Modal>
  );
}

function LimitDialog({ member, onClose }: { member: LabMember; onClose: () => void }) {
  const t = useT();
  const { run, busy } = useLabAction();
  const had = member.weeklyLimit !== undefined && member.weeklyLimit !== null;
  const [limited, setLimited] = useState(had);
  const [amount, setAmount] = useState(had ? String(member.weeklyLimit) : '');
  const value = Number(amount);
  const invalid = limited && (amount.trim() === '' || !Number.isFinite(value) || value < 0);
  const save = async () => {
    if (await run(() => api.put(`/api/v1/labs/mine/members/${member.id}/weekly-limit`, { weeklyLimit: limited ? value : null }), t('Limit saved.'))) onClose();
  };
  return (
    <Modal
      title={t('Weekly limit of {name}', { name: member.name ?? '' })}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>{t('Cancel')}</button>
          <button type="button" className="btn btn-primary" onClick={save} disabled={busy || invalid}>{t('Save')}</button>
        </>
      }
    >
      <div className="stack-sm">
        <label className="check">
          <input type="radio" name="limit-kind" checked={!limited} onChange={() => setLimited(false)} />
          <span>{t('No limit')}</span>
        </label>
        <label className="check">
          <input type="radio" name="limit-kind" checked={limited} onChange={() => setLimited(true)} />
          <span>{t('Up to this many lab credits a week')}</span>
        </label>
        {limited && (
          <Field label={t('Weekly limit')} htmlFor="limit-amount" error={amount.trim() !== '' && invalid ? t('Enter a number, 0 or more.') : undefined}>
            <input id="limit-amount" className="input" type="number" min={0} step="0.01" inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} />
          </Field>
        )}
        <p className="small muted">
          {t('Used so far this week: {n}.', { n: fmt.credits(member.used) })}{' '}
          {t('At the limit, instances this member runs on the lab credits are stopped, with a notice an hour before. Files in homes are kept.')}
        </p>
      </div>
    </Modal>
  );
}
