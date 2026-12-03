import { existsSync } from 'node:fs';
import { homedir } from 'node:os';
import { defineConfig } from '@playwright/test';
import { resolvePorts } from './scripts/ports.mjs';

// Run several agents side by side with distinct ports:
//   EMU_PORT_BASE=9300 DEV_PORT=5300 npm run e2e:full        (starts emulators itself)
//   EMU_PORT_BASE=9300 DEV_PORT=5300 npm run e2e              (emulators already running on those ports)
const ports = resolvePorts();

// Use an already-installed Chrome for Testing (145 = Playwright 1.58's Chromium) when present so
// no browser download is needed. Override with CHROME_PATH; otherwise Playwright's own Chromium is used.
const local = `${homedir()}/.hermes/tools/chromium-1208/chrome-linux64/chrome`;
const executablePath = process.env.CHROME_PATH ?? (existsSync(local) ? local : undefined);

export const BASE_URL = `http://127.0.0.1:${ports.dev}`;

export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  expect: { timeout: 10_000 },
  fullyParallel: false,
  workers: 1,
  reporter: 'list',
  use: {
    baseURL: BASE_URL,
    trace: 'off',
    launchOptions: { executablePath, args: ['--no-sandbox'] },
  },
  webServer: {
    command: 'npm run dev',
    url: BASE_URL,
    // Reuse only the default dev server; a custom DEV_PORT must be free so we never test someone else's app.
    reuseExistingServer: !process.env.DEV_PORT,
    timeout: 60_000,
    env: {
      VITE_USE_EMULATORS: 'true',
      VITE_AUTH_EMULATOR_PORT: String(ports.auth),
      VITE_FIRESTORE_EMULATOR_PORT: String(ports.firestore),
      DEV_PORT: String(ports.dev),
    },
  },
});
