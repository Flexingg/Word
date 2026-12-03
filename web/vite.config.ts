import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';
import { resolvePorts } from './scripts/ports.mjs';

// Ports are shared with the emulator scripts and Playwright: see scripts/ports.mjs.
const ports = resolvePorts();

export default defineConfig({
  plugins: [react()],
  server: { port: ports.dev, strictPort: true, host: '127.0.0.1' },
  preview: { port: 4174, host: '127.0.0.1' },
  define: {
    // Resolved once here so `EMU_PORT_BASE=9300 npm run dev` is enough; explicit VITE_*_EMULATOR_PORT still wins.
    __AUTH_EMULATOR_PORT__: JSON.stringify(ports.auth),
    __FIRESTORE_EMULATOR_PORT__: JSON.stringify(ports.firestore),
  },
  build: {
    rollupOptions: {
      output: {
        // Long-lived vendor chunks: app code changes without invalidating Firebase/React downloads.
        manualChunks: {
          firebase: ['firebase/app', 'firebase/auth', 'firebase/firestore'],
          react: ['react', 'react-dom', 'react-router'],
        },
      },
    },
  },
  test: { include: ['src/**/*.test.{ts,tsx}'], exclude: ['src/**/*.emulator.test.ts', 'node_modules/**', 'e2e/**'] },
});
