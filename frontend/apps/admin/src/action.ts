import { useState } from 'react';
import { ApiError, errorMessage, useToast } from '@caps/shared';
import { useInvalidate } from './queries';

/**
 * Run an admin action: show a toast with the result and refresh the listed queries.
 * Admins also see the backend's own message for refused actions (it often lists the exact reasons).
 */
export function useAction() {
  const toast = useToast();
  const invalidate = useInvalidate();
  const [busy, setBusy] = useState(false);
  const run = async <T,>(fn: () => Promise<T>, ok: string, keys: string[]): Promise<T | undefined> => {
    setBusy(true);
    try {
      const out = await fn();
      toast.show(ok);
      invalidate(...keys);
      return out;
    } catch (e) {
      const detail = e instanceof ApiError && e.serverMessage && e.code !== 'VALIDATION_FAILED' ? ` (${e.serverMessage})` : '';
      toast.show(errorMessage(e) + detail, 'danger');
      return undefined;
    } finally {
      setBusy(false);
    }
  };
  return { run, busy };
}
