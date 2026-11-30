import { useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { Alert, Brand, Field, NoticeBanners, SecondStepForm, checkStudentNo, errorCode, errorMessage, useAuth, LanguageSwitch, useServiceStatus, useT } from '@caps/shared';

export function LoginPage() {
  const t = useT();
  const { signIn } = useAuth();
  const navigate = useNavigate();
  const status = useServiceStatus();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from ?? '/instances';
  const [studentNo, setStudentNo] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<{ text: string; code?: string } | null>(null);
  const [touched, setTouched] = useState(false);
  const [challenge, setChallenge] = useState<string | null>(null);

  const idError = touched ? checkStudentNo(studentNo.trim()) : undefined;

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (checkStudentNo(studentNo.trim()) || !password) return;
    setBusy(true);
    setError(null);
    try {
      const result = await signIn(studentNo.trim(), password);
      if (result.kind === 'twoFactor') {
        setChallenge(result.challenge);
        setPassword('');
        return;
      }
      navigate(from, { replace: true });
    } catch (err) {
      setError({ text: errorMessage(err), code: errorCode(err) });
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="auth">
      <div className="auth-card">
        <Brand />
        <NoticeBanners status={status.data} />
        <div className="card">
          {challenge ? (
            <SecondStepForm challenge={challenge} onDone={() => navigate(from, { replace: true })} onRestart={() => setChallenge(null)} />
          ) : (
          <form className="card-body stack" onSubmit={submit} noValidate>
            <div>
              <h1 style={{ fontSize: 20 }}>{t('Sign in')}</h1>
              <p className="muted">{t('Use your student ID and the password you chose when you requested your account.')}</p>
            </div>
            {error && (
              <Alert tone={error.code === 'ACCOUNT_PENDING' ? 'info' : 'danger'} title={error.code === 'ACCOUNT_PENDING' ? t('Not approved yet') : undefined}>
                {error.text}
                {error.code === 'ACCOUNT_PENDING' && (
                  <div className="small" style={{ marginTop: 4 }}>
                    {t('Approval is done by hand, so it can take a while. There is no e-mail: try signing in again later. If your class sent a roster, your student ID and name must match it exactly.')}
                  </div>
                )}
              </Alert>
            )}
            <Field label={t('Student ID')} htmlFor="studentNo" error={idError}>
              <input
                id="studentNo"
                className="input"
                autoComplete="username"
                inputMode="text"
                autoCapitalize="none"
                spellCheck={false}
                value={studentNo}
                onChange={(e) => setStudentNo(e.target.value.toLowerCase())}
                aria-invalid={!!idError}
                autoFocus
              />
            </Field>
            <Field label={t('Password')} htmlFor="password" error={touched && !password ? t('Enter your password.') : undefined}>
              <input
                id="password"
                type="password"
                className="input"
                autoComplete="current-password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                aria-invalid={touched && !password}
              />
            </Field>
            <button type="submit" className="btn btn-primary btn-lg btn-block" disabled={busy}>
              {busy && <span className="spinner" style={{ width: 16, height: 16 }} aria-hidden="true" />}
              {t('Sign in')}
            </button>
            <p className="small muted">{t('Forgot your password? Ask an administrator to reset it.')}</p>
          </form>
          )}
        </div>
        <div className="auth-foot"><LanguageSwitch compact /></div>
        <p className="auth-foot">
          {t('No account yet?')} <Link to="/signup">{t('Request an account')}</Link>
        </p>
        <p className="auth-foot small">
          <Link to="/status">{t('Service status')}</Link>
        </p>
      </div>
    </div>
  );
}
