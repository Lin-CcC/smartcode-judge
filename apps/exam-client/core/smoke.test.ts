import { describe, expect, it } from 'vitest';
import { CONSENT_TEXT, CONSENT_VERSION, consentSatisfied } from './consent';

describe('scaffold', () => {
  it('consent version is frozen', () => {
    expect(CONSENT_VERSION).toBe('2026-10-29-v1');
  });

  it('accepts only the exact current version', () => {
    expect(consentSatisfied('2026-10-29-v1')).toBe(true);
    expect(consentSatisfied('2026-10-29')).toBe(false);
    expect(consentSatisfied(null)).toBe(false);
  });

  it('states the privacy boundary verbatim', () => {
    const joined = CONSENT_TEXT.join('');
    expect(joined).toContain('不会采集屏幕画面、摄像头、麦克风、键盘输入、剪贴板内容');
    expect(joined).toContain('不会仅凭自动信号扣分、判作弊或修改成绩');
    expect(joined).toContain('保留 1 年');
  });
});
