import { useEffect, useState, type ReactNode } from 'react';
import { useT } from '../i18n';

/** The operating system instructions are written for. */
export type Os = 'windows' | 'macos' | 'linux';

const KEY = 'caps.os';
const OSES: Os[] = ['windows', 'macos', 'linux'];
const listeners = new Set<(os: Os) => void>();
let current: Os | null = null;

/** Best guess from the browser; phones count as the computer they are most often paired with. */
export function detectOs(): Os {
  const nav = navigator as Navigator & { userAgentData?: { platform?: string } };
  const p = (nav.userAgentData?.platform || nav.platform || nav.userAgent || '').toLowerCase();
  if (p.includes('win')) return 'windows';
  if (p.includes('mac') || p.includes('iphone') || p.includes('ipad')) return 'macos';
  return 'linux';
}

function initial(): Os {
  if (current) return current;
  try {
    const saved = localStorage.getItem(KEY) as Os | null;
    if (saved && OSES.includes(saved)) current = saved;
  } catch {
    // storage blocked: fall back to detection
  }
  current ??= detectOs();
  return current;
}

/** The visitor's OS: detected, then whatever they chose last. All OsTabs on a page switch together. */
export function useOs(): [Os, (os: Os) => void] {
  const [os, setOs] = useState<Os>(initial);
  useEffect(() => {
    listeners.add(setOs);
    return () => {
      listeners.delete(setOs);
    };
  }, []);
  const choose = (next: Os) => {
    current = next;
    try {
      localStorage.setItem(KEY, next);
    } catch {
      // not remembered, still switched
    }
    listeners.forEach((l) => l(next));
  };
  return [os, choose];
}

export const OS_NAMES: Record<Os, string> = { windows: 'Windows', macos: 'macOS', linux: 'Linux' };

/** Tabs for Windows / macOS / Linux around instructions; children get the chosen OS. */
export function OsTabs({ children, label }: { children: (os: Os) => ReactNode; label?: string }) {
  const t = useT();
  const [os, choose] = useOs();
  return (
    <div className="os-tabs">
      <div className="tabs" role="tablist" aria-label={label ?? t('Your computer')}>
        {OSES.map((v) => (
          <button key={v} type="button" role="tab" aria-selected={os === v} onClick={() => choose(v)}>
            {OS_NAMES[v]}
          </button>
        ))}
      </div>
      <div role="tabpanel">{children(os)}</div>
    </div>
  );
}
