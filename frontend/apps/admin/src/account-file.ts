// The department's Excel lists for the account operations (create, make dormant, activate, grant a privilege):
// read in the browser (only the rows are sent), and the templates to download. Reading uses the sheet reader
// (title rows above the header, CP949 CSV from Korean Excel, Google Forms exports with a timestamp column).
import { detectColumns } from './sheet-file';

export type Columns = { headerRow: number; idCol: number; nameCol: number; passwordCol: number; creditsCol: number };
/** `credits` is the cell as written (starting credits, optional); the server reads and judges it. */
export type ListRow = { row: number; studentNo: string; name: string | null; password: string | null; credits: string | null };

const PASSWORD_HEADER = /비밀\s*번호|password|암호/i;
const CREDITS_HEADER = /크레딧|credit/i;

export function detectListColumns(rows: string[][]): Columns {
  const base = detectColumns(rows);
  const header = base.headerRow >= 0 ? rows[base.headerRow] : [];
  return { ...base, passwordCol: header.findIndex((c) => PASSWORD_HEADER.test(c)), creditsCol: header.findIndex((c) => CREDITS_HEADER.test(c)) };
}

/** Every non-empty row under the header, with its row number as Excel shows it. The server judges each row. */
export function listRows(rows: string[][], c: Columns): ListRow[] {
  const out: ListRow[] = [];
  rows.slice(c.headerRow + 1).forEach((r, i) => {
    const id = (r[c.idCol] ?? '').trim();
    if (id === '') return;
    const cell = (col: number) => (col >= 0 ? (r[col] ?? '').trim() || null : null);
    out.push({ row: c.headerRow + 2 + i, studentNo: id, name: cell(c.nameCol), password: cell(c.passwordCol), credits: cell(c.creditsCol) });
  });
  return out;
}

export type TemplateKind = 'CREATE' | 'DORMANT' | 'ACTIVATE' | 'PRIVILEGE';

/** Column headers in Korean with English, so both the office and the reader detect them */
export function templateHeaders(kind: TemplateKind): string[] {
  const base = ['학번 (Student ID)', '이름 (Name)'];
  return kind === 'CREATE' ? [...base, '초기 비밀번호 (Initial password)', '가입 크레딧 (Starting credits)'] : base;
}

/** Download an .xlsx template: the list sheet (headers only) and a sheet that explains it. */
export async function downloadTemplate(kind: TemplateKind, fileName: string, notes: string[]) {
  const { default: writeXlsxFile } = await import('write-excel-file/browser');
  const headers = templateHeaders(kind);
  const list = [headers.map((h) => ({ value: h, fontWeight: 'bold' as const }))];
  const help = notes.map((n) => [{ value: n }]);
  await writeXlsxFile([
    { data: list, sheet: '명단 (List)', columns: headers.map(() => ({ width: 24 })) },
    { data: help, sheet: '읽어 주세요 (Read me)', columns: [{ width: 100 }] },
  ]).toFile(fileName);
}
