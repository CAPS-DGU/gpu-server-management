// Creates an Ed25519 SSH key pair in the browser (WebCrypto). The private key is built here, handed to the
// user as a file and never sent anywhere; only the public key goes to the server.
// Formats: public key as one "ssh-ed25519 AAAA… comment" line; private key as an OpenSSH private key file
// ("-----BEGIN OPENSSH PRIVATE KEY-----", unencrypted), which `ssh -i` reads directly.

const te = new TextEncoder();

function u32(n: number): Uint8Array {
  return new Uint8Array([(n >>> 24) & 255, (n >>> 16) & 255, (n >>> 8) & 255, n & 255]);
}
function concat(...parts: Uint8Array[]): Uint8Array {
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let at = 0;
  for (const p of parts) {
    out.set(p, at);
    at += p.length;
  }
  return out;
}
/** An SSH "string": a 4-byte length, then the bytes. */
function sshString(data: Uint8Array | string): Uint8Array {
  const bytes = typeof data === 'string' ? te.encode(data) : data;
  return concat(u32(bytes.length), bytes);
}
function base64(bytes: Uint8Array): string {
  let s = '';
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s);
}

export type GeneratedSshKey = { publicKey: string; privateKey: string };

/** True when this browser can create Ed25519 keys (Chrome 137+, Firefox 129+, Safari 17+). */
export async function canGenerateSshKey(): Promise<boolean> {
  try {
    await crypto.subtle.generateKey({ name: 'Ed25519' }, true, ['sign', 'verify']);
    return true;
  } catch {
    return false;
  }
}

export async function generateSshKey(comment: string): Promise<GeneratedSshKey> {
  const pair = (await crypto.subtle.generateKey({ name: 'Ed25519' }, true, ['sign', 'verify'])) as CryptoKeyPair;
  const pub = new Uint8Array(await crypto.subtle.exportKey('raw', pair.publicKey));
  // PKCS#8 for Ed25519 ends with the 32-byte seed
  const pkcs8 = new Uint8Array(await crypto.subtle.exportKey('pkcs8', pair.privateKey));
  const seed = pkcs8.slice(pkcs8.length - 32);
  const type = 'ssh-ed25519';
  const pubBlob = concat(sshString(type), sshString(pub));
  const check = crypto.getRandomValues(new Uint8Array(4));
  let secret = concat(check, check, sshString(type), sshString(pub), sshString(concat(seed, pub)), sshString(comment));
  // Pad to the cipher block size (8 for "none") with 1, 2, 3, …
  const pad = (8 - (secret.length % 8)) % 8;
  secret = concat(secret, new Uint8Array(Array.from({ length: pad }, (_, i) => i + 1)));
  const file = concat(te.encode('openssh-key-v1\0'), sshString('none'), sshString('none'), sshString(''), u32(1), sshString(pubBlob), sshString(secret));
  const body = base64(file).replace(/(.{70})/g, '$1\n').trimEnd();
  return {
    publicKey: `${type} ${base64(pubBlob)} ${comment}`,
    privateKey: `-----BEGIN OPENSSH PRIVATE KEY-----\n${body}\n-----END OPENSSH PRIVATE KEY-----\n`,
  };
}

/** A file name for the private key from the key's name: letters, digits, dot, dash and underscore only. */
export function keyFileName(name: string): string {
  const base = name.trim().replace(/[^A-Za-z0-9._-]+/g, '-').replace(/^-+|-+$/g, '');
  return `${base || 'dgu-gpu'}.pem`;
}

/** Hands a text file to the browser's download. */
export function downloadTextFile(name: string, text: string) {
  const url = URL.createObjectURL(new Blob([text], { type: 'application/x-pem-file' }));
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 2000);
}
