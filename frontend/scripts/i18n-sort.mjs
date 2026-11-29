// Rewrites a locale table sorted by source string (same order as `npm run i18n -- --json`), keeping its header.
//   node scripts/i18n-sort.mjs ko
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const locale = process.argv[2] ?? 'ko';
const file = path.join(root, `packages/shared/src/i18n/${locale}.ts`);
const src = fs.readFileSync(file, 'utf8');
const open = `registerLocale('${locale}', `;
const at = src.indexOf(open);
const body = src.slice(at + open.length, src.lastIndexOf('}') + 1).replace(/,\s*}$/, '}');
const table = JSON.parse(body);
const keys = Object.keys(table).sort((a, b) => a.localeCompare(b));
const lines = keys.map((k) => `  ${JSON.stringify(k)}: ${JSON.stringify(table[k])},`);
fs.writeFileSync(file, `${src.slice(0, at)}${open}{\n${lines.join('\n')}\n});\n`);
console.log(`${keys.length} entries sorted in ${path.relative(root, file)}`);
