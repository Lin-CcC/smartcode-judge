import { describe, expect, it } from 'vitest';
import { parseProcessList, parseSessionInfo, parseSystemInfo } from './parse';

describe('parseProcessList', () => {
  it('reads CIM JSON and strips non-whitelisted fields', () => {
    const raw = '\uFEFF[{"Name":"WeChat.exe","ProcessId":900,"ParentProcessId":1,"CommandLine":"--secret"}]';
    expect(parseProcessList(raw)).toEqual([{ name: 'WeChat.exe', pid: 900, parentPid: 1 }]);
  });

  it('tolerates a single object and empty output', () => {
    expect(parseProcessList('{"Name":"a.exe","ProcessId":2,"ParentProcessId":0}')).toHaveLength(1);
    expect(parseProcessList('')).toEqual([]);
    expect(parseProcessList('not json')).toEqual([]);
  });

  it('drops entries without a numeric pid', () => {
    expect(parseProcessList('[{"Name":"a.exe"},{"Name":"b.exe","ProcessId":3}]')).toEqual([
      { name: 'b.exe', pid: 3, parentPid: undefined }
    ]);
  });
});

describe('parseSessionInfo', () => {
  it('parses fullscreen/monitor/remote booleans', () => {
    expect(
      parseSessionInfo('{"fullscreen":true,"monitorCount":2,"foregroundCategory":"exam","remoteSession":false}')
    ).toEqual({ fullscreen: true, monitorCount: 2, foregroundCategory: 'exam', remoteSession: false });
  });

  it('falls back safely on garbage', () => {
    expect(parseSessionInfo('not json')).toEqual({
      fullscreen: false,
      monitorCount: 1,
      foregroundCategory: 'other',
      remoteSession: false
    });
    expect(parseSessionInfo('{"monitorCount":0}').monitorCount).toBe(1);
  });
});

describe('parseSystemInfo', () => {
  it('marks vm vendors', () => {
    expect(parseSystemInfo('{"osVersion":"Windows 11 23H2","model":"VirtualBox"}').vmSuspect).toBe(true);
    expect(parseSystemInfo('{"osVersion":"Windows 11 23H2","model":"XPS 15"}').vmSuspect).toBe(false);
  });

  it('never leaks arbitrary fields', () => {
    const info = parseSystemInfo('{"osVersion":"Windows 11","model":"XPS","serial":"XYZ"}');
    expect(Object.keys(info).sort()).toEqual(['model', 'osVersion', 'vmSuspect']);
  });
});
