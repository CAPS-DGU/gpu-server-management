// Proof-of-work "are you a person" check: the server sends SHA-256(salt + n) for an unknown n below maxNumber,
// the browser tries numbers until it finds n (about a second). No third party, nothing tracked.
// This is the one place a widget check (e.g. Google reCAPTCHA) would plug in: return the widget's token in the same
// `captcha` field instead (backend CaptchaProvider; steps in docs/operations.md, 사람 확인).
import { request } from './api/client';

type Challenge = { algorithm?: string; challenge?: string; salt?: string; maxNumber?: number; expires?: number; signature?: string };
export type CaptchaSolution = { salt: string; number: number; expires: number; signature: string };

async function sha256Hex(text: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join('');
}

export async function solveCaptcha(): Promise<CaptchaSolution> {
  const c = await request<Challenge>('GET', '/api/v1/auth/captcha', { noRefresh: true });
  const salt = c.salt ?? '';
  const max = c.maxNumber ?? 0;
  const batch = 2000;
  for (let start = 0; start < max; start += batch) {
    const end = Math.min(max, start + batch);
    const hashes = await Promise.all(Array.from({ length: end - start }, (_, i) => sha256Hex(salt + (start + i))));
    const found = hashes.indexOf(c.challenge ?? '');
    if (found >= 0) return { salt, number: start + found, expires: c.expires ?? 0, signature: c.signature ?? '' };
    await new Promise((r) => setTimeout(r, 0)); // let the page breathe between batches
  }
  throw new Error('captcha could not be solved');
}
