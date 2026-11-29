import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { CheckCircle2 } from 'lucide-react';
import { Alert, Brand, Field, NoticeBanners, api, checkPassword, checkPersonName, checkStudentNo, errorMessage, solveCaptcha, type SignupResponse, LanguageSwitch, useServiceStatus, useT } from '@caps/shared';

export function SignupPage() {
  const t = useT();
  const status = useServiceStatus();
  const [form, setForm] = useState({ studentNo: '', name: '', password: '', confirm: '' });
  const [consent, setConsent] = useState(false);
  const [checking, setChecking] = useState(false);
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState<SignupResponse | null>(null);

  const errors = {
    studentNo: checkStudentNo(form.studentNo.trim()),
    name: checkPersonName(form.name),
    password: checkPassword(form.password),
    confirm: form.confirm !== form.password ? t('The passwords do not match.') : undefined,
    consent: consent ? undefined : t('Please agree to the collection and use of your personal information.'),
  };
  const show = (k: keyof typeof errors) => (touched ? errors[k] : undefined);
  const set = (k: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement>) =>
    setForm((f) => ({ ...f, [k]: k === 'studentNo' ? e.target.value.toLowerCase() : e.target.value }));

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (Object.values(errors).some(Boolean)) return;
    setBusy(true);
    setError(null);
    try {
      setChecking(true);
      const captcha = await solveCaptcha();
      setChecking(false);
      setDone(await api.post<SignupResponse>('/api/v1/auth/signup', { studentNo: form.studentNo.trim(), name: form.name.trim(), password: form.password, consent, captcha }));
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setChecking(false);
      setBusy(false);
    }
  };

  if (done?.status === 'ACTIVE') {
    return (
      <div className="auth">
        <div className="auth-card">
          <Brand />
          <div className="card">
            <div className="card-body stack" style={{ alignItems: 'center', textAlign: 'center' }}>
              <CheckCircle2 size={36} color="var(--ok)" aria-hidden="true" />
              <h1 style={{ fontSize: 20 }}>{t('Your account is ready')}</h1>
              <p className="muted">
                {t('{id} is on the list “{list}”, so no approval was needed. Sign in to start.', { id: done.studentNo ?? '', list: done.approvedVia ?? '' })}
              </p>
              <Link to="/login" className="btn btn-primary btn-block">
                {t('Sign in')}
              </Link>
            </div>
          </div>
        </div>
      </div>
    );
  }

  if (done) {
    return (
      <div className="auth">
        <div className="auth-card">
          <Brand />
          <div className="card">
            <div className="card-body stack" style={{ alignItems: 'center', textAlign: 'center' }}>
              <CheckCircle2 size={36} color="var(--ok)" aria-hidden="true" />
              <h1 style={{ fontSize: 20 }}>{t('Request sent')}</h1>
              <p className="muted">
                {t('An administrator will review your request for {id}. You can sign in once it is approved.', { id: done.studentNo })}
              </p>
              <p className="small muted" style={{ margin: 0 }}>
                {t('Approval is done by hand, so it can take a while. There is no e-mail: try signing in again later.')}
              </p>
              <Link to="/login" className="btn btn-primary btn-block">
                {t('Back to sign in')}
              </Link>
            </div>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="auth">
      <div className="auth-card">
        <Brand />
        <NoticeBanners status={status.data} />
        <div className="card">
          <form className="card-body stack" onSubmit={submit} noValidate>
            <div>
              <h1 style={{ fontSize: 20 }}>{t('Request an account')}</h1>
              <p className="muted">{t('Accounts are for students and researchers of the department. If your course or lab gave the administrators a list, your account is ready at once; otherwise an administrator approves the request.')}</p>
            </div>
            {error && <Alert tone="danger">{error}</Alert>}
            <Field label={t('Student ID')} htmlFor="su-id" error={show('studentNo')} help={t('Lowercase letters and digits. It becomes your SSH user name.')}>
              <input id="su-id" className="input" autoComplete="username" autoCapitalize="none" spellCheck={false} value={form.studentNo} onChange={set('studentNo')} aria-invalid={!!show('studentNo')} autoFocus />
            </Field>
            <Field label={t('Name')} htmlFor="su-name" error={show('name')}>
              <input id="su-name" className="input" autoComplete="name" value={form.name} onChange={set('name')} aria-invalid={!!show('name')} />
            </Field>
            <Field label={t('Password')} htmlFor="su-pw" error={show('password')} help={t('8–72 characters, with at least one letter and one digit.')}>
              <input id="su-pw" type="password" className="input" autoComplete="new-password" value={form.password} onChange={set('password')} aria-invalid={!!show('password')} />
            </Field>
            <Field label={t('Confirm password')} htmlFor="su-pw2" error={show('confirm')}>
              <input id="su-pw2" type="password" className="input" autoComplete="new-password" value={form.confirm} onChange={set('confirm')} aria-invalid={!!show('confirm')} />
            </Field>
            <div className="field">
              <label className="check">
                <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} aria-invalid={!!show('consent')} />
                <span>{t('I agree to the collection and use of my personal information as described below.')}</span>
              </label>
              <details className="faq" style={{ marginTop: 6 }}>
                <summary>{t('Collection and use of personal information')}</summary>
                <div className="small">
                  <p><b>{t('What')}</b>: {t('student ID, name, the SSH public keys you add, and records of your use (instances, their times, GPU memory use, credits).')}</p>
                  <p><b>{t('Why')}</b>: {t('to run your account, share the GPUs fairly, and report usage to the department.')}</p>
                  <p><b>{t('How long')}</b>: {t('until your account is deleted; usage records as long as the department’s rules require.')}</p>
                  <p><b>{t('Your choice')}</b>: {t('you may refuse; without it no account can be created.')}</p>
                </div>
              </details>
              {show('consent') && <div className="error" role="alert">{show('consent')}</div>}
            </div>
            <button type="submit" className="btn btn-primary btn-lg btn-block" disabled={busy}>
              {busy && <span className="spinner" style={{ width: 16, height: 16 }} aria-hidden="true" />}
              {checking ? t('Checking that you are a person…') : t('Send request')}
            </button>
          </form>
        </div>
        <div className="auth-foot"><LanguageSwitch compact /></div>
        <p className="auth-foot">
          {t('Already have an account?')} <Link to="/login">{t('Sign in')}</Link>
        </p>
      </div>
    </div>
  );
}
