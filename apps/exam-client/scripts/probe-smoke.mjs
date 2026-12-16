import { existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const root = dirname(dirname(fileURLToPath(import.meta.url)));
const entry = join(root, 'dist', 'probes', 'index.js');
if (!existsSync(entry)) {
  console.error('先运行 npm run build:main 生成 dist/probes/index.js');
  process.exit(2);
}

const { collectSnapshot } = await import(new URL('../dist/probes/index.js', import.meta.url).href);
const s = await collectSnapshot();
const view = {
  ok: s.procs.length > 0 && s.monitorCount >= 1,
  processCount: s.procs.length,
  fullscreen: s.fullscreen,
  monitorCount: s.monitorCount,
  foregroundCategory: s.foregroundCategory,
  remoteSession: s.remoteSession,
  vmSuspect: s.vmSuspect,
  osVersion: s.osVersion
};
console.log(JSON.stringify(view, null, 2));
if (!view.ok) process.exit(1);
