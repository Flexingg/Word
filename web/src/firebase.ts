import { initializeApp } from 'firebase/app';
import { connectAuthEmulator, getAuth } from 'firebase/auth';
import {
  connectFirestoreEmulator,
  initializeFirestore,
  memoryLocalCache,
  persistentLocalCache,
  persistentMultipleTabManager,
} from 'firebase/firestore';

const env = import.meta.env;

export const useEmulators = env.VITE_USE_EMULATORS === 'true';

export const app = initializeApp({
  apiKey: env.VITE_FIREBASE_API_KEY,
  authDomain: env.VITE_FIREBASE_AUTH_DOMAIN,
  projectId: env.VITE_FIREBASE_PROJECT_ID,
  storageBucket: env.VITE_FIREBASE_STORAGE_BUCKET,
  messagingSenderId: env.VITE_FIREBASE_MESSAGING_SENDER_ID,
  appId: env.VITE_FIREBASE_APP_ID,
});

export const auth = getAuth(app);

// Offline support: IndexedDB cache shared between tabs (memory cache where there is no IndexedDB, e.g. node tests).
export const db = initializeFirestore(app, {
  localCache:
    typeof indexedDB === 'undefined'
      ? memoryLocalCache()
      : persistentLocalCache({ tabManager: persistentMultipleTabManager() }),
});

if (useEmulators) {
  // Ports come from vite.config.ts (VITE_*_EMULATOR_PORT, else EMU_PORT_BASE, else the 9099 / 8180 defaults).
  connectAuthEmulator(auth, `http://127.0.0.1:${__AUTH_EMULATOR_PORT__}`, { disableWarnings: true });
  connectFirestoreEmulator(db, '127.0.0.1', __FIRESTORE_EMULATOR_PORT__);
}
