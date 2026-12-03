import { describe, expect, it } from 'vitest';
import type { CreditSummary } from './api/types';
import { creditsEndingSoon, creditsLeft, outOfCredits } from './credits';

const summary = (balance: number, allowanceLeft: number, enforced: boolean) => ({ balance, allowanceLeft, enforced }) as CreditSummary;

describe('creditsLeft', () => {
  it('adds the monthly credits left to the balance', () => expect(creditsLeft(summary(2, 10, true))).toBe(12));
  it('is unknown until the summary has loaded', () => expect(creditsLeft(undefined)).toBeNull());
});

describe('outOfCredits', () => {
  it('is true at zero when the credit rule is on', () => expect(outOfCredits(summary(0, 0, true))).toBe(true));
  it('is false while anything is left', () => {
    expect(outOfCredits(summary(0.01, 0, true))).toBe(false);
    expect(outOfCredits(summary(0, 20, true))).toBe(false);
  });
  it('is false when the credit rule is off, whatever the balance', () => expect(outOfCredits(summary(0, 0, false))).toBe(false));
  it('is false until the summary has loaded', () => expect(outOfCredits(undefined)).toBe(false));
});

describe('creditsEndingSoon', () => {
  const running = (balance: number, hoursLeft: number | null, enforced = true, burnRatePerHour = 2) =>
    ({ balance, allowanceLeft: 0, enforced, burnRatePerHour, hoursLeft }) as CreditSummary;
  it('is true while instances are running and less than an hour is left', () => expect(creditsEndingSoon(running(1.5, 0.8))).toBe(true));
  it('is false with an hour or more left, or with nothing running', () => {
    expect(creditsEndingSoon(running(4, 2))).toBe(false);
    expect(creditsEndingSoon(running(1, null, true, 0))).toBe(false);
  });
  it('is false once nothing is left (the no-credits notice takes over)', () => expect(creditsEndingSoon(running(0, 0))).toBe(false));
  it('is false when the credit rule is off: nothing stops', () => expect(creditsEndingSoon(running(1.5, 0.8, false))).toBe(false));
});
