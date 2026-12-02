// SSH keys created in this browser. The private key never leaves the computer: the console only remembers,
// here in the browser, which key files were downloaded, so that connection commands can name the file.
const KEY = 'caps.keys.downloaded';

export type DownloadedKey = { name: string; file: string; fingerprint?: string };

export function downloadedKeys(): DownloadedKey[] {
  try {
    const raw = JSON.parse(localStorage.getItem(KEY) ?? '[]');
    return Array.isArray(raw) ? raw.filter((k) => k && typeof k.name === 'string' && typeof k.file === 'string') : [];
  } catch {
    return [];
  }
}

export function rememberDownloadedKey(key: DownloadedKey) {
  try {
    const rest = downloadedKeys().filter((k) => k.name !== key.name);
    localStorage.setItem(KEY, JSON.stringify([...rest, key]));
  } catch {
    /* storage blocked: commands show the plain form */
  }
}

export function forgetDownloadedKey(name: string) {
  try {
    localStorage.setItem(KEY, JSON.stringify(downloadedKeys().filter((k) => k.name !== name)));
  } catch {
    /* nothing to forget */
  }
}
