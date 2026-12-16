import type { ProcLike } from '../core/rules.js';
import { parseProcessList, parseSessionInfo, parseSystemInfo } from './parse.js';
import { runScript, type ProbeName } from './runner.js';

export type ProbeSnapshot = {
  procs: ProcLike[];
  fullscreen: boolean;
  monitorCount: number;
  foregroundCategory: 'exam' | 'other';
  remoteSession: boolean;
  osVersion: string;
  vmSuspect: boolean;
  takenAt: number;
};

/** Collects all probes in parallel; a failing probe degrades to safe defaults instead of throwing. */
export async function collectSnapshot(deps: { run?: typeof runScript } = {}): Promise<ProbeSnapshot> {
  const run = deps.run ?? runScript;
  const safe = async (name: ProbeName) => {
    try {
      return await run(name);
    } catch {
      return '';
    }
  };
  const [p, s, y] = await Promise.all([safe('processes'), safe('session'), safe('system')]);
  const session = parseSessionInfo(s);
  const system = parseSystemInfo(y);
  return {
    procs: parseProcessList(p),
    ...session,
    osVersion: system.osVersion,
    vmSuspect: system.vmSuspect,
    takenAt: Date.now()
  };
}
