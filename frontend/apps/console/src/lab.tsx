import { useState, type ReactNode } from 'react';
import { ConfirmDialog, errorCode, fmt, type InstanceDetail, Modal, type MyLab, outOfCredits, useT } from '@caps/shared';
import { useCredits, useMyLab, useStartAgain } from './queries';

/** The user's lab has weekly credits: instances are then paid by the lab unless the instance is set to the user's own */
export function labPays(lab?: MyLab | null): boolean {
  return !!lab?.lab && (lab.weeklyCredits ?? 0) > 0;
}

/**
 * Why the lab cannot pay for a new instance now: 'lab' when its credits for this week are used up, 'limit' when the
 * member's weekly limit is. null when it can pay (with the credit rule off nothing is refused).
 */
export function labBlock(lab?: MyLab | null): 'lab' | 'limit' | null {
  if (!labPays(lab) || !lab?.enforced) return null;
  if ((lab.remaining ?? 0) <= 0) return 'lab';
  return (lab.myAvailable ?? 0) <= 0 ? 'limit' : null;
}

export function labCanPay(lab?: MyLab | null): boolean {
  return labPays(lab) && labBlock(lab) === null;
}

type StartArgs = { name?: string | null; tierId?: number; imageId?: number };

/**
 * Start again, as the instance is set. When the lab is to pay but cannot now (409 LAB_CREDIT_UNAVAILABLE), ask whether
 * to start on the user's own credits this once; the instance's setting is left as it is, so the lab pays again once it
 * can. `run` resolves with the new instance, or with null when the user closed the question.
 * Render `dialog` on the page that calls it.
 */
export function useStartAsking(): { run: (args: StartArgs) => Promise<InstanceDetail | null>; dialog: ReactNode; isPending: boolean } {
  const t = useT();
  const start = useStartAgain();
  const lab = useMyLab();
  const credits = useCredits();
  const [ask, setAsk] = useState<{ args: StartArgs; resolve: (i: InstanceDetail | null) => void; reject: (e: unknown) => void } | null>(null);

  const run = async (args: StartArgs) => {
    try {
      return await start.mutateAsync(args);
    } catch (e) {
      if (errorCode(e) !== 'LAB_CREDIT_UNAVAILABLE') throw e;
      lab.refetch();
      return new Promise<InstanceDetail | null>((resolve, reject) => setAsk({ args, resolve, reject }));
    }
  };
  const close = () => {
    ask?.resolve(null);
    setAsk(null);
  };
  const confirm = async () => {
    if (!ask) return;
    try {
      ask.resolve(await start.mutateAsync({ ...ask.args, payer: 'PERSONAL', payerOnce: true }));
    } catch (e) {
      ask.reject(e);
    } finally {
      setAsk(null);
    }
  };
  const limit = labBlock(lab.data) === 'limit';
  const why = limit
    ? t('You have used up your weekly limit of the lab credits. They are available again on {date}.', { date: fmt.date(lab.data?.resetsOn) })
    : t('The lab credits for this week are used up. They refill on {date}.', { date: fmt.date(lab.data?.resetsOn) });
  // Someone without credits of their own is not asked a question they cannot say yes to
  const dialog = !ask ? null : outOfCredits(credits.data) ? (
    <Modal title={t('The lab credits cannot be used now')} onClose={close} footer={<button type="button" className="btn" onClick={close}>{t('Close')}</button>}>
      <p>{why}</p>
      <p>{t('You have no credits of your own either. To start before then, ask an administrator for credits.')}</p>
    </Modal>
  ) : (
    <ConfirmDialog title={t('Start on your own credits?')} confirmLabel={t('Start on my credits')} busy={start.isPending} onConfirm={confirm} onClose={close}>
      <p>{why}</p>
      <p>{t('This run is then paid from your own credits. From the next start the lab pays again when it can.')}</p>
    </ConfirmDialog>
  );
  return { run, dialog, isPending: start.isPending };
}
