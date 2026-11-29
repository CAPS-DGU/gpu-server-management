// Two-step sign-in (authenticator app, TOTP): status, setup with a QR code, recovery codes, turning it off.
// Used on the user console's Account page and by the admin console (where it can be required).
import { useMemo, useState, type FormEvent } from 'react';
import qrcode from 'qrcode-generator';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Download, ShieldCheck } from 'lucide-react';
import { api } from '../api/client';
import type { RecoveryCodes, TwoFactorSetup, TwoFactorStatus } from '../api/types';
import * as fmt from '../format';
import { useT } from '../i18n';
import { errorMessage } from '../labels';
import { Alert, Badge, CopyBox, Field, Loading } from './core';
import { useAuth as useAuthForSecondStep } from '../auth';

export function useTwoFactorStatus() {
  return useQuery({ queryKey: ['two-factor'], queryFn: () => api.get<TwoFactorStatus>('/api/v1/users/me/2fa') });
}

function QrImage({ text, label }: { text: string; label: string }) {
  const src = useMemo(() => {
    const qr = qrcode(0, 'M');
    qr.addData(text);
    qr.make();
    return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(qr.createSvgTag({ cellSize: 4, margin: 2, scalable: true }));
  }, [text]);
  return <img src={src} alt={label} width={176} height={176} style={{ background: '#fff', borderRadius: 6, border: '1px solid var(--border)' }} />;
}

