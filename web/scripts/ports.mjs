// Single source of truth for the emulator / dev-server ports (used by emulators.mjs, vite.config.ts,
// playwright.config.ts and e2e/helpers.ts).
//
//   EMU_PORT_BASE unset -> auth 9099, firestore 8180 (the defaults the app has always used)
//   EMU_PORT_BASE=9300  -> auth 9300, firestore 9301, hub 9302, logging 9303, firestore websocket 9304
//   DEV_PORT            -> Vite dev server port (default 5174)
//
// Never use 8080 (reserved on this machine).

/** @param {Record<string, string | undefined>} env */
export function resolvePorts(env = process.env) {
  const base = env.EMU_PORT_BASE ? Number(env.EMU_PORT_BASE) : null;
  if (base !== null && (!Number.isInteger(base) || base < 1024 || base > 65000)) {
    throw new Error(`EMU_PORT_BASE must be an integer between 1024 and 65000, got ${env.EMU_PORT_BASE}`);
  }
  const auth = Number(env.VITE_AUTH_EMULATOR_PORT) || (base ?? 9099);
  const firestore = Number(env.VITE_FIRESTORE_EMULATOR_PORT) || (base !== null ? base + 1 : 8180);
  return {
    auth,
    firestore,
    hub: base !== null ? base + 2 : 4400,
    logging: base !== null ? base + 3 : 4500,
    websocket: base !== null ? base + 4 : 9150,
    dev: Number(env.DEV_PORT) || 5174,
    projectId: env.EMU_PROJECT || 'demo-cor925',
  };
}
