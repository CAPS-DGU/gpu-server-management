import type { CreditSummary } from './api/types';

/** What an account can still spend: the monthly credits left plus the balance. `null` until the summary has loaded. */
export function creditsLeft(c?: CreditSummary | null): number | null {
  return c ? (c.balance ?? 0) + (c.allowanceLeft ?? 0) : null;
}

/**
 * Whether starting an instance will be refused for lack of credits. The backend refuses when the credit rule is on
 * and nothing is left (zero counts as nothing left); with the rule off the balance may go below zero.
 */
export function outOfCredits(c?: CreditSummary | null): boolean {
  const left = creditsLeft(c);
  return !!c?.enforced && left !== null && left <= 0;
}
