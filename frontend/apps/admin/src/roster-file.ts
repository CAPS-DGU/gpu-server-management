// Reading a roster from what a university office actually sends: an .xlsx export of the 학사 system (often with
// title rows above the header) or a .csv saved by Korean Excel (often CP949, not UTF-8). Only rows leave the browser.
import readXlsxFile from 'read-excel-file/browser';

export type Sheet = { name: string; rows: string[][] };

const ID_HEADER = /학번|student\s*(id|no|number)|^id$|^학생\s*번호$/i;
const NAME_HEADER = /성명|이름|^name$|student\s*name/i;
const STUDENT_NO = /^[a-z0-9]{4,20}$/;

function cellText(v: unknown): string {
  if (v === null || v === undefined) return '';
  if (typeof v === 'number') return Number.isInteger(v) ? String(v) : String(v);
  if (v instanceof Date) return v.toISOString().slice(0, 10);
  return String(v).trim();
}

/** Decode a text file: UTF-8 first (with or without BOM), else CP949/EUC-KR as Korean Excel writes it. */
function decodeText(buf: ArrayBuffer): string {
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(buf).replace(/^﻿/, '');
  } catch {
    return new TextDecoder('euc-kr').decode(buf);
  }
}

/** CSV or tab-separated text (pasted from a spreadsheet); quotes and "" escapes handled. */
export function parseDelimited(text: string): string[][] {
  const delim = text.split('\n', 1)[0].includes('\t') ? '\t' : ',';
  const rows: string[][] = [];
  let row: string[] = [];
  let cell = '';
  let quoted = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (quoted) {
      if (c === '"' && text[i + 1] === '"') {
        cell += '"';
        i++;
      } else if (c === '"') quoted = false;
      else cell += c;
    } else if (c === '"' && cell === '') quoted = true;
    else if (c === delim) {
      row.push(cell.trim());
      cell = '';
    } else if (c === '\n' || c === '\r') {
      if (c === '\r' && text[i + 1] === '\n') i++;
      row.push(cell.trim());
      rows.push(row); // empty lines too, so row numbers match the file
      row = [];
      cell = '';
    } else cell += c;
  }
  row.push(cell.trim());
  rows.push(row);
  while (rows.length && rows[rows.length - 1].every((x) => x === '')) rows.pop();
  return rows;
}

export async function readRosterFile(file: File): Promise<Sheet[]> {
  if (/\.xlsx$/i.test(file.name)) {
    const sheets = await readXlsxFile(file);
    // Empty rows are kept so that row numbers in messages match what the administrator sees in Excel
    return sheets.map((s) => ({ name: s.sheet, rows: s.data.map((r) => r.map(cellText)) }));
  }
  if (/\.(csv|txt|tsv)$/i.test(file.name)) {
    return [{ name: file.name, rows: parseDelimited(decodeText(await file.arrayBuffer())) }];
  }
  throw new Error('xls');
}

/** Find the header row (within the first 10 rows) and the student ID / name columns. */
export function detectColumns(rows: string[][]): { headerRow: number; idCol: number; nameCol: number } {
  for (let r = 0; r < Math.min(10, rows.length); r++) {
    const idCol = rows[r].findIndex((c) => ID_HEADER.test(c));
    if (idCol >= 0) return { headerRow: r, idCol, nameCol: rows[r].findIndex((c) => NAME_HEADER.test(c)) };
  }
  // No header: the first column that looks like student IDs, and the next column as names
  const idCol = (rows[0] ?? []).findIndex((c) => STUDENT_NO.test(c.toLowerCase()));
  return { headerRow: -1, idCol: Math.max(0, idCol), nameCol: idCol >= 0 && (rows[0]?.length ?? 0) > idCol + 1 ? idCol + 1 : -1 };
}

export type Extracted = {
  entries: { studentNo: string; name: string | null }[];
  rejected: { row: number; value: string }[];
  duplicates: number;
};

export function extract(rows: string[][], headerRow: number, idCol: number, nameCol: number): Extracted {
  const seen = new Set<string>();
  const out: Extracted = { entries: [], rejected: [], duplicates: 0 };
  rows.slice(headerRow + 1).forEach((r, i) => {
    const raw = (r[idCol] ?? '').trim();
    const id = raw.toLowerCase();
    if (!STUDENT_NO.test(id)) {
      if (raw !== '') out.rejected.push({ row: headerRow + 2 + i, value: raw });
      return;
    }
    if (seen.has(id)) {
      out.duplicates++;
      return;
    }
    seen.add(id);
    const name = nameCol >= 0 ? (r[nameCol] ?? '').trim() : '';
    out.entries.push({ studentNo: id, name: name || null });
  });
  return out;
}
