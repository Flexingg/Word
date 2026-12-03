import { defineConfig } from 'vitest/config';
import { resolvePorts } from './scripts/ports.mjs';

// Integration tests against the running Firestore/Auth emulators: `npm run test:emu` (starts and stops them).
const ports = resolvePorts();

export default defineConfig({
  define: {
    __AUTH_EMULATOR_PORT__: JSON.stringify(ports.auth),
    __FIRESTORE_EMULATOR_PORT__: JSON.stringify(ports.firestore),
  },
  test: { include: ['src/**/*.emulator.test.ts'], testTimeout: 30_000, hookTimeout: 30_000, fileParallelism: false },
});
