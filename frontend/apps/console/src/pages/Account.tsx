import { useState, type FormEvent } from 'react';
import { Alert, Card, Field, PageHeader, TwoFactorPanel, api, checkPassword, errorMessage, fmt, role, useAuth, useT, useToast } from '@caps/shared';

export function AccountPage() {
  const t = useT();
  const { me } = useAuth();
  return (
    <>
      <PageHeader title={t('Account settings')} />
      <div className="grid-2">
        <Card title={t('Profile')}>
          <dl className="kv">
            <dt>{t('Student ID')}</dt>
            <dd className="mono">{me?.studentNo}</dd>
            <dt>{t('Name')}</dt>
            <dd>{me?.name}</dd>
            <dt>{t('Role')}</dt>
            <dd>{role(me?.role)}</dd>
            <dt>{t('Lab')}</dt>
            <dd>{me?.lab?.name ?? t('None')}</dd>
            <dt>{t('Member since')}</dt>
            <dd>{fmt.date(me?.createdAt)}</dd>
            <dt>{t('Access until')}</dt>
            <dd>{me?.accessUntil ? fmt.date(me.accessUntil) : t('No end date')}</dd>
          </dl>
          <p className="small muted" style={{ marginTop: 12 }}>{t('An administrator changes the name, role and lab.')}</p>
        </Card>
        <PasswordCard />
        <Card title={t('Two-step sign-in')}>
          <TwoFactorPanel />
        </Card>
      </div>
    </>
  );
}

function PasswordCard() {
  const t = useT();
  const toast = useToast();
  const [form, setForm] = useState({ current: '', next: '', confirm: '' });
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const errors = {
    current: form.current ? undefined : t('Enter your current password.'),
    next: checkPassword(form.next),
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
      toast.show(t('Password changed.'));
      setForm({ current: '', next: '', confirm: '' });
      setTouched(false);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };
  return (
    <Card title={t('Change password')}>
      <form className="stack" onSubmit={submit} noValidate>
        {error && <Alert tone="danger">{error}</Alert>}
        <Field label={t('Current password')} htmlFor="ac-cur" error={show('current')}>
          <input id="ac-cur" type="password" className="input" autoComplete="current-password" value={form.current} onChange={(e) => setForm({ ...form, current: e.target.value })} />
        </Field>
        <Field label={t('New password')} htmlFor="ac-new" error={show('next')} help={t('8–72 characters, with at least one letter and one digit.')}>
          <input id="ac-new" type="password" className="input" autoComplete="new-password" value={form.next} onChange={(e) => setForm({ ...form, next: e.target.value })} />
        </Field>
        <Field label={t('Confirm new password')} htmlFor="ac-new2" error={show('confirm')}>
          <input id="ac-new2" type="password" className="input" autoComplete="new-password" value={form.confirm} onChange={(e) => setForm({ ...form, confirm: e.target.value })} />
        </Field>
        <div className="form-actions">
          <button type="submit" className="btn btn-primary" disabled={busy}>
            {t('Change password')}
          </button>
        </div>
      </form>
    </Card>
  );
}
