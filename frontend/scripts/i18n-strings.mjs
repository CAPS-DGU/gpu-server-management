// Lists the English source strings of both consoles (what a locale table has to cover) and
// English text that is not wrapped in t() (it would stay English in every locale).
//
//   node scripts/i18n-strings.mjs            → summary and untranslatable text
//   node scripts/i18n-strings.mjs --json     → all source strings as JSON (sorted, with files)
//   node scripts/i18n-strings.mjs --check ko → source strings missing from the Korean table
//
// Source strings are the first argument of t(…), translate(…), the two forms of fmt.plural(…)
// and the values of the ERRORS table in labels.ts. Only plain string literals are recognised;
// t() calls with computed arguments are reported so they can be rewritten.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const dirs = ['apps/console/src', 'apps/admin/src', 'packages/shared/src'];
const files = [];
const walk = (d) => {
  for (const e of fs.readdirSync(d, { withFileTypes: true })) {
    const p = path.join(d, e.name);
    if (e.isDirectory()) walk(p);
    else if (/\.(tsx?|mjs)$/.test(e.name) && !p.includes('/api/schema.ts')) files.push(p);
  }
};
dirs.forEach((d) => walk(path.join(root, d)));

// '…' or "…" with escapes (no template literals)
const STR = String.raw`'((?:[^'\\]|\\.)*)'|"((?:[^"\\]|\\.)*)"`;
const unescape = (s) => s.replace(/\\(['"\\])/g, '$1').replace(/\\n/g, '\n');
const strings = new Map();
const computed = [];
const bare = [];
const add = (text, file) => {
  if (!text) return;
  if (!strings.has(text)) strings.set(text, new Set());
  strings.get(text).add(path.relative(root, file));
};

for (const file of files) {
  const src = fs.readFileSync(file, 'utf8');
  const rel = path.relative(root, file);
  for (const m of src.matchAll(new RegExp(String.raw`\b(?:t|translate)\(\s*(?:${STR})`, 'g'))) add(unescape(m[1] ?? m[2]), file);
  for (const m of src.matchAll(new RegExp(String.raw`\bplural\([^,]+,\s*(?:${STR})\s*,\s*(?:${STR})`, 'g'))) {
    add(unescape(m[1] ?? m[2]), file);
    add(unescape(m[3] ?? m[4]), file);
  }
  for (const m of src.matchAll(/\bt\(\s*(?!['"])([^)'"]{1,40})/g)) {
    if (!/^(s|source|text|label|one|many|n === 1|ERRORS)/.test(m[1].trim())) computed.push(`${rel}: t(${m[1].trim()}…)`);
  }
  if (rel.endsWith('labels.ts')) {
    const table = src.slice(src.indexOf('const ERRORS'), src.indexOf('};', src.indexOf('const ERRORS')));
    for (const m of table.matchAll(new RegExp(String.raw`^\s+[A-Z_]+:\s*(?:${STR})`, 'gm'))) add(unescape(m[1] ?? m[2]), file);
  }
  if (rel.endsWith('.tsx')) {
    // JSX text with words that is not inside {…}: likely forgotten t()
    for (const m of src.matchAll(/>\s*([A-Za-z][A-Za-z ,.'’!?-]{3,})\s*</g)) {
      const text = m[1].trim();
      if (/^(GPU|SSH|CSV|VS Code|JupyterLab|TensorBoard|Windows|macOS|Linux|DGU GPU Cloud|scp|rsync|Promise|Connection timed out)$/.test(text)) continue;
      if (/[.?]\w/.test(text) || /^\w+$/.test(text) && /[a-z][A-Z]/.test(text)) continue; // code (api.get, asideRef.current?…), not prose
      bare.push(`${rel}: "${text}"`);
    }
    for (const m of src.matchAll(/\b(?:aria-label|title|placeholder|alt)="([A-Za-z][^"]{2,})"/g)) {
      if (!/^ssh-/.test(m[1])) bare.push(`${rel}: attribute "${m[1]}"`);
    }
  }
}

const args = process.argv.slice(2);
const sorted = [...strings.keys()].sort((a, b) => a.localeCompare(b));
if (args[0] === '--json') {
  console.log(JSON.stringify(sorted.map((s) => ({ source: s, files: [...strings.get(s)] })), null, 1));
} else if (args[0] === '--check') {
  const locale = args[1] ?? 'ko';
  const file = path.join(root, `packages/shared/src/i18n/${locale}.ts`);
  if (!fs.existsSync(file)) {
    console.log(`no table yet: ${path.relative(root, file)} — ${sorted.length} strings to write`);
    process.exit(1);
  }
  const table = fs.readFileSync(file, 'utf8');
  const missing = sorted.filter((s) => !table.includes(JSON.stringify(s)) && !table.includes(`'${s.replace(/'/g, "\\'")}'`));
  missing.forEach((s) => console.log('missing:', JSON.stringify(s)));
  console.log(`${sorted.length - missing.length} of ${sorted.length} strings in ${locale}`);
  process.exit(missing.length ? 1 : 0);
} else {
  console.log(`${sorted.length} source strings in ${files.length} files`);
  if (computed.length) console.log(`\nt() with a computed argument (not extractable):\n  ${computed.join('\n  ')}`);
  if (bare.length) console.log(`\nEnglish text outside t() (stays English in every locale):\n  ${bare.join('\n  ')}`);
}
