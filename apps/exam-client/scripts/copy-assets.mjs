import { copyFileSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = dirname(dirname(fileURLToPath(import.meta.url)));
const out = join(root, 'dist', 'main');
mkdirSync(out, { recursive: true });
for (const f of ['preload.cjs', 'preload-overlay.cjs', 'preload-workspace.cjs']) {
  copyFileSync(join(root, 'main', f), join(out, f));
}
// 探针脚本按 dist/probes/ps 的相对路径加载；漏拷会让所有探针静默失败、自检恒为 unknown。
// 这里逐个读写而不是 cpSync：本机实测 cpSync 拷贝 .ps1 时 Node 进程被直接终止（exit 127）。
const psOut = join(root, 'dist', 'probes', 'ps');
mkdirSync(psOut, { recursive: true });
const psFiles = readdirSync(join(root, 'probes', 'ps')).filter((f) => f.endsWith('.ps1'));
for (const f of psFiles) {
  writeFileSync(join(psOut, f), readFileSync(join(root, 'probes', 'ps', f)));
}
if (psFiles.length === 0) {
  throw new Error('probes/ps 未拷贝进 dist，客户端自检会全部失败');
}
console.log('probe scripts copied:', psFiles.join(', '));
