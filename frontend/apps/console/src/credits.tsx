import { Alert, outOfCredits, useT } from '@caps/shared';
import { useConfig, useCredits } from './queries';

/**
 * Shown on the pages where an instance is started (the list, the create page) and on the credits page while the
 * account has no credits left and the credit rule is on: the state, what to do, whom to ask. It is the notice before
 * the click; the backend refuses the request itself (409 INSUFFICIENT_CREDIT, shown where the button is).
 * Renders nothing otherwise. `spaced` adds the gap below it on pages that are not a stack.
 */
export function NoCreditsNotice({ spaced = false }: { spaced?: boolean }) {
  const t = useT();
  const credits = useCredits();
  const config = useConfig();
  if (!outOfCredits(credits.data)) return null;
  return (
    <div className="no-credits" style={spaced ? { marginBottom: 16 } : undefined}>
      <Alert tone="warn" title={t('No credits left')}>
        {t('To start an instance, ask an administrator for credits.')}
        {config.data?.supportContact && <div>{t('Contact: {contact}', { contact: config.data.supportContact })}</div>}
      </Alert>
    </div>
  );
}
