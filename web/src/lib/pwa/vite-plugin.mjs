// Build-time service worker generation. After a production build, walks the output directory, hashes every file the
// app shell needs (everything except /content, which is runtime cached) and writes `sw.js` from `sw.template.js` with
// that list inlined. A new build therefore always yields a new cache name and a new service worker.
import { createHash } from 'node:crypto';
import { readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join, relative, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));

/** Files that must not be precached (runtime cached, or not part of the shell). */
const skip = (rel) => rel === 'sw.js' || rel.startsWith('content/') || rel.endsWith('.map') || rel.startsWith('.');

function walk(dir) {
  const out = [];
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) out.push(...walk(p));
    else out.push(p);
  }
  return out;
}

/** @returns {import('vite').Plugin} */
export function pwaPlugin() {
  let outDir = '';
  return {
    name: 'word-pwa',
    apply: 'build',
    configResolved(config) {
      outDir = resolve(config.root, config.build.outDir);
    },
    writeBundle() {
      const hash = createHash('sha256');
      const urls = [];
      for (const file of walk(outDir).sort()) {
        const rel = relative(outDir, file).split(sep).join('/');
        if (skip(rel)) continue;
        hash.update(rel).update(readFileSync(file));
        urls.push(rel === 'index.html' ? '/' : `/${rel}`);
      }
      // The SPA shell is served for every navigation, so index.html is cached under both '/' and '/index.html'.
      urls.push('/index.html');
      const version = hash.digest('hex').slice(0, 12);
      const template = readFileSync(join(here, 'sw.template.js'), 'utf8');
      const sw = template.replace('__VERSION__', version).replace('__PRECACHE__', JSON.stringify([...new Set(urls)], null, 1));
      writeFileSync(join(outDir, 'sw.js'), sw);
    },
  };
}
