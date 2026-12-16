import { describe, expect, it } from 'vitest';
import { QrRotation, QR_REFRESH_MS, QR_TTL_MS } from './qr';

const T0 = 1_760_000_000_000;

describe('QrRotation', () => {
  it('asks for refresh at 45s and expires at 60s', () => {
    const q = new QrRotation(T0 + QR_TTL_MS);
    expect(q.tick(T0 + QR_REFRESH_MS - 1)).toBe('none');
    expect(q.tick(T0 + QR_REFRESH_MS)).toBe('refresh');
  });

  it('expires when ttl elapsed', () => {
    const q = new QrRotation(T0 + QR_TTL_MS);
    expect(q.tick(T0 + QR_TTL_MS)).toBe('expired');
  });

  it('refreshes at most once per ttl and resets cleanly', () => {
    const q = new QrRotation(T0 + QR_TTL_MS);
    expect(q.tick(T0 + QR_REFRESH_MS)).toBe('refresh');
    expect(q.tick(T0 + QR_REFRESH_MS + 100)).toBe('none');
    q.reset(T0 + 2 * QR_TTL_MS);
    expect(q.tick(T0 + QR_TTL_MS + QR_REFRESH_MS - 1000)).toBe('none');
    expect(q.tick(T0 + QR_TTL_MS + QR_REFRESH_MS)).toBe('refresh');
  });
});
