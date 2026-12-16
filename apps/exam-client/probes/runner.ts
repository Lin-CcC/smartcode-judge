import { execFile } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));

export type ProbeName = 'processes' | 'session' | 'system';

/** Runs a fixed, checked-in PowerShell script. Never interpolates input into the command line. */
export function runScript(name: ProbeName, timeoutMs = 3000): Promise<string> {
  const script = join(here, 'ps', `${name}.ps1`);
  return new Promise((resolve, reject) => {
    execFile(
      'powershell.exe',
      ['-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', script],
      { timeout: timeoutMs, windowsHide: true, maxBuffer: 2 * 1024 * 1024 },
      (err, stdout) => (err ? reject(err) : resolve(stdout))
    );
  });
}
