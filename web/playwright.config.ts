import { existsSync } from 'node:fs';
import { homedir } from 'node:os';
import { defineConfig } from '@playwright/test';

// Use an already-installed Chrome for Testing (145 = Playwright 1.58's Chromium) when present so
// no browser download is needed. Override with CHROME_PATH; otherwise Playwright's own Chromium is used.
const local = `${homedir()}/.hermes/tools/chromium-1208/chrome-linux64/chrome`;
const executablePath = process.env.CHROME_PATH ?? (existsSync(local) ? local : undefined);

export const BASE_URL = 'http://127.0.0.1:5174';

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
  // Emulators (auth 9099, firestore 8180) must already be running; see README.
  webServer: {
    command: 'npm run dev',
    url: BASE_URL,
    reuseExistingServer: true,
    timeout: 60_000,
  },
});
