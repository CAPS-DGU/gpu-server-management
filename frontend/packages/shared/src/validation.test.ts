import { describe, expect, it } from 'vitest';
import { checkInstanceName, checkSshKey } from './validation';

const KEY = 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIJRM3Xd0OJ4BZsSlsX6R2YYs3uSjaxgbUqtQhlKi4B4z me@laptop';

describe('checkSshKey', () => {
  it('accepts one OpenSSH public key', () => expect(checkSshKey(KEY)).toBeUndefined());
  it('names the usual paste mistakes', () => {
    expect(checkSshKey('-----BEGIN OPENSSH PRIVATE KEY-----\nabc')).toMatch(/private key/);
    expect(checkSshKey('SHA256:9a3ZlYw0yGbmCVd8oPjWQe1x1Xb3pQk6zS2l5v8yT0E')).toMatch(/fingerprint/);
    expect(checkSshKey(`${KEY}\n${KEY}`)).toMatch(/one key at a time/);
    expect(checkSshKey('hello')).toMatch(/OpenSSH public key/);
    expect(checkSshKey('  ')).toMatch(/Paste/);
  });
});

describe('checkInstanceName', () => {
  it('allows empty and short lowercase names, refuses others', () => {
    expect(checkInstanceName('')).toBeUndefined();
    expect(checkInstanceName('lab3')).toBeUndefined();
    expect(checkInstanceName('Lab-3')).toBeDefined();
    expect(checkInstanceName('abcdefghijklm')).toBeDefined();
  });
});
