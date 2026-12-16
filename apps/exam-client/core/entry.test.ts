import { describe, expect, it } from 'vitest';
import { canRefreshQr, entryErrorText, resolvePollDelay } from './entry';

describe('entry pacing', () => {
  it('polls every 2s while pending, stops otherwise', () => {
    expect(resolvePollDelay('pending')).toBe(2000);
    for (const s of ['authorized', 'rejected', 'expired', 'ended']) {
      expect(resolvePollDelay(s)).toBeNull();
    }
  });

  it('only pending can refresh qr', () => {
    expect(canRefreshQr('pending')).toBe(true);
    for (const s of ['authorized', 'rejected', 'expired', 'ended']) {
      expect(canRefreshQr(s)).toBe(false);
    }
  });

  it('prefers the server message and falls back to local copy', () => {
    expect(entryErrorText('rejected', '监考备注：请出示学生证')).toBe('监考备注：请出示学生证');
    expect(entryErrorText('rejected', '')).toContain('拒绝');
    expect(entryErrorText('expired', '')).toContain('二维码已过期');
    expect(entryErrorText('ended', '')).toContain('重新入场');
  });
});
