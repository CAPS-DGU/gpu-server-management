import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { Alert, Brand, Field, api, checkPassword, errorMessage, useAuth, useT } from '@caps/shared';

/** Shown after an administrator reset the password: the temporary one must be changed first. */
export function ChangePasswordPage() {
  const t = useT();
  const navigate = useNavigate();
  const { reloadMe, me } = useAuth();
  const [form, setForm] = useState({ current: '', next: '', confirm: '' });
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const errors = {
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
      await api.patch('/api/v1/users/me/password', { currentPassword: form.current, newPassword: form.next });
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
              <h1 style={{ fontSize: 20 }}>{t('Choose a new password')}</h1>
              <p className="muted">{t('An administrator reset the password of {id}. Enter the temporary password and choose your own.', { id: me?.studentNo ?? '' })}</p>
            </div>
            {error && <Alert tone="danger">{error}</Alert>}
            <Field label={t('Temporary password')} htmlFor="cp-cur" error={show('current')}>
              <input id="cp-cur" type="password" className="input" autoComplete="current-password" value={form.current} onChange={(e) => setForm({ ...form, current: e.target.value })} autoFocus />
            </Field>
            <Field label={t('New password')} htmlFor="cp-new" error={show('next')} help={t('8–72 characters, with at least one letter and one digit.')}>
              <input id="cp-new" type="password" className="input" autoComplete="new-password" value={form.next} onChange={(e) => setForm({ ...form, next: e.target.value })} />
            </Field>
            <Field label={t('Confirm new password')} htmlFor="cp-new2" error={show('confirm')}>
              <input id="cp-new2" type="password" className="input" autoComplete="new-password" value={form.confirm} onChange={(e) => setForm({ ...form, confirm: e.target.value })} />
            </Field>
            <button type="submit" className="btn btn-primary btn-lg btn-block" disabled={busy}>
              {t('Change password')}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}
