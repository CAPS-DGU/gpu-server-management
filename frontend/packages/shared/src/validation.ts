// Client-side checks that mirror the backend's rules, so most mistakes are caught before a request.
import { translate as t } from './i18n';

export const STUDENT_NO = /^[a-z0-9]{4,20}$/;
export const INSTANCE_NAME = /^[a-z0-9]{1,12}$/;
export const PASSWORD = /^(?=.*[A-Za-z])(?=.*\d)[\x21-\x7E]{8,72}$/;
const PERSON_NAME = /^[\p{L}\p{N}][\p{L}\p{M}\p{N} .,'·()-]*$/u;
const SSH_KEY = /^(ssh-ed25519|ssh-rsa|ecdsa-sha2-nistp(256|384|521)) [A-Za-z0-9+/=]+( .*)?$/;

export function checkStudentNo(v: string) {
  if (!v) return t('Enter your student ID.');
  if (!STUDENT_NO.test(v)) return t('Use 4–20 lowercase letters and digits.');
  return undefined;
}

export function checkPassword(v: string) {
  if (!v) return t('Enter a password.');
  if (!PASSWORD.test(v)) return t('Use 8–72 characters with at least one letter and one digit. Spaces and non-ASCII characters are not allowed.');
  return undefined;
}

export function checkPersonName(v: string) {
  const s = v.trim();
  if (!s) return t('Enter your name.');
  if (s.length > 50) return t('Use at most 50 characters.');
  if (!PERSON_NAME.test(s)) return t('Use letters, digits, spaces and . , \' · ( ) -');
  return undefined;
}

export function checkInstanceName(v: string) {
  if (!v) return undefined;
  if (!INSTANCE_NAME.test(v)) return t('Use 1–12 lowercase letters and digits.');
  return undefined;
}

export function checkSshKey(v: string) {
  const s = v.trim();
  if (!s) return t('Paste your public key.');
  if (s.includes('PRIVATE KEY')) return t('This is a private key. Never share it. Paste the .pub file instead.');
  if (/^(SHA256|MD5):/i.test(s)) return t('This is a key fingerprint, not the key. Paste the contents of the .pub file.');
  if ((s.match(/(^|\s)(ssh-ed25519|ssh-rsa|ecdsa-sha2-nistp\d+) /g) ?? []).length > 1) return t('Add one key at a time.');
  if (s.includes('\n')) return t('Paste a single line.');
  if (!SSH_KEY.test(s)) return t('This does not look like an OpenSSH public key (it should start with ssh-ed25519, ssh-rsa or ecdsa-sha2-…).');
  return undefined;
}
