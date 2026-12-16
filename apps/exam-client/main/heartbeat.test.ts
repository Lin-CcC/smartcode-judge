import { afterEach, describe, expect, it, vi } from 'vitest';
import { HeartbeatLoop } from './heartbeat.js';

afterEach(() => {
  vi.useRealTimers();
});

describe('HeartbeatLoop', () => {
  it('degrades after two consecutive failures and recovers on success', async () => {
    let fail = true;
    const loop = new HeartbeatLoop({
      intervalMs: 25_000,
      tick: async () => {
        if (fail) throw new Error('network');
      }
    });
    loop.start();
    await loop.runOnce();
    await loop.runOnce();
    expect(loop.status()).toBe('degraded');
    fail = false;
    await loop.runOnce();
    expect(loop.status()).toBe('running');
    loop.stop();
    expect(loop.status()).toBe('idle');
  });

  it('ticks on the configured interval and stops cleanly', async () => {
    vi.useFakeTimers();
    const tick = vi.fn(async () => {});
    const loop = new HeartbeatLoop({ intervalMs: 25_000, tick });
    loop.start();
    await vi.advanceTimersByTimeAsync(25_000);
    expect(tick).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(25_000);
    expect(tick).toHaveBeenCalledTimes(2);
    loop.stop();
    await vi.advanceTimersByTimeAsync(100_000);
    expect(tick).toHaveBeenCalledTimes(2);
  });

  it('does not double-start', async () => {
    vi.useFakeTimers();
    const tick = vi.fn(async () => {});
    const loop = new HeartbeatLoop({ intervalMs: 1000, tick });
    loop.start();
    loop.start();
    await vi.advanceTimersByTimeAsync(3000);
    expect(tick).toHaveBeenCalledTimes(3);
    loop.stop();
  });
});
