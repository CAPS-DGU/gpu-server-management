import { describe, expect, it } from 'vitest';
import { duration, mib, plural, timeOrDateTime } from './format';

describe('format', () => {
  it('sizes in MiB/GiB', () => {
    expect(mib(512)).toBe('512 MiB');
    expect(mib(4096)).toBe('4 GiB');
    expect(mib(3584)).toBe('3.5 GiB');
    expect(mib(null)).toBe('—');
  });
  it('durations', () => {
    const start = '2026-11-29T10:00:00Z';
    expect(duration(start, '2026-11-29T10:00:40Z')).toBe('40s');
    expect(duration(start, '2026-11-29T12:14:00Z')).toBe('2h 14m');
    expect(duration(start, '2026-12-01T13:00:00Z')).toBe('2d 3h');
  });
  it('a moment today is written as the time alone, another day with its date', () => {
    const now = new Date(2026, 11, 3, 11, 0).getTime();
    const today = timeOrDateTime(new Date(2026, 11, 3, 15, 16).toISOString(), now);
    expect(today).toMatch(/3:16/);
    expect(today).not.toMatch(/2026/);
    expect(timeOrDateTime(new Date(2026, 11, 4, 1, 0).toISOString(), now)).toMatch(/2026/);
    expect(timeOrDateTime(null)).toBe('—');
  });
  it('plurals', () => {
    expect(plural(1, '{n} seat', '{n} seats')).toBe('1 seat');
    expect(plural(3, '{n} seat', '{n} seats')).toBe('3 seats');
  });
});
