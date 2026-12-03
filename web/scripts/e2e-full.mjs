#!/usr/bin/env node
// `npm run e2e:full [-- playwright args]`: start emulators, run Playwright (which starts the Vite dev server), stop everything.
//   EMU_PORT_BASE=9300 DEV_PORT=5300 npm run e2e:full -- e2e/reader.spec.ts
// `npm run test:emu` reuses this with `--vitest`: runs the Firestore emulator integration tests instead.
import { spawn } from 'node:child_process';
import { startEmulators } from './emulators.mjs';

const args = process.argv.slice(2);
const vitest = args[0] === '--vitest';
const rest = vitest ? args.slice(1) : args;

const emu = await startEmulators();
const { ports } = emu;
console.log(`[e2e-full] emulators up: auth ${ports.auth}, firestore ${ports.firestore}; dev server port ${ports.dev}`);

const env = {
  ...process.env,
  VITE_USE_EMULATORS: 'true',
  VITE_AUTH_EMULATOR_PORT: String(ports.auth),
  VITE_FIRESTORE_EMULATOR_PORT: String(ports.firestore),
  EMU_PORT_BASE: process.env.EMU_PORT_BASE ?? '',
  DEV_PORT: String(ports.dev),
};
if (!process.env.EMU_PORT_BASE) delete env.EMU_PORT_BASE;

const cmd = vitest
  ? ['npx', ['vitest', 'run', '--mode', 'development', '--config', 'vitest.emulator.config.ts', ...rest]]
  : ['npx', ['playwright', 'test', '--trace', 'off', ...rest]];
const child = spawn(cmd[0], cmd[1], { stdio: 'inherit', env, detached: true });

let code = 1;
const killChild = () => {
  try {
    process.kill(-child.pid, 'SIGTERM');
  } catch {
    /* gone */
  }
};
for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, killChild);
code = await new Promise((resolve) => child.on('exit', (c) => resolve(c ?? 1)));
killChild(); // dev server started by Playwright lives in the same group
await emu.stop();
process.exit(code);
