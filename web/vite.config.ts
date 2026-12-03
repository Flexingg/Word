import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

export default defineConfig({
  plugins: [react()],
  server: { port: 5174, strictPort: true, host: '127.0.0.1' },
  preview: { port: 4174, host: '127.0.0.1' },
  test: { include: ['src/**/*.test.ts'] },
});
