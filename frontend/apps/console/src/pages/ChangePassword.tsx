import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { Alert, Brand, Field, api, checkPassword, errorMessage, fmt, useAuth, useT } from '@caps/shared';
import { ConsentCheck } from '../consent';

/**
 * Shown when the password must be changed first: after an administrator reset it (temporary password), or at the first
 * sign-in of an account the department created from a list (initial password, valid 14 days). The latter never saw
 * the sign-up page, so the personal-information notice is agreed to here.
 */
export function ChangePasswordPage() {
  const t = useT();
  const navigate = useNavigate();
  const { reloadMe, me } = useAuth();
  const [form, setForm] = useState({ current: '', next: '', confirm: '' });
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [consent, setConsent] = useState(false);
  const fromList = !!me?.initialPasswordExpiresAt;
  const errors = {
    consent: me?.consentNeeded && !consent ? t('Please agree to the collection and use of your personal information.') : undefined,
    current: form.current ? undefined : t('Enter your current password.'),
    next: checkPassword(form.next) ?? (form.next === form.current ? t('Choose a different password.') : undefined),
    confirm: form.confirm !== form.next ? t('The passwords do not match.') : undefined,
  };
  const show = (k: keyof typeof errors) => (touched ? errors[k] : undefined);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (Object.values(errors).some(Boolean)) return;
    setBusy(true);
    setError(null);
    try {
      await api.patch('/api/v1/users/me/password', { currentPassword: form.current, newPassword: form.next, consent: me?.consentNeeded ? consent : undefined });
      await reloadMe();
      navigate('/instances', { replace: true });
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="auth">
      <div className="auth-card">
        <Brand />
        <div className="card">
          <form className="card-body stack" onSubmit={submit} noValidate>
            <div>
              <h1 style={{ fontSize: 20 }}>{fromList ? t('Welcome! Choose your password') : t('Choose a new password')}</h1>
              <p className="muted">
                {fromList
                  ? t('The department created the account {id} for you. Enter the initial password you were given and choose your own; only you will know it.', { id: me?.studentNo ?? '' })
                  : t('An administrator reset the password of {id}. Enter the temporary password and choose your own.', { id: me?.studentNo ?? '' })}
              </p>
              {fromList && me?.initialPasswordExpiresAt && (
                <p className="small muted">{t('The initial password works until {time}.', { time: fmt.dateTime(me.initialPasswordExpiresAt) })}</p>
              )}
            </div>
            {error && <Alert tone="danger">{error}</Alert>}
            <Field label={fromList ? t('Initial password') : t('Temporary password')} htmlFor="cp-cur" error={show('current')}>
              <input id="cp-cur" type="password" className="input" autoComplete="current-password" value={form.current} onChange={(e) => setForm({ ...form, current: e.target.value })} autoFocus />
            </Field>
            <Field label={t('New password')} htmlFor="cp-new" error={show('next')} help={t('8–72 characters, with at least one letter and one digit.')}>
              <input id="cp-new" type="password" className="input" autoComplete="new-password" value={form.next} onChange={(e) => setForm({ ...form, next: e.target.value })} />
            </Field>
            <Field label={t('Confirm new password')} htmlFor="cp-new2" error={show('confirm')}>
              <input id="cp-new2" type="password" className="input" autoComplete="new-password" value={form.confirm} onChange={(e) => setForm({ ...form, confirm: e.target.value })} />
            </Field>
            {me?.consentNeeded && <ConsentCheck checked={consent} onChange={setConsent} error={show('consent')} />}
            <button type="submit" className="btn btn-primary btn-lg btn-block" disabled={busy}>
              {t('Change password')}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}
