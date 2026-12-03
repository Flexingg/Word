// `prebuild` hook: build the static Bible content when web/public/content is missing.
import { existsSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const web = join(dirname(fileURLToPath(import.meta.url)), '..');
if (existsSync(join(web, 'public/content/meta.json'))) process.exit(0);
console.log('[content] web/public/content is missing; running tools/pipeline/export_web.py');
const r = spawnSync('python3', [join(web, '../tools/pipeline/export_web.py')], { stdio: 'inherit' });
process.exit(r.status ?? 1);
