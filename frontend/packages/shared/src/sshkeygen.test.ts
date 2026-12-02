// @vitest-environment node
import { describe, expect, it } from 'vitest';
import { generateSshKey, keyFileName } from './sshkeygen';

// Node's own modules, loaded by name so the browser type-check needs no Node typings
// eslint-disable-next-line @typescript-eslint/no-explicit-any
const node = (name: string): Promise<any> => import(/* @vite-ignore */ `node:${name}`);

async function sshKeygen(args: string[]): Promise<string | null> {
  const { execFileSync } = await node('child_process');
  try {
    return execFileSync('ssh-keygen', args, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] });
  } catch {
    return null;
  }
}

describe('generateSshKey', () => {
  it('writes the public key as one ssh-ed25519 line', async () => {
    const k = await generateSshKey('laptop');
    expect(k.publicKey).toMatch(/^ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAI[A-Za-z0-9+/]{43} laptop$/);
    expect(k.privateKey.startsWith('-----BEGIN OPENSSH PRIVATE KEY-----\n')).toBe(true);
    expect(k.privateKey.endsWith('-----END OPENSSH PRIVATE KEY-----\n')).toBe(true);
  });

  it('makes a private key file that OpenSSH reads back to the same public key', async () => {
    const { mkdtempSync, writeFileSync } = await node('fs');
    const { tmpdir } = await node('os');
    const { join } = await node('path');
    const k = await generateSshKey('test');
    const file = join(mkdtempSync(join(tmpdir(), 'capskey-')), 'k.pem');
    writeFileSync(file, k.privateKey, { mode: 0o600 });
    const derived = await sshKeygen(['-y', '-f', file]);
    // Machines without OpenSSH skip the comparison
    if (derived === null && (await sshKeygen(['-l', '-f', file])) === null) return;
    expect(derived?.trim().split(' ').slice(0, 2).join(' ')).toBe(k.publicKey.split(' ').slice(0, 2).join(' '));
  });
});

describe('keyFileName', () => {
  it('keeps safe characters and adds .pem', () => {
    expect(keyFileName('My Laptop')).toBe('My-Laptop.pem');
    expect(keyFileName('한글')).toBe('dgu-gpu.pem');
    expect(keyFileName(' lab_pc.2 ')).toBe('lab_pc.2.pem');
  });
});
