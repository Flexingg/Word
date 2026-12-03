#!/usr/bin/env node
// Starts the Firebase Auth + Firestore emulators with the real rules from the cor925 platform repo.
//
//   node scripts/emulators.mjs                     # foreground, ports from EMU_PORT_BASE (default auth 9099, firestore 8180)
//   EMU_PORT_BASE=9300 node scripts/emulators.mjs  # auth 9300, firestore 9301 (+ hub/logging/websocket 9302-9304)
//
// Also importable: `const emu = await startEmulators(); ...; await emu.stop();` (used by e2e-full.mjs).
// Env: FIRESTORE_RULES (default ~/Desktop/cor925/firestore.rules), FIREBASE_BIN (default ~/.local/bin/firebase), EMU_PROJECT.
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { homedir, tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { resolvePorts } from './ports.mjs';

const DEFAULT_RULES = join(homedir(), 'Desktop/cor925/firestore.rules');

function firebaseBin() {
  if (process.env.FIREBASE_BIN) return process.env.FIREBASE_BIN;
  const local = join(homedir(), '.local/bin/firebase');
  return existsSync(local) ? local : 'firebase';
}

async function waitFor(url, label, timeoutMs = 90_000) {
  const t0 = Date.now();
  for (;;) {
    try {
      const res = await fetch(url);
      if (res.status < 500) return;
    } catch {
      /* not up yet */
    }
    if (Date.now() - t0 > timeoutMs) throw new Error(`Timed out waiting for the ${label} emulator at ${url}`);
    await new Promise((r) => setTimeout(r, 300));
  }
}

async function portFree(port) {
  try {
    await fetch(`http://127.0.0.1:${port}/`, { signal: AbortSignal.timeout(800) });
    return false; // something answered
  } catch (e) {
    return Boolean(e && e.cause && e.cause.code === 'ECONNREFUSED');
  }
}

export async function startEmulators(env = process.env) {
  const ports = resolvePorts(env);
  const rules = env.FIRESTORE_RULES || DEFAULT_RULES;
  if (!existsSync(rules)) throw new Error(`Firestore rules not found at ${rules} (set FIRESTORE_RULES)`);
  for (const [name, port] of [['auth', ports.auth], ['firestore', ports.firestore]]) {
    if (!(await portFree(port))) {
      throw new Error(`Port ${port} (${name} emulator) is already in use. Pick another with EMU_PORT_BASE=<n>.`);
    }
  }
  const dir = join(tmpdir(), `word-emulators-${ports.auth}`);
  mkdirSync(dir, { recursive: true });
  const config = {
    firestore: { rules },
    emulators: {
      singleProjectMode: true,
      auth: { host: '127.0.0.1', port: ports.auth },
      firestore: { host: '127.0.0.1', port: ports.firestore, websocketPort: ports.websocket },
      hub: { host: '127.0.0.1', port: ports.hub },
      logging: { host: '127.0.0.1', port: ports.logging },
      ui: { enabled: false },
    },
  };
  writeFileSync(join(dir, 'firebase.json'), JSON.stringify(config, null, 2));

  const child = spawn(
    firebaseBin(),
    ['emulators:start', '--only', 'auth,firestore', '--project', ports.projectId, '--config', join(dir, 'firebase.json')],
    { cwd: dir, stdio: ['ignore', 'pipe', 'pipe'], detached: true, env: { ...process.env, FIREBASE_TOOLS_DISABLE_UPDATE_CHECK: 'true' } },
  );
  let log = '';
  child.stdout.on('data', (d) => (log += d));
  child.stderr.on('data', (d) => (log += d));
  let exited = false;
  child.on('exit', () => (exited = true));

  async function stop() {
    if (!exited) {
      try {
        process.kill(-child.pid, 'SIGTERM'); // the whole process group (firebase spawns java)
      } catch {
        /* already gone */
      }
      const t0 = Date.now();
      while (!exited && Date.now() - t0 < 10_000) await new Promise((r) => setTimeout(r, 100));
      if (!exited) {
        try {
          process.kill(-child.pid, 'SIGKILL');
        } catch {
          /* ignore */
        }
      }
    }
    rmSync(dir, { recursive: true, force: true });
  }

  try {
    await Promise.race([
      Promise.all([
        waitFor(`http://127.0.0.1:${ports.auth}/`, 'auth'),
        waitFor(`http://127.0.0.1:${ports.firestore}/`, 'firestore'),
      ]),
      new Promise((_, rej) => child.on('exit', (code) => rej(new Error(`firebase emulators exited early (code ${code}):\n${log}`)))),
    ]);
  } catch (e) {
    await stop();
    throw e;
  }
  return { ports, stop, log: () => log };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const emu = await startEmulators();
  console.log(`Emulators ready (project ${emu.ports.projectId}): auth ${emu.ports.auth}, firestore ${emu.ports.firestore}. Ctrl+C to stop.`);
  const bye = async () => {
    await emu.stop();
    process.exit(0);
  };
  process.on('SIGINT', bye);
  process.on('SIGTERM', bye);
  setInterval(() => {}, 1 << 30);
}
