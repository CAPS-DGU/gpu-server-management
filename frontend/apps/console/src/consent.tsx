// The personal-information notice and its checkbox: at sign-up, and at the first password change of an account an
// administrator created from a list (those people never saw the sign-up page).
import { useState } from 'react';
import { useT } from '@caps/shared';

export function ConsentCheck({ checked, onChange, error }: { checked: boolean; onChange: (v: boolean) => void; error?: string }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  return (
    <div className="field">
      <div className="row-between" style={{ flexWrap: 'nowrap', alignItems: 'flex-start' }}>
        <label className="check">
          <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} aria-invalid={!!error} />
          <span>{t('[Required] Consent to the collection and use of personal information')}</span>
        </label>
        <button type="button" className="link-btn small nowrap" aria-expanded={open} onClick={() => setOpen((o) => !o)}>
          {t('View')}
        </button>
      </div>
      {open && (
        <div className="small notice-box">
          <p><b>{t('Items collected')}</b>: {t('student ID, name, the SSH public keys you add, and records of your use (instances, their times, GPU memory use, credits).')}</p>
          <p><b>{t('Purpose')}</b>: {t('to run your account, share the GPUs fairly, and report usage to the department.')}</p>
          <p><b>{t('Retention')}</b>: {t('until your account is deleted; usage records as long as the department’s rules require.')}</p>
          <p><b>{t('Right to refuse')}</b>: {t('you may refuse; without it no account can be created.')}</p>
        </div>
      )}
      {error && <div className="error" role="alert">{error}</div>}
    </div>
  );
}
