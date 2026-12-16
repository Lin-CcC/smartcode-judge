import { mkdtempSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { ensureDeviceId, loadState, redact, saveState, type ClientState } from './store';

describe('device id', () => {
  it('keeps a valid 64-hex id, otherwise derives from random bytes', () => {
    const valid = 'a'.repeat(64);
    expect(ensureDeviceId(valid, () => Buffer.alloc(32))).toBe(valid);
    const id = ensureDeviceId(null, () => Buffer.alloc(32, 7));
    expect(id).toMatch(/^[0-9a-f]{64}$/);
    expect(id).toBe(ensureDeviceId(null, () => Buffer.alloc(32, 7)));
    expect(ensureDeviceId('not-a-hash', () => Buffer.alloc(32, 1))).toMatch(/^[0-9a-f]{64}$/);
  });
});

describe('state', () => {
  it('round-trips and never persists plaintext tokens in logs', () => {
    const dir = mkdtempSync(join(tmpdir(), 'scj-'));
    const file = join(dir, 'nested', 'state.json');
    const st: ClientState = {
      deviceId: 'b'.repeat(64),
      consentVersion: '2026-10-29-v1',
      accessToken: 'x'.repeat(20),
      clientToken: null,
      entryTicket: null,
      activityId: 148,
      activityTitle: '期中考试',
      sessionStartAt: 1_760_000_000_000,
      sessionEndAt: 1_760_007_200_000,
      seatNo: 'A01',
      ticketNo: 'T-1',
      serverTime: 1_759_999_000_000,
      serverTimeAt: 1_759_999_000_000
    };
    saveState(file, st);
    expect(loadState(file)).toEqual(st);

    const logged = JSON.stringify(redact(st));
    expect(logged).not.toContain('x'.repeat(20));
    expect(logged).toContain('len=20');
    expect(readFileSync(file, 'utf8')).toContain('2026-10-29-v1');
  });

  it('returns an empty state for a missing or corrupt file', () => {
    const dir = mkdtempSync(join(tmpdir(), 'scj-'));
    expect(loadState(join(dir, 'missing.json')).deviceId).toBe('');
    saveState(join(dir, 'bad.json'), {
      deviceId: '',
      consentVersion: null,
      accessToken: null,
      clientToken: null,
      entryTicket: null,
      activityId: null,
      activityTitle: null,
      sessionStartAt: null,
      sessionEndAt: null,
      seatNo: null,
      ticketNo: null,
      serverTime: null,
      serverTimeAt: null
    });
    expect(loadState(join(dir, 'bad.json')).consentVersion).toBeNull();
  });
});
