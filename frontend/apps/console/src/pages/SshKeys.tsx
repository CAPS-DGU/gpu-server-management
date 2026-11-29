import { useState, type FormEvent } from 'react';
import { KeyRound, Plus } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { Alert, ConfirmDialog, CopyBox, EmptyState, ErrorAlert, Field, Loading, Modal, PageHeader, api, checkSshKey, errorMessage, fmt, type SshKey, useAuth, useT, useToast } from '@caps/shared';
import { useSshKeys } from '../queries';

export function SshKeysPage() {
  const t = useT();
  const keys = useSshKeys();
  const qc = useQueryClient();
  const { reloadMe } = useAuth();
  const toast = useToast();
  const [adding, setAdding] = useState(false);
  const [removing, setRemoving] = useState<SshKey | null>(null);
  const [busy, setBusy] = useState(false);

  const changed = () => {
    qc.invalidateQueries({ queryKey: ['ssh-keys'] });
    reloadMe();
  };

  const remove = async () => {
    if (!removing) return;
    setBusy(true);
    try {
      await api.del(`/api/v1/users/me/ssh-keys/${removing.id}`);
      toast.show(t('Removed the key “{name}”.', { name: removing.name }));
      changed();
    } catch (e) {
      toast.show(errorMessage(e), 'danger');
    } finally {
      setBusy(false);
      setRemoving(null);
    }
  };

  const rows = keys.data ?? [];
  return (
    <>
      <PageHeader
        title={t('SSH keys')}
        description={t('Public keys that may log in to your instances. Changes take effect within a few seconds, also for instances that are already running.')}
        actions={
          <button type="button" className="btn btn-primary" onClick={() => setAdding(true)}>
            <Plus size={16} aria-hidden="true" />
            {t('Add SSH key')}
          </button>
        }
      />
      <section className="card">
        {keys.isLoading ? (
          <Loading />
        ) : keys.error ? (
          <div className="card-body">
            <ErrorAlert error={keys.error} />
          </div>
        ) : rows.length === 0 ? (
          <EmptyState
            icon={<KeyRound size={24} />}
            title={t('No SSH keys yet')}
            action={
              <button type="button" className="btn btn-primary" onClick={() => setAdding(true)}>
                <Plus size={16} aria-hidden="true" />
                {t('Add SSH key')}
              </button>
            }
          >
            {t('Add the public key of each computer you connect from.')}
          </EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="table responsive">
              <thead>
                <tr>
                  <th>{t('Name')}</th>
                  <th>{t('Type')}</th>
                  <th>{t('Fingerprint')}</th>
                  <th>{t('Added')}</th>
                  <th className="actions">
                    <span className="sr-only">{t('Actions')}</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((k) => (
                  <tr key={k.id}>
                    <td className="primary-cell" data-label={t('Name')}>
                      {k.name}
                    </td>
                    <td className="mono small" data-label={t('Type')}>
                      {k.keyType}
                    </td>
                    <td className="mono small" data-label={t('Fingerprint')} style={{ overflowWrap: 'anywhere' }}>
                      {k.fingerprint}
                    </td>
                    <td data-label={t('Added')}>{fmt.date(k.createdAt)}</td>
                    <td className="actions">
                      <button type="button" className="btn btn-sm btn-danger-outline" onClick={() => setRemoving(k)}>
                        {t('Remove')}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <HowToGenerate />

      {adding && <AddKeyDialog onClose={() => setAdding(false)} onAdded={changed} />}
      {removing && (
        <ConfirmDialog title={t('Remove “{name}”?', { name: removing.name })} confirmLabel={t('Remove key')} danger busy={busy} onConfirm={remove} onClose={() => setRemoving(null)}>
          <p>{t('Logins with this key stop working within a few seconds, on all your instances.')}</p>
        </ConfirmDialog>
      )}
    </>
  );
}

export function AddKeyDialog({ onClose, onAdded }: { onClose: () => void; onAdded: () => void }) {
  const t = useT();
  const toast = useToast();
  const [name, setName] = useState('');
  const [key, setKey] = useState('');
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const keyError = checkSshKey(key);
  const nameError = name.trim() ? (name.trim().length > 50 ? t('Use at most 50 characters.') : undefined) : t('Give the key a name, e.g. the computer it is on.');

  const submit = async (e?: FormEvent) => {
    e?.preventDefault();
    setTouched(true);
    if (keyError || nameError) return;
    setBusy(true);
    setError(null);
    try {
      await api.post('/api/v1/users/me/ssh-keys', { name: name.trim(), publicKey: key.trim() });
      toast.show(t('Added the key “{name}”.', { name: name.trim() }));
      onAdded();
      onClose();
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      title={t('Add SSH key')}
      wide
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose}>
            {t('Cancel')}
          </button>
          <button type="button" className="btn btn-primary" onClick={() => submit()} disabled={busy}>
            {t('Add key')}
          </button>
        </>
      }
    >
      <form className="stack" onSubmit={submit} noValidate>
        {error && <Alert tone="danger">{error}</Alert>}
        <Field label={t('Name')} htmlFor="key-name" error={touched ? nameError : undefined}>
          <input id="key-name" className="input" value={name} maxLength={50} placeholder={t('e.g. Laptop')} onChange={(e) => setName(e.target.value)} />
        </Field>
        <Field label={t('Public key')} htmlFor="key-body" error={touched ? keyError : undefined} help={t('The one line in your .pub file, starting with ssh-ed25519, ssh-rsa or ecdsa-sha2-.')}>
          <textarea id="key-body" className="textarea" rows={4} spellCheck={false} placeholder="ssh-ed25519 AAAA… you@laptop" value={key} onChange={(e) => setKey(e.target.value)} aria-invalid={touched && !!keyError} />
        </Field>
      </form>
    </Modal>
  );
}

function HowToGenerate() {
  const t = useT();
  const [os, setOs] = useState<'unix' | 'win'>(() => (navigator.userAgent.includes('Windows') ? 'win' : 'unix'));
  return (
    <section className="card" style={{ marginTop: 16 }}>
      <div className="card-header">
        <h2>{t('Don’t have a key?')}</h2>
        <div className="tabs" role="tablist" style={{ margin: 0, border: 0 }}>
          <button type="button" role="tab" aria-selected={os === 'unix'} onClick={() => setOs('unix')}>
            macOS / Linux
          </button>
          <button type="button" role="tab" aria-selected={os === 'win'} onClick={() => setOs('win')}>
            Windows
          </button>
        </div>
      </div>
      <div className="card-body">
        <ol className="steps">
          <li>
            <div className="stack-sm">
              <span>{os === 'win' ? t('Open PowerShell and create a key (press Enter to accept the defaults):') : t('Open a terminal and create a key (press Enter to accept the defaults):')}</span>
              <CopyBox text="ssh-keygen -t ed25519" />
            </div>
          </li>
          <li>
            <div className="stack-sm">
              <span>{t('Print the public key and copy the whole line:')}</span>
              <CopyBox text={os === 'win' ? 'type $env:USERPROFILE\\.ssh\\id_ed25519.pub' : 'cat ~/.ssh/id_ed25519.pub'} />
            </div>
          </li>
          <li>
            <span>{t('Paste it into “Add SSH key”. Never share the file without .pub: that is your private key.')}</span>
          </li>
        </ol>
      </div>
    </section>
  );
}
