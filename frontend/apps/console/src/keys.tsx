// SSH key dialogs, used on the SSH keys page, in the create-instance form and on the connect page.
// Create: the key pair is made in the browser and the private key is saved as a file, once (as the AWS
// console's "Create key pair" does). Import: the user brings the public key of a key they already have.
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Download, Upload } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  CopyBox,
  Field,
  Modal,
  api,
  canGenerateSshKey,
  checkSshKey,
  downloadTextFile,
  errorMessage,
  generateSshKey,
  keyFileName,
  rememberDownloadedKey,
  useAuth,
  useT,
} from '@caps/shared';

function useKeysChanged() {
  const qc = useQueryClient();
  const { reloadMe } = useAuth();
  return () => {
    qc.invalidateQueries({ queryKey: ['ssh-keys'] });
    reloadMe();
  };
}

function useNameError(name: string) {
  const t = useT();
  const s = name.trim();
  if (!s) return t('Enter a name.');
  if (s.length > 50) return t('Use at most 50 characters.');
  return undefined;
}

export function CreateKeyDialog({ onClose, onCreated }: { onClose: () => void; onCreated?: (name: string) => void }) {
  const t = useT();
  const changed = useKeysChanged();
  const [name, setName] = useState('');
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [supported, setSupported] = useState(true);
  const [made, setMade] = useState<{ file: string; privateKey: string } | null>(null);
  const nameError = useNameError(name);

  useEffect(() => {
    canGenerateSshKey().then(setSupported);
  }, []);

  const submit = async (e?: FormEvent) => {
    e?.preventDefault();
    setTouched(true);
    if (nameError || !supported) return;
    setBusy(true);
    setError(null);
    try {
      const label = name.trim();
      const file = keyFileName(label);
      const key = await generateSshKey(file.replace(/\.pem$/, ''));
      await api.post('/api/v1/users/me/ssh-keys', { name: label, publicKey: key.publicKey });
      rememberDownloadedKey({ name: label, file });
      downloadTextFile(file, key.privateKey);
      setMade({ file, privateKey: key.privateKey });
      changed();
      onCreated?.(label);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  if (made) {
    return (
      <Modal
        title={t('SSH key created')}
        onClose={onClose}
        footer={
          <>
            <button type="button" className="btn" onClick={() => downloadTextFile(made.file, made.privateKey)}>
              <Download size={15} aria-hidden="true" />
              {t('Download private key')}
            </button>
            <button type="button" className="btn btn-primary" onClick={onClose}>
              {t('Done')}
            </button>
          </>
        }
      >
        <div className="stack-sm">
          <p>
            {t('The private key was saved as a file:')} <b className="mono">{made.file}</b>
          </p>
          <p>{t('After you close this window it cannot be downloaded again.')}</p>
          <p>{t('On macOS or Linux, make the file readable only by you before the first connection. SSH refuses a key file that others can read.')}</p>
          <CopyBox text={`chmod 400 "${made.file}"`} label={t('Command')} />
        </div>
      </Modal>
    );
  }

  return (
    <Modal
      title={t('Create SSH key')}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose} disabled={busy}>
            {t('Cancel')}
          </button>
          <button type="button" className="btn btn-primary" onClick={() => submit()} disabled={busy || !supported}>
            {busy && <span className="spinner" style={{ width: 14, height: 14 }} aria-hidden="true" />}
            {t('Create key')}
          </button>
        </>
      }
    >
      <form className="stack" onSubmit={submit} noValidate>
        {error && <Alert tone="danger">{error}</Alert>}
        {!supported && <Alert tone="danger">{t('This browser cannot create SSH keys. Import a public key instead.')}</Alert>}
        <Field label={t('Name')} htmlFor="newkey-name" error={touched ? nameError : undefined} help={t('Up to 50 characters. The private key file takes this name.')}>
          <input id="newkey-name" className="input" value={name} maxLength={50} placeholder={t('e.g. laptop')} onChange={(e) => setName(e.target.value)} autoComplete="off" />
        </Field>
        <Alert tone="warn">
          {t('When the download starts, save the private key file in a safe place on your computer.')} <b>{t('You need it to connect to your instances.')}</b>
        </Alert>
      </form>
    </Modal>
  );
}

export function ImportKeyDialog({ onClose, onImported }: { onClose: () => void; onImported?: (name: string) => void }) {
  const t = useT();
  const changed = useKeysChanged();
  const fileRef = useRef<HTMLInputElement>(null);
  const [name, setName] = useState('');
  const [key, setKey] = useState('');
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const nameError = useNameError(name);
  const keyError = checkSshKey(key);

  const pickFile = async (file?: File) => {
    if (!file) return;
    if (file.size > 16 * 1024) return setError(t('This file is too large to be a public key.'));
    setKey((await file.text()).trim());
    if (!name.trim()) setName(file.name.replace(/\.pub$/, '').slice(0, 50));
  };

  const submit = async (e?: FormEvent) => {
    e?.preventDefault();
    setTouched(true);
    if (nameError || keyError) return;
    setBusy(true);
    setError(null);
    try {
      await api.post('/api/v1/users/me/ssh-keys', { name: name.trim(), publicKey: key.trim() });
      changed();
      onImported?.(name.trim());
      onClose();
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      title={t('Import public key')}
      wide
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose} disabled={busy}>
            {t('Cancel')}
          </button>
          <button type="button" className="btn btn-primary" onClick={() => submit()} disabled={busy}>
            {busy && <span className="spinner" style={{ width: 14, height: 14 }} aria-hidden="true" />}
            {t('Import key')}
          </button>
        </>
      }
    >
      <form className="stack" onSubmit={submit} noValidate>
        {error && <Alert tone="danger">{error}</Alert>}
        <Field label={t('Name')} htmlFor="impkey-name" error={touched ? nameError : undefined}>
          <input id="impkey-name" className="input" value={name} maxLength={50} placeholder={t('e.g. laptop')} onChange={(e) => setName(e.target.value)} autoComplete="off" />
        </Field>
        <Field label={t('Public key')} htmlFor="impkey-body" error={touched ? keyError : undefined} help={t('Choose your public key file (.pub), or paste its contents.')}>
          <div>
            <input ref={fileRef} type="file" accept=".pub,text/plain" hidden onChange={(e) => pickFile(e.target.files?.[0])} />
            <button type="button" className="btn btn-sm" onClick={() => fileRef.current?.click()}>
              <Upload size={14} aria-hidden="true" />
              {t('Choose file')}
            </button>
          </div>
          <textarea id="impkey-body" className="textarea" rows={4} spellCheck={false} placeholder="ssh-ed25519 AAAA…" value={key} onChange={(e) => setKey(e.target.value)} aria-invalid={touched && !!keyError} />
        </Field>
      </form>
    </Modal>
  );
}
