import { describe, expect, it } from 'vitest';
import { EntryEngine, evaluateSelfCheck } from './engine.js';
import type { ProbeSnapshot } from '../probes/index.js';

const snap: ProbeSnapshot = {
  procs: [],
  fullscreen: true,
  monitorCount: 1,
  foregroundCategory: 'exam',
  remoteSession: false,
  osVersion: 'Windows 11 23H2',
  vmSuspect: false,
  takenAt: 1
};

const ctx = { deviceId: 'a'.repeat(64), accessToken: 'tok' };

describe('evaluateSelfCheck', () => {
  it('passes a healthy machine', () => {
    const r = evaluateSelfCheck(snap, 1_000_000, 1_000_000);
    expect(r.ok).toBe(true);
    expect(r.items.map((i) => i.key)).toEqual(['os', 'clock', 'monitor', 'vm']);
  });

  it('fails on clock drift beyond 120s', () => {
    const bad = evaluateSelfCheck(snap, 1_000_000, 1_400_000);
    expect(bad.ok).toBe(false);
    expect(bad.items.find((i) => i.key === 'clock')!.ok).toBe(false);
  });

  it('blocks unknown OS but only warns on multiple monitors', () => {
    const multi = evaluateSelfCheck({ ...snap, monitorCount: 2 }, 0, 0);
    expect(multi.ok).toBe(true);
    expect(multi.items.find((i) => i.key === 'monitor')!.ok).toBe(false);

    const unknownOs = evaluateSelfCheck({ ...snap, osVersion: 'unknown' }, 0, 0);
    expect(unknownOs.ok).toBe(false);
  });

  it('flags suspected VMs without blocking entry', () => {
    const r = evaluateSelfCheck({ ...snap, vmSuspect: true }, 0, 0);
    expect(r.ok).toBe(true);
    expect(r.items.find((i) => i.key === 'vm')!.ok).toBe(false);
  });
});

describe('EntryEngine', () => {
  const api = {
    start: async () => ({
      entryTicket: 'a'.repeat(32),
      qrToken: 'q'.repeat(32),
      qrExpiresAt: 999,
      seatNo: 'A01',
      ticketNo: 'T-1',
      entryModes: ['qr', 'password'],
      activityId: 148,
      activityTitle: '期中考试',
      sessionStartAt: 1_760_000_000_000,
      sessionEndAt: 1_760_007_200_000,
      serverTime: 1_759_999_000_000
    }),
    entryStatus: async () => ({
      status: 'authorized',
      clientToken: 'c'.repeat(48),
      sessionStartAt: 1_760_000_000_000,
      sessionEndAt: 1_760_007_200_000,
      serverTime: 1_759_999_000_000
    }),
    entryPassword: async () => ({ status: 'authorized', clientToken: 'c'.repeat(48) })
  } as never;

  it('starts only with the current consent version', async () => {
    const e = new EntryEngine(api, '1.0.0');
    await expect(e.start(1, snap, null, ctx)).rejects.toThrow('请先阅读并同意监考说明');
    await expect(e.start(1, snap, '2026-10-29', ctx)).rejects.toThrow('请先阅读并同意监考说明');
    const r = await e.start(1, snap, '2026-10-29-v1', ctx);
    expect(r.entryTicket).toBe('a'.repeat(32));
    expect(r.entryModes).toEqual(['qr', 'password']);
  });

  it('rejects a bad device id before calling the server', async () => {
    let called = false;
    const spy = { ...(api as object), start: async () => { called = true; } } as never;
    await expect(
      new EntryEngine(spy, '1.0.0').start(1, snap, '2026-10-29-v1', { ...ctx, deviceId: 'zz' })
    ).rejects.toThrow('设备标识异常');
    expect(called).toBe(false);
  });

  it('rejects a malformed client token', async () => {
    const bad = { ...(api as object), entryStatus: async () => ({ status: 'authorized', clientToken: 'short' }) } as never;
    await expect(new EntryEngine(bad, '1.0.0').poll('a'.repeat(32), 'tok')).rejects.toThrow('授权返回异常');
  });

  it('returns pending status untouched', async () => {
    const pending = { ...(api as object), entryStatus: async () => ({ status: 'pending' }) } as never;
    await expect(new EntryEngine(pending, '1.0.0').poll('a'.repeat(32), 'tok')).resolves.toMatchObject({
      status: 'pending'
    });
  });

  it('accepts the password channel result', async () => {
    const r = await new EntryEngine(api, '1.0.0').submitPassword('a'.repeat(32), 'ABCD2345', 'tok');
    expect(r.clientToken).toHaveLength(48);
  });

  it('carries the session window for the waiting room', async () => {
    const r = await new EntryEngine(api, '1.0.0').start(1, snap, '2026-10-29-v1', ctx);
    expect(r.activityId).toBe(148);
    expect(r.activityTitle).toBe('期中考试');
    expect(r.sessionStartAt).toBe(1_760_000_000_000);
    expect(r.sessionEndAt).toBe(1_760_007_200_000);
    expect(r.serverTime).toBe(1_759_999_000_000);
  });

  it('passes the session window through the authorization poll', async () => {
    const r = await new EntryEngine(api, '1.0.0').poll('a'.repeat(32), 'tok');
    expect(r.status).toBe('authorized');
    expect(r.sessionStartAt).toBe(1_760_000_000_000);
    expect(r.clientToken).toHaveLength(48);
  });
});
