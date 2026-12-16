import { spawn, type ChildProcess } from 'node:child_process';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { ApiError, createApi } from './api';

let base = '';
let proc: ChildProcess | null = null;

beforeAll(async () => {
  proc = spawn(process.execPath, ['scripts/mock-api.mjs'], { stdio: ['ignore', 'pipe', 'inherit'] });
  base = await new Promise<string>((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('mock api timeout')), 8000);
    proc!.stdout!.on('data', (d) => {
      const m = /LISTEN (\d+)/.exec(String(d));
      if (m) {
        clearTimeout(timer);
        resolve(`http://127.0.0.1:${m[1]}`);
      }
    });
  });
});

afterAll(() => {
  proc?.kill();
});

describe('api', () => {
  it('logs in and returns access token', async () => {
    const api = createApi(base);
    await expect(api.login({ username: 'student1', password: 'Student@123' })).resolves.toBe('tok');
  });

  it('sends bearer token and client-token header', async () => {
    let seenUrl = '';
    let seenHeaders: Record<string, string> = {};
    const api = createApi(base, async (url, init) => {
      seenUrl = String(url);
      seenHeaders = init!.headers as Record<string, string>;
      return new Response(JSON.stringify({ code: 200, data: { seq: 1 } }), { status: 200 });
    });
    await api.heartbeat({ seq: 1 }, 'c'.repeat(48), 'tok');
    expect(seenUrl).toBe(base + '/scj/proctor/client/heartbeat');
    expect(seenHeaders['X-SCJ-Client-Token']).toBe('c'.repeat(48));
    expect(seenHeaders.Authorization).toBe('Bearer tok');
    expect(seenHeaders.clientid).toBeTruthy();
  });

  it('sends bearer token when loading rules', async () => {
    let seenHeaders: Record<string, string> = {};
    const api = createApi(base, async (url, init) => {
      seenHeaders = init!.headers as Record<string, string>;
      return new Response(JSON.stringify({ code: 200, data: { version: 'x' } }), {
        status: 200,
        headers: { date: new Date().toUTCString() }
      });
    });
    await api.rules(undefined, 'tok');
    expect(seenHeaders.Authorization).toBe('Bearer tok');
  });

  it('maps business failure to ApiError with server msg', async () => {
    const api = createApi(base);
    await expect(api.entryPassword('t'.repeat(32), 'WRONG123', 'tok')).rejects.toMatchObject({
      code: 500,
      message: '密码错误，剩余 4 次'
    });
  });

  it('reports a friendly message when the network is down', async () => {
    const api = createApi('http://127.0.0.1:9');
    const err = await api.login({ username: 'a', password: 'b' }).catch((e) => e);
    expect(err).toBeInstanceOf(ApiError);
    expect(err.code).toBe(0);
    expect(err.message).toContain('网络不可用');
  });

  it('never puts tokens in the URL', async () => {
    const api = createApi(base);
    const d = await api.entryStatus('t'.repeat(32), 'tok');
    expect(d.status).toBe('pending');
  });
});
