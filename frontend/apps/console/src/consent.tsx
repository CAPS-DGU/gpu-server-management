// The personal-information notice and its checkbox: at sign-up, and at the first password change of an account an
// administrator created from a list (those people never saw the sign-up page).
import { useT } from '@caps/shared';

export function ConsentCheck({ checked, onChange, error }: { checked: boolean; onChange: (v: boolean) => void; error?: string }) {
  const t = useT();
  return (
    <div className="field">
      <label className="check">
        <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} aria-invalid={!!error} />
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
      {error && <div className="error" role="alert">{error}</div>}
    </div>
  );
}
