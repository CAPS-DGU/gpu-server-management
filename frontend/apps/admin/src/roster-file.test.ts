import { describe, expect, it, vi } from 'vitest';

vi.mock('read-excel-file/browser', () => ({ default: vi.fn() }));
const { detectColumns, extract, parseDelimited } = await import('./roster-file');

describe('parseDelimited', () => {
  it('reads CSV with quotes, escaped quotes and CRLF, and keeps empty lines so row numbers match the file', () => {
    const rows = parseDelimited('학번,성명\r\n"2027,1","홍 ""길동"""\r\n\r\n2027990102,이다라\r\n');
    expect(rows).toEqual([['학번', '성명'], ['2027,1', '홍 "길동"'], [''], ['2027990102', '이다라']]);
  });
  it('reads tab-separated text pasted from a spreadsheet', () => {
    expect(parseDelimited('2027990101\t김가나\n2027990102\t이다라')).toEqual([['2027990101', '김가나'], ['2027990102', '이다라']]);
  });
});

describe('detectColumns', () => {
  it('finds the 학번 and 성명 header below title rows', () => {
    const rows = [['2027학년도 1학기 수강생 명단'], [], ['번호', '학번', '성명', '학과'], ['1', '2027990101', '김가나', '컴퓨터공학과']];
    expect(detectColumns(rows)).toEqual({ headerRow: 2, idCol: 1, nameCol: 2 });
  });
  it('understands English headers', () => {
    expect(detectColumns([['Name', 'Student ID'], ['Kim', '2027990101']])).toEqual({ headerRow: 0, idCol: 1, nameCol: 0 });
  });
  it('without a header takes the first column that looks like student IDs and the next as names', () => {
    expect(detectColumns([['x', '2027990101', '김가나']])).toEqual({ headerRow: -1, idCol: 1, nameCol: 2 });
  });
});

describe('extract', () => {
  it('lower-cases IDs, skips duplicates, reports non-IDs with the file row number, and keeps empty names as null', () => {
    const rows = [['학번', '성명'], ['ABC12345', '가'], [''], ['ab', '나'], ['abc12345', '중복'], ['20279901', '']];
    const out = extract(rows, 0, 0, 1);
    expect(out.entries).toEqual([
      { studentNo: 'abc12345', name: '가' },
      { studentNo: '20279901', name: null },
    ]);
    expect(out.rejected).toEqual([{ row: 4, value: 'ab' }]);
    expect(out.duplicates).toBe(1);
  });
});
