import { describe, expect, it } from 'vitest';
import { detectListColumns, listRows, templateHeaders } from './account-file';

describe('account lists', () => {
  it('reads a Google Forms export: timestamp column, Korean headers, password column', () => {
    const rows = [
      ['타임스탬프', '학번', '이름', '초기 비밀번호'],
      ['2027. 2. 20 오후 3:00:00', '2027123456', '홍길동', 'Pass1234'],
      ['', '', '', ''],
      ['2027. 2. 20 오후 3:01:00', '2027123457', '김철수', ''],
    ];
    const c = detectListColumns(rows);
    expect(c).toEqual({ headerRow: 0, idCol: 1, nameCol: 2, passwordCol: 3, creditsCol: -1 });
    expect(listRows(rows, c)).toEqual([
      { row: 2, studentNo: '2027123456', name: '홍길동', password: 'Pass1234', credits: null },
      { row: 4, studentNo: '2027123457', name: '김철수', password: null, credits: null },
    ]);
  });

  it('finds the template headers in both languages and keeps title rows out', () => {
    const rows = [['2026 전기 졸업 예정자 명단'], [], ['학번 (Student ID)', '이름 (Name)'], ['2021123456', '이영희']];
    const c = detectListColumns(rows);
    expect(c.headerRow).toBe(2);
    expect(c.passwordCol).toBe(-1);
    expect(listRows(rows, c)).toEqual([{ row: 4, studentNo: '2021123456', name: '이영희', password: null, credits: null }]);
  });

  it('reads the optional starting-credits column of the create template as written; an empty cell is no credits', () => {
    const rows = [templateHeaders('CREATE'), ['2027123456', '홍길동', 'Pass1234', '10'], ['2027123457', '김철수', 'Pass1234', ''], ['2027123458', '박영수', 'Pass1234', ' 2.5 ']];
    const c = detectListColumns(rows);
    expect(c.creditsCol).toBe(3);
    expect(listRows(rows, c).map((r) => r.credits)).toEqual(['10', null, '2.5']);
    expect(templateHeaders('DORMANT')).toHaveLength(2);
  });
});
