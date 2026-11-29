// gettext-style i18n: components write the English source text, t('Create instance'), and a
// locale maps source strings to its own text. English is the source and needs no table.
// Placeholders: t('{count} running', { count: 3 }).
// The Korean table is written after the English UI is complete, from how Korean cloud consoles
// phrase things (see the team's glossary), not by translating these strings one by one.
import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';

export type Locale = 'en' | 'ko';
export type Vars = Record<string, string | number | null | undefined>;
type Table = Record<string, string>;

const tables: Record<Locale, Table> = { en: {}, ko: {} };

/** Register a locale's table (source string → text). */
export function registerLocale(locale: Locale, table: Table) {
  tables[locale] = { ...tables[locale], ...table };
}

let current: Locale = 'en';

/** Locales that can be offered: English always, others once their table has content. */
export function availableLocales(): Locale[] {
  return (['en', 'ko'] as Locale[]).filter((l) => l === 'en' || Object.keys(tables[l]).length > 0);
}

function interpolate(text: string, vars?: Vars) {
  if (!vars) return text;
  return text.replace(/\{(\w+)\}/g, (m, k) => (vars[k] === undefined || vars[k] === null ? m : String(vars[k])));
}

/** Translate outside React (error messages, formatters). */
export function translate(source: string, vars?: Vars) {
  return interpolate(tables[current][source] ?? source, vars);
}

export function currentLocale() {
  return current;
}

type Ctx = { locale: Locale; setLocale: (l: Locale) => void; t: (source: string, vars?: Vars) => string };
const I18nContext = createContext<Ctx>({ locale: 'en', setLocale: () => {}, t: translate });

const STORAGE_KEY = 'caps.locale';

function initialLocale(): Locale {
  try {
    const saved = localStorage.getItem(STORAGE_KEY);
    if ((saved === 'en' || saved === 'ko') && availableLocales().includes(saved)) return saved;
  } catch {
    // storage blocked
  }
  // First visit: follow the browser's language when we have it
  const browser = (navigator.languages?.[0] ?? navigator.language ?? 'en').toLowerCase();
  return browser.startsWith('ko') && availableLocales().includes('ko') ? 'ko' : 'en';
}

export function I18nProvider({ children }: { children: ReactNode }) {
  const [locale, setLocaleState] = useState<Locale>(() => {
    current = initialLocale();
    document.documentElement.lang = current;
    return current;
  });
  const setLocale = useCallback((l: Locale) => {
    current = l;
    try {
      localStorage.setItem(STORAGE_KEY, l);
    } catch {
      // ignore
    }
    document.documentElement.lang = l;
    setLocaleState(l);
  }, []);
  const value = useMemo<Ctx>(() => ({ locale, setLocale, t: (s, v) => interpolate(tables[locale][s] ?? s, v) }), [locale, setLocale]);
  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}

export function useI18n() {
  return useContext(I18nContext);
}

export function useT() {
  return useContext(I18nContext).t;
}

const LOCALE_NAMES: Record<Locale, string> = { en: 'English', ko: '한국어' };

/** Language choice; renders nothing while English is the only locale. */
export function LanguageSwitch({ compact }: { compact?: boolean }) {
  const { locale, setLocale } = useI18n();
  const locales = availableLocales();
  if (locales.length < 2) return null;
  return (
    <select
      className="select"
      style={compact ? { width: 'auto', height: 30, padding: '0 28px 0 8px', fontSize: 13 } : { width: 'auto' }}
      value={locale}
      onChange={(e) => setLocale(e.target.value as Locale)}
      aria-label="Language / 언어"
    >
      {locales.map((l) => (
        <option key={l} value={l}>
          {LOCALE_NAMES[l]}
        </option>
      ))}
    </select>
  );
}
