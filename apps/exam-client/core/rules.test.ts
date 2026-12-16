import { describe, expect, it } from 'vitest';
import { matchRules, type Rule } from './rules';

const rules: Rule[] = [
  { ruleId: 'chat.wechat', processName: 'WeChat.exe', category: 'chat', action: 'flag' },
  { ruleId: 'remote.todesk', processName: 'ToDesk.exe', category: 'remote', action: 'flag' }
];

describe('matchRules', () => {
  it('matches exe names case-insensitively and is stable per rule', () => {
    const m = matchRules(rules, [
      { name: 'wechat.exe', pid: 900 },
      { name: 'WECHAT.EXE', pid: 500 }
    ]);
    expect(m).toEqual([
      { ruleId: 'chat.wechat', processName: 'WECHAT.EXE', category: 'chat', pid: 500 }
    ]);
  });

  it('never matches the client itself or its children', () => {
    const m = matchRules(
      [{ ruleId: 'self', processName: 'electron.exe', category: 'browser', action: 'flag' }],
      [
        { name: 'electron.exe', pid: 100 },
        { name: 'electron.exe', pid: 101, parentPid: 100 }
      ],
      { selfNames: ['electron.exe'], selfPids: [100] }
    );
    expect(m).toEqual([]);
  });

  it('excludes children of client pids even when the name differs', () => {
    const m = matchRules(
      [{ ruleId: 'renderer', processName: 'electron.exe', category: 'browser', action: 'flag' }],
      [{ name: 'electron.exe', pid: 200, parentPid: 100 }],
      { selfPids: [100] }
    );
    expect(m).toEqual([]);
  });

  it('drops rules with empty id or unknown category', () => {
    const m = matchRules(
      [
        { ruleId: '', processName: 'chrome.exe', category: 'browser', action: 'flag' },
        { ruleId: 'x', processName: 'chrome.exe', category: 'unknown' as never, action: 'flag' }
      ],
      [{ name: 'chrome.exe', pid: 1 }]
    );
    expect(m).toEqual([]);
  });

  it('returns one match per ruleId even with duplicate rules', () => {
    const m = matchRules(
      [
        { ruleId: 'chat.wechat', processName: 'WeChat.exe', category: 'chat', action: 'flag' },
        { ruleId: 'chat.wechat', processName: 'Weixin.exe', category: 'chat', action: 'flag' }
      ],
      [
        { name: 'WeChat.exe', pid: 1 },
        { name: 'Weixin.exe', pid: 2 }
      ]
    );
    expect(m).toHaveLength(1);
    expect(m[0].ruleId).toBe('chat.wechat');
  });
});
