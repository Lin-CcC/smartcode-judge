import { describe, expect, it } from 'vitest';
import { EventBuffer, MAX_BATCH, buildHeartbeat, sanitizeEvent } from './events';

describe('sanitizeEvent', () => {
  it('keeps only whitelisted fields', () => {
    const e = sanitizeEvent({
      type: 'client_app',
      ruleId: 'chat.wechat',
      processName: 'WeChat.exe',
      category: 'chat',
      occurredAt: 1,
      count: 2,
      windowTitle: 'secret',
      path: 'C:\\x',
      clipboard: 'abc'
    });
    expect(e).toEqual({
      type: 'client_app',
      ruleId: 'chat.wechat',
      processName: 'WeChat.exe',
      category: 'chat',
      occurredAt: 1,
      count: 2
    });
    expect(Object.keys(e!).sort()).toEqual([
      'category',
      'count',
      'occurredAt',
      'processName',
      'ruleId',
      'type'
    ]);
  });

  it('rejects unknown types, bad categories and malformed payloads', () => {
    expect(
      sanitizeEvent({ type: 'hack', ruleId: 'r', processName: 'p', category: 'chat', occurredAt: 1, count: 1 })
    ).toBeNull();
    expect(
      sanitizeEvent({ type: 'client_focus', ruleId: 'r', processName: 'p', category: 'nope', occurredAt: 1, count: 1 })
    ).toBeNull();
    expect(sanitizeEvent({ type: 'client_focus', ruleId: 'r', processName: 'p', category: 'system' })).toBeNull();
    expect(sanitizeEvent(null)).toBeNull();
  });

  it('truncates fields and clamps count', () => {
    const e = sanitizeEvent({
      type: 'client_focus',
      ruleId: 'focus.blur',
      processName: 'x'.repeat(90),
      category: 'system',
      occurredAt: 1,
      count: 5000
    })!;
    expect(e.processName.length).toBe(64);
    expect(e.count).toBe(999);
    expect(
      sanitizeEvent({
        type: 'client_focus',
        ruleId: 'focus.blur',
        processName: 'x',
        category: 'system',
        occurredAt: 1,
        count: 0
      })!.count
    ).toBe(1);
  });
});

describe('EventBuffer', () => {
  it('caps batches at MAX_BATCH and keeps the remainder', () => {
    const b = new EventBuffer();
    for (let i = 0; i < 25; i++) {
      b.push([
        { type: 'client_focus', ruleId: 'r', processName: 'p', category: 'system', occurredAt: i, count: 1 }
      ]);
    }
    expect(b.take()).toHaveLength(MAX_BATCH);
    expect(b.size()).toBe(5);
    expect(b.take()[0].occurredAt).toBe(20);
  });

  it('clears on demand', () => {
    const b = new EventBuffer();
    b.push([{ type: 'client_focus', ruleId: 'r', processName: 'p', category: 'system', occurredAt: 1, count: 1 }]);
    b.clear();
    expect(b.size()).toBe(0);
  });
});

describe('buildHeartbeat', () => {
  it('caps matchedRules at 20 and strips pid', () => {
    const matches = Array.from({ length: 25 }, (_, i) => ({
      ruleId: 'r' + i,
      processName: 'p.exe',
      category: 'chat' as const,
      pid: i
    }));
    const hb = buildHeartbeat({
      seq: 3,
      fullscreen: true,
      monitorCount: 2,
      foregroundCategory: 'exam',
      clockSkewMs: 12,
      matches
    }) as any;
    expect(hb.matchedRules).toHaveLength(20);
    expect(hb.matchedRules[0]).toEqual({ ruleId: 'r0', processName: 'p.exe', category: 'chat' });
    expect(hb.seq).toBe(3);
    expect(Object.keys(hb).sort()).toEqual([
      'clockSkewMs',
      'foregroundCategory',
      'fullscreen',
      'matchedRules',
      'monitorCount',
      'seq'
    ]);
  });
});
