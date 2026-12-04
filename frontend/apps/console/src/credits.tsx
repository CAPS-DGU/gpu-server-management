import { Alert, creditsEndingSoon, outOfCredits, useT } from '@caps/shared';
import { labCanPay } from './lab';
import { useConfig, useCredits, useMyLab } from './queries';

/**
 * Shown on the pages where an instance is started (the list, the create page) and on the credits page while the
 * account has no credits left and the credit rule is on: the state, what to do, whom to ask. It is the notice before
 * the click; the backend refuses the request itself (409 INSUFFICIENT_CREDIT, shown where the button is).
 * While instances are running and the credits will be gone within the hour, it warns instead that the platform
 * stops them then (the balance never goes below zero) and that the home is kept.
 * Renders nothing otherwise, and nothing about an empty balance while the user's lab can pay. `spaced` adds the gap below it on pages that are not a stack.
 */
export function NoCreditsNotice({ spaced = false }: { spaced?: boolean }) {
  const t = useT();
  const credits = useCredits();
  const config = useConfig();
  const lab = useMyLab();
  const contact = config.data?.supportContact && <div>{t('Contact: {contact}', { contact: config.data.supportContact })}</div>;
  if (creditsEndingSoon(credits.data))
    return (
      <div className="no-credits" style={spaced ? { marginBottom: 16 } : undefined}>
        <Alert tone="warn" title={t('Credits run out in less than an hour')}>
          {t('Running instances stop when the credits run out. Files in your home (~) are kept. To keep working, ask an administrator for credits.')}
          {contact}
        </Alert>
      </div>
    );
  // A member whose lab can pay starts instances on the lab credits: an empty balance of their own is not a stop
  if (!outOfCredits(credits.data) || labCanPay(lab.data)) return null;
  return (
    <div className="no-credits" style={spaced ? { marginBottom: 16 } : undefined}>
      <Alert tone="warn" title={t('No credits left')}>
        {t('To start an instance, ask an administrator for credits.')}
        {contact}
      </Alert>
    </div>
  );
}
