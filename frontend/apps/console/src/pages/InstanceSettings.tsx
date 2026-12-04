// The settings of an instance (정상원, 12-03 C). One row per setting: what it is, its value, its control (the layout of
// Google Cloud's VM edit page and AWS "Instance settings"). Settings belong to the instance name, so they stay when the
// instance is started again. A setting that needs a stopped instance stays visible while it runs, disabled, with the
// reason on it; the settings that can change at any time are simply editable.
import { useState, type ReactNode } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Alert, Card, ConfirmDialog, Field, Modal, OsLogo, TierName, errorMessage, fmt, isActive, type InstanceDetail, useT, useToast } from '@caps/shared';
import { labPays } from '../lab';
import { keyExpired, useDeleteHome, useImages, useMyLab, useSshKeys, useUpdateInstanceSettings } from '../queries';
import { imageLabel } from './CreateInstance';

function Row({ name, children, action, note }: { name: string; children: ReactNode; action?: ReactNode; note?: ReactNode }) {
  return (
    <div className="setting-row">
      <div className="setting-name">{name}</div>
      <div className="setting-body">
        {children}
        {note && <div className="setting-note">{note}</div>}
      </div>
      <div className="setting-action">{action}</div>
    </div>
  );
}

export function InstanceSettingsCard({ instance: i }: { instance: InstanceDetail }) {
  const t = useT();
  const toast = useToast();
  const navigate = useNavigate();
  const update = useUpdateInstanceSettings(i.id!);
  const remove = useDeleteHome();
  const s = i.settings!;
  const active = isActive(i.status);
  const limit = s.runTimeLimitHours ?? null;
  const maxHours = limit ?? 720;
  const [editing, setEditing] = useState<'memo' | 'stop' | 'keys' | 'env' | null>(null);
  const [keyChoice, setKeyChoice] = useState<{ only: boolean; ids: number[] }>({ only: false, ids: [] });
  // keys that still open a connection; an expired key cannot be chosen
  const usableKeys = (useSshKeys().data ?? []).filter((k) => !keyExpired(k));
  const chosenKeys = s.sshKeyIds ? usableKeys.filter((k) => s.sshKeyIds!.includes(k.id!)) : usableKeys;
  const [memo, setMemo] = useState('');
  const [stop, setStop] = useState({ on: false, hours: '' });
  const [deleting, setDeleting] = useState(false);
  const [resetting, setResetting] = useState(false);
  // The software image is a setting like the others: chosen here while the instance is stopped, used by the next start
  // (Runpod "Edit Pod"; AWS "Change instance type" for the stopped-only rule). `image` is what the next start uses.
  const images = useImages();
  const [imagePick, setImagePick] = useState<number | null>(null);
  const [imageChoosing, setImageChoosing] = useState(false);
  // Which credits the next start uses: the lab's (the default for a member of a lab that has credits) or the user's own.
  // Shown only where there is a choice, or where "my credits" was chosen earlier
  const myLab = useMyLab();
  const canChoosePayer = labPays(myLab.data) || !!s.payPersonal;
  const [payerPick, setPayerPick] = useState<boolean | null>(null);
  const nextImage = s.imageId != null ? images.data?.find((x) => x.id === s.imageId) : undefined;
  const image = nextImage ?? i.image;
  const imageGone = !!images.data && image?.id != null && !images.data.some((x) => x.id === image.id);
  const [typed, setTyped] = useState('');
  // Environment variables (정상원, 12-03 C): rows of name and value, edited as a whole and saved, as in Runpod's
  // "Edit Pod" and the AWS Lambda console. They reach the instance when it starts, so they are a stopped-only setting.
  const [envRows, setEnvRows] = useState<{ name: string; value: string }[]>([]);
  const envProblem = (row: { name: string; value: string }, at: number): string | null => {
    const name = row.name.trim();
    if (!name) return t('Enter a name.');
    if (!/^[A-Za-z_][A-Za-z0-9_]{0,63}$/.test(name)) return t('Use letters, digits and underscores, and do not start with a digit.');
    if (envRows.findIndex((x) => x.name.trim() === name) !== at) return t('This name is already in the list.');
    if (/["\n\r]/.test(row.value)) return t('A value cannot contain a double quote or a line break.');
    return null;
  };
  // a row left empty is simply not saved
  const envFilled = (row: { name: string; value: string }) => row.name.trim() !== '' || row.value !== '';
  const envInvalid = envRows.some((row, at) => envFilled(row) && envProblem(row, at) !== null);
  const createLink = `/instances/new?tier=${i.tier?.id ?? ''}&name=${i.name ?? ''}`;
  const hours = Number(stop.hours);
  const stopValid = !stop.on || (Number.isInteger(hours) && hours >= 1 && hours <= maxHours);

  const save = async (body: Parameters<typeof update.mutateAsync>[0], done: string) => {
    try {
      await update.mutateAsync(body);
      toast.show(done);
      setEditing(null);
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    }
  };
  const doDelete = async () => {
    try {
      await remove.mutateAsync(i.sshUsername!);
      toast.show(t('Deleted {name}.', { name: i.sshUsername ?? '' }));
      navigate('/instances');
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
      setDeleting(false);
      setTyped('');
    }
  };
  const stoppedOnly = t('Can be changed after the instance is stopped.');

  return (
    <Card title={t('Settings')}>
      {active && <p className="small muted" style={{ margin: '0 0 14px' }}>{t('Some settings can be changed only after the instance is stopped.')}</p>}
      <div className="settings-list">
        <Row
          name={t('Memo')}
          note={editing === 'memo' ? t('Only you see it. It is shown in the instance list. Up to 200 characters.') : undefined}
          action={
            editing === 'memo' ? undefined : (
              <button type="button" className="btn btn-sm" onClick={() => { setMemo(s.memo ?? ''); setEditing('memo'); }}>
                {t('Edit')}
              </button>
            )
          }
        >
          {editing === 'memo' ? (
            <form className="row" style={{ gap: 8, flexWrap: 'wrap' }} onSubmit={(e) => { e.preventDefault(); save({ memo }, t('Saved.')); }}>
              <input className="input" style={{ flex: '1 1 240px', minWidth: 0 }} value={memo} maxLength={200} aria-label={t('Memo')} autoFocus onChange={(e) => setMemo(e.target.value)} />
              <button type="submit" className="btn btn-primary" disabled={update.isPending}>{t('Save')}</button>
              <button type="button" className="btn" onClick={() => setEditing(null)}>{t('Cancel')}</button>
            </form>
          ) : s.memo ? (
            <span style={{ overflowWrap: 'anywhere' }}>{s.memo}</span>
          ) : (
            <span className="muted">{t('None')}</span>
          )}
        </Row>

        <Row
          name={t('Automatic stop')}
          note={
            <>
              {t('Stops the instance after it has run this long, so a forgotten instance does not keep using credits.')}
              {limit ? ` ${t('This GPU-memory choice has a run-time limit of {h} hours; the instance stops by then in any case.', { h: limit })}` : ''}
            </>
          }
          action={
            editing === 'stop' ? undefined : (
              <button type="button" className="btn btn-sm" onClick={() => { setStop({ on: !!s.autoStopHours, hours: String(s.autoStopHours ?? Math.min(2, maxHours)) }); setEditing('stop'); }}>
                {t('Change')}
              </button>
            )
          }
        >
          {editing === 'stop' ? (
            <form className="stack" style={{ gap: 8 }} onSubmit={(e) => { e.preventDefault(); if (stopValid) save({ autoStopHours: stop.on ? hours : 0 }, t('Saved.')); }}>
              <label className="check">
                <input type="radio" name="is-stop" checked={!stop.on} onChange={() => setStop({ ...stop, on: false })} />
                <span>{t('Off')}</span>
              </label>
              <label className="check">
                <input type="radio" name="is-stop" checked={stop.on} onChange={() => setStop({ ...stop, on: true })} />
                <span>{t('Stop after a set run time')}</span>
              </label>
              {stop.on && (
                <div className="row" style={{ gap: 8, alignItems: 'center' }}>
                  <input id="is-stop-hours" type="number" min={1} max={maxHours} className="input" style={{ width: 110 }} value={stop.hours} aria-label={t('Automatic stop (hours)')} onChange={(e) => setStop({ on: true, hours: e.target.value })} />
                  <span>{t('hours')}</span>
                </div>
              )}
              {!stopValid && <div className="small" style={{ color: 'var(--danger)' }}>{t('Enter whole hours from 1 to {max}.', { max: maxHours })}</div>}
              <div className="row" style={{ gap: 8 }}>
                <button type="submit" className="btn btn-primary" disabled={update.isPending || !stopValid}>{t('Save')}</button>
                <button type="button" className="btn" onClick={() => setEditing(null)}>{t('Cancel')}</button>
              </div>
            </form>
          ) : s.autoStopHours ? (
            t('After {h} hours of run time', { h: s.autoStopHours })
          ) : (
            t('Off')
          )}
        </Row>

        <Row
          name={t('SSH keys')}
          note={t('The SSH keys that can connect to this instance. A change applies within a few seconds, also while the instance is running.')}
          action={
            editing === 'keys' ? undefined : (
              <button type="button" className="btn btn-sm" onClick={() => { setKeyChoice({ only: !!s.sshKeyIds, ids: s.sshKeyIds ? chosenKeys.map((k) => k.id!) : [] }); setEditing('keys'); }}>
                {t('Change')}
              </button>
            )
          }
        >
          {editing === 'keys' ? (
            <form className="stack" style={{ gap: 8 }} onSubmit={(e) => { e.preventDefault(); save(keyChoice.only ? { sshKeyIds: keyChoice.ids } : { allSshKeys: true }, t('Saved.')); }}>
              <label className="check">
                <input type="radio" name="is-keys" checked={!keyChoice.only} onChange={() => setKeyChoice({ ...keyChoice, only: false })} />
                <span>{t('All my SSH keys')}</span>
              </label>
              <label className="check">
                <input type="radio" name="is-keys" checked={keyChoice.only} onChange={() => setKeyChoice({ ...keyChoice, only: true })} />
                <span>{t('Only the keys I choose')}</span>
              </label>
              {keyChoice.only && (
                <div className="stack" style={{ gap: 6, paddingLeft: 24 }}>
                  {usableKeys.length === 0 && <span className="small muted">{t('You have no usable SSH key.')} <Link to="/ssh-keys">{t('SSH keys')}</Link></span>}
                  {usableKeys.map((k) => (
                    <label key={k.id} className="check">
                      <input
                        type="checkbox"
                        checked={keyChoice.ids.includes(k.id!)}
                        onChange={(e) => setKeyChoice({ only: true, ids: e.target.checked ? [...keyChoice.ids, k.id!] : keyChoice.ids.filter((id) => id !== k.id) })}
                      />
                      <span>{k.name}</span>
                    </label>
                  ))}
                  {usableKeys.length > 0 && keyChoice.ids.length === 0 && <div className="small" style={{ color: 'var(--danger)' }}>{t('Choose at least one key.')}</div>}
                </div>
              )}
              <div className="row" style={{ gap: 8 }}>
                <button type="submit" className="btn btn-primary" disabled={update.isPending || (keyChoice.only && keyChoice.ids.length === 0)}>{t('Save')}</button>
                <button type="button" className="btn" onClick={() => setEditing(null)}>{t('Cancel')}</button>
              </div>
            </form>
          ) : !s.sshKeyIds ? (
            t('All my SSH keys')
          ) : chosenKeys.length > 0 ? (
            <span style={{ overflowWrap: 'anywhere' }}>{chosenKeys.map((k) => k.name).join(', ')}</span>
          ) : (
            <span style={{ color: 'var(--danger)' }}>{t('None of the chosen keys can be used any more. Choose again.')}</span>
          )}
        </Row>

        <Row
          name={t('Deletion protection')}
          note={t('While it is on, this instance and its home cannot be deleted. A home that is not used for 90 days is still deleted.')}
          action={
            <button type="button" className="btn btn-sm" disabled={update.isPending} onClick={() => save({ deleteProtected: !s.deleteProtected }, s.deleteProtected ? t('Deletion protection turned off.') : t('Deletion protection turned on.'))}>
              {s.deleteProtected ? t('Turn off') : t('Turn on')}
            </button>
          }
        >
          {s.deleteProtected ? t('On') : t('Off')}
        </Row>

        <Row
          name="JupyterLab"
          note={image?.packages === false ? undefined : active ? stoppedOnly : t('Applies the next time the instance starts. While it is off, JupyterLab and TensorBoard cannot be opened in the web browser.')}
          action={
            image?.packages === false ? undefined : (
              <button type="button" className="btn btn-sm" disabled={active || update.isPending} onClick={() => save({ jupyter: !s.jupyter }, t('Saved.'))}>
                {s.jupyter ? t('Turn off') : t('Turn on')}
              </button>
            )
          }
        >
          {image?.packages === false ? <span className="muted">{t('Not included in this image')}</span> : s.jupyter ? t('On') : t('Off')}
        </Row>

        <Row
          name={t('Environment variables')}
          note={
            editing === 'env'
              ? t('Values are saved as text, not as secrets. Keep a password or a key you cannot revoke in a file in your home (~) instead.')
              : active ? stoppedOnly
              : t('Set in the instance when it starts, for SSH sessions and JupyterLab. Applies the next time the instance starts.')
          }
          action={
            editing === 'env' ? undefined : (
              <button type="button" className="btn btn-sm" disabled={active || update.isPending} onClick={() => { setEnvRows((s.env ?? []).map((x) => ({ name: x.name ?? '', value: x.value ?? '' }))); setEditing('env'); }}>
                {t('Edit')}
              </button>
            )
          }
        >
          {editing === 'env' ? (
            <form className="stack" style={{ gap: 8 }} onSubmit={(e) => { e.preventDefault(); save({ env: envRows.filter(envFilled).map((x) => ({ name: x.name.trim(), value: x.value })) }, t('Saved.')); }}>
              {envRows.length === 0 && <span className="muted">{t('No environment variables.')}</span>}
              {envRows.map((row, at) => {
                const problem = envFilled(row) ? envProblem(row, at) : null;
                return (
                  <div className="env-row" key={at}>
                    <input className="input mono" value={row.name} maxLength={64} placeholder={t('Name')} aria-label={t('Name')} aria-invalid={!!problem} autoComplete="off" autoCapitalize="off" spellCheck={false} autoFocus={at === envRows.length - 1 && !row.name}
                      onChange={(e) => setEnvRows(envRows.map((x, n) => (n === at ? { ...x, name: e.target.value } : x)))} />
                    <input className="input mono" value={row.value} maxLength={1000} placeholder={t('Value')} aria-label={t('Value')} autoComplete="off" autoCapitalize="off" spellCheck={false}
                      onChange={(e) => setEnvRows(envRows.map((x, n) => (n === at ? { ...x, value: e.target.value } : x)))} />
                    <button type="button" className="btn btn-sm" onClick={() => setEnvRows(envRows.filter((_, n) => n !== at))}>{t('Remove')}</button>
                    {problem && <div className="field-error env-row-error">{problem}</div>}
                  </div>
                );
              })}
              <div>
                <button type="button" className="btn btn-sm" disabled={envRows.length >= 32} onClick={() => setEnvRows([...envRows, { name: '', value: '' }])}>
                  {t('Add environment variable')}
                </button>
              </div>
              <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
                <button type="submit" className="btn btn-primary" disabled={update.isPending || envInvalid}>{t('Save')}</button>
                <button type="button" className="btn" onClick={() => setEditing(null)}>{t('Cancel')}</button>
              </div>
            </form>
          ) : s.env?.length ? (
            <span className="mono" style={{ overflowWrap: 'anywhere' }}>{s.env.map((x) => x.name).join(', ')}</span>
          ) : (
            <span className="muted">{t('None')}</span>
          )}
        </Row>

        {/* The system disk: what the user installed with sudo outside the home. Kept between runs since 12-04
            (정상원, 12-03 I); "Reset" is the way back to the image (AWS "Replace root volume" → "Launch state"). */}
        {s.system && (
          <Row
            name={t('System disk')}
            note={t('Software you install with sudo and files you change outside your home (~) are saved when the instance stops and are there again at the next start, on any GPU server.')}
            action={
              s.system.resetRequested ? (
                <button type="button" className="btn btn-sm" disabled={update.isPending} onClick={() => save({ resetSystem: false }, t('Reset cancelled.'))}>
                  {t('Cancel reset')}
                </button>
              ) : (
                <button type="button" className="btn btn-sm" disabled={update.isPending} onClick={() => setResetting(true)}>
                  {t('Reset')}
                </button>
              )
            }
          >
            {s.system.resetRequested
              ? t('Resets at the next start')
              : s.system.savedAt
                ? t('{size} saved · {when}', { size: fmt.gpuMem(Math.max(1, (s.system.savedBytes ?? 0) / 1048576)), when: fmt.dateTime(s.system.savedAt) })
                : t('Nothing saved yet')}
          </Row>
        )}

        <Row
          name={t('Instance tier')}
          note={active ? stoppedOnly : undefined}
          action={
            active ? (
              <button type="button" className="btn btn-sm" disabled>{t('Start with another tier')}</button>
            ) : (
              <Link to={createLink} className="btn btn-sm">{t('Start with another tier')}</Link>
            )
          }
        >
          <TierName name={i.tier?.name} color={i.tier?.color} />
        </Row>

        {canChoosePayer && (
          <Row
            name={t('Credits to use')}
            note={
              active && !!i.paidLab === !!s.payPersonal
                ? t('Applies the next time the instance starts. This run uses {credits}.', { credits: i.paidLab ? t('Lab credits ({lab})', { lab: i.paidLab.name ?? '' }) : t('My credits') })
                : undefined
            }
            action={
              <button type="button" className="btn btn-sm" disabled={update.isPending || !labPays(myLab.data)} onClick={() => setPayerPick(!!s.payPersonal)}>
                {t('Change')}
              </button>
            }
          >
            {s.payPersonal ? t('My credits') : t('Lab credits ({lab})', { lab: myLab.data?.lab?.name ?? '' })}
          </Row>
        )}

        <Row
          name={t('Software image')}
          note={
            active ? stoppedOnly
              : imageGone ? t('This software image is no longer offered. Choose another one to start the instance.')
              : nextImage && i.image ? t('Applies the next time the instance starts. The last run used {image}.', { image: imageLabel(i.image) })
              : undefined
          }
          action={
            <button type="button" className="btn btn-sm" disabled={active || update.isPending || !images.data} onClick={() => { setImagePick(imageGone ? null : (image?.id ?? null)); setImageChoosing(true); }}>
              {t('Change')}
            </button>
          }
        >
          {image ? <><OsLogo name={image.osName ?? image.name} />{imageLabel(image)}</> : '—'}
        </Row>

        <Row
          name={t('Delete instance')}
          note={active ? t('Can be deleted after the instance is stopped.') : s.deleteProtected ? t('Turn off deletion protection to delete it.') : undefined}
          action={
            <button type="button" className="btn btn-sm btn-danger-outline" disabled={active || !!s.deleteProtected} onClick={() => setDeleting(true)}>
              {t('Delete')}
            </button>
          }
        >
          {t('Deletes this instance and every file in its home (~). This cannot be undone.')}
        </Row>
      </div>

      {resetting && (
        <ConfirmDialog
          title={t('Reset the system disk of {name}?', { name: i.sshUsername ?? '' })}
          confirmLabel={t('Reset at the next start')}
          danger
          busy={update.isPending}
          onConfirm={async () => { await save({ resetSystem: true }, t('The system disk resets at the next start.')); setResetting(false); }}
          onClose={() => setResetting(false)}
        >
          <p>{t('The next time this instance starts, everything you installed with sudo and every file you changed outside your home (~) is removed, and the instance starts from its software image. This cannot be undone once it has started.')}</p>
          <p>{t('Files in your home (~) are kept.')}</p>
        </ConfirmDialog>
      )}

      {payerPick !== null && (
        <Modal
          title={t('Change the credits to use')}
          onClose={() => setPayerPick(null)}
          footer={
            <>
              <button type="button" className="btn" onClick={() => setPayerPick(null)}>{t('Cancel')}</button>
              <button
                type="button"
                className="btn btn-primary"
                disabled={update.isPending || payerPick === !!s.payPersonal}
                onClick={async () => { await save({ payPersonal: payerPick }, t('Saved.')); setPayerPick(null); }}
              >
                {t('Save')}
              </button>
            </>
          }
        >
          <div className="stack">
            <p>{t('The instance {name} uses the credits you choose here from the next time it starts.', { name: i.sshUsername ?? '' })}</p>
            <div className="stack" style={{ gap: 6 }} role="radiogroup" aria-label={t('Credits to use')}>
              <label className="check">
                <input type="radio" name="is-payer" checked={!payerPick} onChange={() => setPayerPick(false)} />
                <span>
                  {t('Lab credits ({lab})', { lab: myLab.data?.lab?.name ?? '' })}
                  <span className="muted"> · {t('{n} left this week', { n: fmt.credits(myLab.data?.myAvailable) })}</span>
                </span>
              </label>
              <label className="check">
                <input type="radio" name="is-payer" checked={payerPick} onChange={() => setPayerPick(true)} />
                <span>{t('My credits')}</span>
              </label>
            </div>
          </div>
        </Modal>
      )}
      {imageChoosing && images.data && (
        <Modal
          title={t('Change the software image')}
          onClose={() => setImageChoosing(false)}
          footer={
            <>
              <button type="button" className="btn" onClick={() => setImageChoosing(false)} disabled={update.isPending}>{t('Cancel')}</button>
              <button
                type="button"
                className="btn btn-primary"
                disabled={update.isPending || imagePick == null || imagePick === image?.id}
                onClick={async () => { if (imagePick != null) { await save({ imageId: imagePick }, t('Saved.')); setImageChoosing(false); } }}
              >
                {t('Save')}
              </button>
            </>
          }
        >
          <div className="stack">
            <p>{t('The instance {name} starts with the software image you choose here the next time it starts. Files in your home (~) are kept.', { name: i.sshUsername ?? '' })}</p>
            <div className="stack" style={{ gap: 6 }} role="radiogroup" aria-label={t('Software image')}>
              {[...images.data]
                .sort((a, b) => (a.osName ?? a.name ?? '').localeCompare(b.osName ?? b.name ?? '') || Number(a.packages === false) - Number(b.packages === false))
                .map((x) => (
                  <label className="check" key={x.id}>
                    <input type="radio" name="is-image" checked={imagePick === x.id} onChange={() => setImagePick(x.id ?? null)} />
                    <span>
                      <OsLogo name={x.osName ?? x.name} />{imageLabel(x)}
                      {x.packages === false && <span className="muted"> · {t('Operating system only')}</span>}
                      {x.id === i.image?.id && <span className="muted"> · {t('used by the last run')}</span>}
                    </span>
                  </label>
                ))}
            </div>
            {s.system?.savedAt && !s.system.resetRequested && (
              <Alert tone="info">{t('What you installed with sudo is not carried over to another software image. It has to be installed again there, and when that run stops its system disk replaces the saved one.')}</Alert>
            )}
          </div>
        </Modal>
      )}

      {deleting && (
        <Modal
          title={t('Delete instance')}
          onClose={() => { setDeleting(false); setTyped(''); }}
          footer={
            <>
              <button type="button" className="btn" onClick={() => { setDeleting(false); setTyped(''); }} disabled={remove.isPending}>{t('Cancel')}</button>
              <button type="button" className="btn btn-danger" onClick={doDelete} disabled={remove.isPending || typed.trim() !== i.sshUsername}>
                {remove.isPending && <span className="spinner" style={{ width: 14, height: 14 }} aria-hidden="true" />}
                {t('Delete')}
              </button>
            </>
          }
        >
          <div className="stack">
            <p>{t('Permanently delete the instance {name}? You cannot undo this.', { name: i.sshUsername ?? '' })}</p>
            <Alert tone="warn">{t('All files in the home are deleted.')}</Alert>
            <Field label={t('To confirm, enter the name of the instance.')} htmlFor="is-confirm">
              <input id="is-confirm" className="input mono" value={typed} placeholder={i.sshUsername ?? ''} autoComplete="off" spellCheck={false} onChange={(e) => setTyped(e.target.value)} />
            </Field>
          </div>
        </Modal>
      )}
    </Card>
  );
}
