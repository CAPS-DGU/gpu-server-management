import type { CreditSummary } from './api/types';

/** What an account can still spend: the monthly credits left plus the balance. `null` until the summary has loaded. */
export function creditsLeft(c?: CreditSummary | null): number | null {
  return c ? (c.balance ?? 0) + (c.allowanceLeft ?? 0) : null;
}

/**
 * Whether starting an instance will be refused for lack of credits. The backend refuses when the credit rule is on
 * and nothing is left. A balance never goes below zero, with the rule on or off.
 */
export function outOfCredits(c?: CreditSummary | null): boolean {
  const left = creditsLeft(c);
  return !!c?.enforced && left !== null && left <= 0;
}

/**
 * True while instances are running and the credits will be gone within the hour, with the credit rule on: the
 * platform stops the instances when they run out, so the user is told beforehand (the backend also leaves a
 * notification at the same threshold).
 */
export function creditsEndingSoon(c?: CreditSummary | null): boolean {
  return !!c?.enforced && !outOfCredits(c) && (c.burnRatePerHour ?? 0) > 0 && c.hoursLeft !== undefined && c.hoursLeft !== null && c.hoursLeft < 1;
}
