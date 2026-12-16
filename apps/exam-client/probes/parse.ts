import type { ProcLike } from '../core/rules.js';

const VM_HINTS = ['virtualbox', 'vmware', 'qemu', 'hyper-v', 'parallels', 'xen'];

export function parseProcessList(raw: string): ProcLike[] {
  if (!raw) return [];
  let data: unknown;
  try {
    data = JSON.parse(raw.replace(/^\uFEFF/, ''));
  } catch {
    return [];
  }
  const arr = Array.isArray(data) ? data : [data];
  const out: ProcLike[] = [];
  for (const item of arr) {
    if (!item || typeof item !== 'object') continue;
    const v = item as Record<string, unknown>;
    if (typeof v.Name !== 'string' || typeof v.ProcessId !== 'number') continue;
    out.push({
      name: v.Name,
      pid: v.ProcessId,
      parentPid: typeof v.ParentProcessId === 'number' ? v.ParentProcessId : undefined
    });
  }
  return out;
}

export type SessionInfo = {
  fullscreen: boolean;
  monitorCount: number;
  foregroundCategory: 'exam' | 'other';
  remoteSession: boolean;
};

export function parseSessionInfo(raw: string): SessionInfo {
  const fallback: SessionInfo = {
    fullscreen: false,
    monitorCount: 1,
    foregroundCategory: 'other',
    remoteSession: false
  };
  if (!raw) return fallback;
  try {
    const v = JSON.parse(raw.replace(/^\uFEFF/, '')) as Record<string, unknown>;
    return {
      fullscreen: v.fullscreen === true,
      monitorCount:
        typeof v.monitorCount === 'number' && v.monitorCount > 0 ? Math.floor(v.monitorCount) : 1,
      foregroundCategory: v.foregroundCategory === 'exam' ? 'exam' : 'other',
      remoteSession: v.remoteSession === true
    };
  } catch {
    return fallback;
  }
}

export type SystemInfo = { osVersion: string; vmSuspect: boolean; model: string };

export function parseSystemInfo(raw: string): SystemInfo {
  if (!raw) return { osVersion: 'unknown', vmSuspect: false, model: 'unknown' };
  try {
    const v = JSON.parse(raw.replace(/^\uFEFF/, '')) as Record<string, unknown>;
    const model = typeof v.model === 'string' ? v.model.slice(0, 80) : 'unknown';
    const osVersion = typeof v.osVersion === 'string' ? v.osVersion.slice(0, 80) : 'unknown';
    const lower = model.toLowerCase();
    return { osVersion, model, vmSuspect: VM_HINTS.some((h) => lower.includes(h)) };
  } catch {
    return { osVersion: 'unknown', vmSuspect: false, model: 'unknown' };
  }
}