/** Recovery codes, shown once: copy, download as a text file. */
function RecoveryCodesView({ codes, onDone }: { codes: string[]; onDone: () => void }) {
  const t = useT();
  const text = codes.join('\n');
  const download = () => {
    const url = URL.createObjectURL(new Blob([`DGU GPU Cloud recovery codes\n\n${text}\n`], { type: 'text/plain' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = 'dgu-gpu-cloud-recovery-codes.txt';
    a.click();
    URL.revokeObjectURL(url);
  };
  return (
    <div className="stack">
      <Alert tone="warn" title={t('Save your recovery codes now')}>
        {t('If you lose your phone, each code lets you sign in once instead of the 6-digit code. They are shown only this time.')}
      </Alert>
      <CopyBox text={text} multiline label={t('Recovery codes')} />
      <div className="row" style={{ flexWrap: 'wrap' }}>
        <button type="button" className="btn" onClick={download}>
          <Download size={14} aria-hidden="true" />
          {t('Download as a text file')}
        </button>
        <button type="button" className="btn btn-primary" onClick={onDone}>{t('I saved them')}</button>
      </div>
    </div>
  );
}

export function TwoFactorPanel({ onEnabled }: { onEnabled?: () => void }) {
  const t = useT();
  const qc = useQueryClient();
  const status = useTwoFactorStatus();
  const [setup, setSetup] = useState<TwoFactorSetup | null>(null);
  const [code, setCode] = useState('');
  const [codes, setCodes] = useState<string[] | null>(null);
  const [password, setPassword] = useState('');
  const [mode, setMode] = useState<'off' | 'regen' | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const act = async (fn: () => Promise<void>) => {
    setBusy(true);
    setError(null);
    try {
      await fn();
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  };
  const refresh = () => qc.invalidateQueries({ queryKey: ['two-factor'] });

  if (status.isLoading) return <Loading />;
  const s = status.data;
  if (codes) {
    return (
      <RecoveryCodesView
        codes={codes}
        onDone={() => {
          setCodes(null);
          refresh();
          onEnabled?.();
        }}
      />
    );
  }

  if (!s?.enabled) {
    if (!setup) {
      return (
        <div className="stack">
          <p className="muted">
            {t('Protect your account with a code from an authenticator app on your phone (Google Authenticator, Microsoft Authenticator, 1Password and others). After your password, you enter the 6-digit code the app shows.')}
          </p>
          {error && <Alert tone="danger">{error}</Alert>}
          <div>
            <button type="button" className="btn btn-primary" disabled={busy} onClick={() => act(async () => setSetup(await api.post<TwoFactorSetup>('/api/v1/users/me/2fa/setup')))}>
              <ShieldCheck size={15} aria-hidden="true" />
              {t('Set up two-step sign-in')}
            </button>
          </div>
        </div>
      );
    }
    const submit = (e: FormEvent) => {
      e.preventDefault();
      act(async () => setCodes((await api.post<RecoveryCodes>('/api/v1/users/me/2fa/enable', { code: code.trim() })).codes ?? []));
    };
    return (
      <form className="stack" onSubmit={submit} noValidate>
        <ol className="steps">
          <li><span>{t('Open your authenticator app and add an account.')}</span></li>
          <li>
            <div className="stack-sm">
              <span>{t('Scan this QR code, or type the key by hand:')}</span>
              <div className="row" style={{ alignItems: 'flex-start', flexWrap: 'wrap', gap: 16 }}>
                <QrImage text={setup.otpauthUri ?? ''} label={t('QR code for your authenticator app')} />
                <div className="stack-sm" style={{ minWidth: 0 }}>
                  <CopyBox text={(setup.secret ?? '').replace(/(.{4})/g, '$1 ').trim()} label={t('Setup key')} />
                  <span className="small muted">{t('Account name: DGU GPU Cloud. Time-based, 6 digits.')}</span>
                </div>
              </div>
            </div>
          </li>
          <li>
            <Field label={t('Enter the 6-digit code the app shows')} htmlFor="tf-code" error={error ?? undefined}>
              <input id="tf-code" className="input" style={{ maxWidth: 180, letterSpacing: 2 }} inputMode="numeric" autoComplete="one-time-code" maxLength={7} value={code} onChange={(e) => setCode(e.target.value)} autoFocus />
            </Field>
          </li>
        </ol>
        <div className="row">
          <button type="button" className="btn" onClick={() => { setSetup(null); setCode(''); setError(null); }}>{t('Cancel')}</button>
          <button type="submit" className="btn btn-primary" disabled={busy || code.trim().length < 6}>{t('Turn on')}</button>
        </div>
      </form>
    );
  }

  const confirm = (e: FormEvent) => {
    e.preventDefault();
    act(async () => {
      if (mode === 'off') {
        await api.post('/api/v1/users/me/2fa/disable', { password });
        refresh();
      } else {
        setCodes((await api.post<RecoveryCodes>('/api/v1/users/me/2fa/recovery-codes', { password })).codes ?? []);
      }
      setMode(null);
      setPassword('');
    });
  };
  return (
    <div className="stack">
      <div className="row" style={{ flexWrap: 'wrap' }}>
        <Badge tone="ok">{t('On')}</Badge>
        <span className="small muted">
          {t('Since {date}', { date: fmt.date(s.enabledAt) })} · {fmt.plural(s.recoveryCodesLeft ?? 0, '{n} recovery code left', '{n} recovery codes left')}
        </span>
      </div>
      {(s.recoveryCodesLeft ?? 0) <= 3 && <Alert tone="warn">{t('Few recovery codes left. Make new ones and keep them safe.')}</Alert>}
      {mode ? (
        <form className="stack-sm" onSubmit={confirm} noValidate>
          <Field label={t('Confirm with your password')} htmlFor="tf-pw" error={error ?? undefined}>
            <input id="tf-pw" type="password" className="input" style={{ maxWidth: 280 }} autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} autoFocus />
          </Field>
          <div className="row">
            <button type="button" className="btn" onClick={() => { setMode(null); setError(null); }}>{t('Cancel')}</button>
            <button type="submit" className={`btn ${mode === 'off' ? 'btn-danger' : 'btn-primary'}`} disabled={busy || !password}>
              {mode === 'off' ? t('Turn off') : t('Make new recovery codes')}
            </button>
          </div>
        </form>
      ) : (
        <div className="row" style={{ flexWrap: 'wrap' }}>
          <button type="button" className="btn" onClick={() => setMode('regen')}>{t('New recovery codes')}</button>
          {s.required ? (
            <span className="small muted">{t('Required for administrators.')}</span>
          ) : (
            <button type="button" className="btn btn-danger-outline" onClick={() => setMode('off')}>{t('Turn off')}</button>
          )}
        </div>
      )}
    </div>
  );
}

/** The second step of signing in: the authenticator code, or a recovery code. */
export function SecondStepForm({ challenge, onDone, onRestart }: { challenge: string; onDone: () => void; onRestart: () => void }) {
  const t = useT();
  const { completeSignIn } = useAuthForSecondStep();
  const [code, setCode] = useState('');
  const [recovery, setRecovery] = useState(false);
  const [error, setError] = useState<{ text: string; restart: boolean } | null>(null);
  const [busy, setBusy] = useState(false);
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!code.trim()) return;
    setBusy(true);
    setError(null);
    try {
      await completeSignIn(challenge, code.trim());
      onDone();
    } catch (err) {
      const text = errorMessage(err);
      setError({ text, restart: (err as { code?: string })?.code === 'TWO_FACTOR_CHALLENGE_EXPIRED' });
      setCode('');
    } finally {
      setBusy(false);
    }
  };
  return (
    <form className="card-body stack" onSubmit={submit} noValidate>
      <div>
        <h1 style={{ fontSize: 20 }}>{t('Two-step sign-in')}</h1>
        <p className="muted">
          {recovery ? t('Enter one of your recovery codes. Each works once.') : t('Enter the 6-digit code from your authenticator app.')}
        </p>
      </div>
      {error && (
        <Alert tone="danger" action={error.restart ? <button type="button" className="btn btn-sm" onClick={onRestart}>{t('Start again')}</button> : undefined}>
          {error.text}
        </Alert>
      )}
      <Field label={recovery ? t('Recovery code') : t('Code')} htmlFor="tf-login-code">
        <input
          id="tf-login-code"
          className="input"
          style={{ letterSpacing: recovery ? 1 : 3, fontSize: 18 }}
          inputMode={recovery ? 'text' : 'numeric'}
          autoComplete="one-time-code"
          autoCapitalize="none"
          spellCheck={false}
          maxLength={recovery ? 12 : 7}
          value={code}
          onChange={(e) => setCode(e.target.value)}
          autoFocus
        />
      </Field>
      <button type="submit" className="btn btn-primary btn-lg btn-block" disabled={busy || !code.trim()}>
        {busy && <span className="spinner" style={{ width: 16, height: 16 }} aria-hidden="true" />}
        {t('Sign in')}
      </button>
      <div className="row-between small">
        <button type="button" className="link-btn" onClick={() => { setRecovery(!recovery); setCode(''); setError(null); }}>
          {recovery ? t('Use the authenticator code') : t('Lost your phone? Use a recovery code')}
        </button>
        <button type="button" className="link-btn" onClick={onRestart}>{t('Back')}</button>
      </div>
    </form>
  );
}
