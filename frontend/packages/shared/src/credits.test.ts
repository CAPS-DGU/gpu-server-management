import { describe, expect, it } from 'vitest';
import type { CreditSummary } from './api/types';
import { creditsLeft, outOfCredits } from './credits';

const summary = (balance: number, allowanceLeft: number, enforced: boolean) => ({ balance, allowanceLeft, enforced }) as CreditSummary;

describe('creditsLeft', () => {
  it('adds the monthly credits left to the balance', () => expect(creditsLeft(summary(-2, 10, true))).toBe(8));
  it('is unknown until the summary has loaded', () => expect(creditsLeft(undefined)).toBeNull());
});

describe('outOfCredits', () => {
  it('is true at zero and below when the credit rule is on', () => {
    expect(outOfCredits(summary(0, 0, true))).toBe(true);
    expect(outOfCredits(summary(-1.93, 0, true))).toBe(true);
    expect(outOfCredits(summary(-5, 5, true))).toBe(true);
  });
  it('is false while anything is left', () => {
    expect(outOfCredits(summary(0.01, 0, true))).toBe(false);
    expect(outOfCredits(summary(-5, 20, true))).toBe(false);
  });
  it('is false when the credit rule is off, whatever the balance', () => expect(outOfCredits(summary(-3, 0, false))).toBe(false));
  it('is false until the summary has loaded', () => expect(outOfCredits(undefined)).toBe(false));
});
