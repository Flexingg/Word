/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_FIREBASE_API_KEY: string;
  readonly VITE_FIREBASE_AUTH_DOMAIN: string;
  readonly VITE_FIREBASE_PROJECT_ID: string;
  readonly VITE_FIREBASE_STORAGE_BUCKET: string;
  readonly VITE_FIREBASE_MESSAGING_SENDER_ID: string;
  readonly VITE_FIREBASE_APP_ID: string;
  readonly VITE_USE_EMULATORS?: string;
}
interface ImportMeta {
  readonly env: ImportMetaEnv;
}

/** Injected by vite.config.ts from scripts/ports.mjs (VITE_*_EMULATOR_PORT, else EMU_PORT_BASE, else 9099/8180). */
declare const __AUTH_EMULATOR_PORT__: number;
declare const __FIRESTORE_EMULATOR_PORT__: number;
