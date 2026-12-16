import { describe, expect, it } from 'vitest';
import { collectSnapshot } from './index';

describe('collectSnapshot', () => {
  it('merges probe outputs', async () => {
    const run = async (name: string) => {
      if (name === 'processes') return '[{"Name":"a.exe","ProcessId":1,"ParentProcessId":0}]';
      if (name === 'session')
        return '{"fullscreen":true,"monitorCount":1,"foregroundCategory":"exam","remoteSession":false}';
      if (name === 'system') return '{"osVersion":"Windows 11","model":"XPS"}';
      throw new Error('unexpected probe ' + name);
    };
    const s = await collectSnapshot({ run: run as never });
    expect(s.procs).toHaveLength(1);
    expect(s.fullscreen).toBe(true);
    expect(s.foregroundCategory).toBe('exam');
    expect(s.osVersion).toBe('Windows 11');
    expect(s.vmSuspect).toBe(false);
    expect(typeof s.takenAt).toBe('number');
  });

  it('degrades to safe defaults when a probe throws', async () => {
    const s = await collectSnapshot({
      run: async () => {
        throw new Error('timeout');
      }
    });
    expect(s.procs).toEqual([]);
    expect(s.fullscreen).toBe(false);
    expect(s.monitorCount).toBe(1);
    expect(s.osVersion).toBe('unknown');
    expect(s.vmSuspect).toBe(false);
  });
});
