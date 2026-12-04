# Cloud sync (Android <-> Firestore)

Word's Android app syncs with the same Firestore data as word.cor925.com (`users/{uid}/apps/word/...`, schema in
`web/src/data/schema.ts` + `codec.ts`). Room stays the source of truth; sync is a mirror.

## Flavors
| Flavor | What it has |
|---|---|
| `play` | Firebase Auth, Firestore, Sign in with Google (Credential Manager), ML Kit slide scanning. Google Play build. |
| `foss` | Local only. No `com.google.firebase`, `com.google.android.gms` or `com.google.mlkit` class in the APK (`tools/check-foss-clean.sh` checks it in CI). F-Droid / sideload. |

Application id `com.cor925.word` for both (namespace and packages stay `app.word`).

## Modules
- `core/sync` (flavor-neutral, no Google classes): `AccountManager` / `SyncBackend` interfaces with no-op objects,
  `RemoteStore` (the cloud side as an interface), `DocStore` (Room <-> Firestore doc mapping), `SyncEngine`
  (pull/push/conflicts), `SettingsSync`, `CloudSyncSession`, `SyncWorker`.
- `app/src/play`: `FirestoreRemoteStore`, `PlayAccountManager`, `PlaySyncBackend`, Hilt `PlayModule`, `MlKitSlideOcr`.
- `app/src/foss`: Hilt `FossSyncModule` binding the no-ops.
- `app/src/playDebug`: `DebugHook` (emulator sign-in for tests, never in release) and a cleartext network config for 10.0.2.2.
- `feature/settings`: Settings > Account (`AccountSection`).

## How changes are detected
Room v6 adds SQLite triggers on every synced table that record the document id in `sync_outbox` (with the change time).
They see hard deletes and `INSERT OR REPLACE` that the DAOs do all over the app, so no repository knows about sync.
Changes applied from the cloud set `sync_meta('applying')` inside their transaction and are not recorded.

## Parity fixtures
`cd web && npx vite-node scripts/gen-sync-fixtures.ts` writes `core/sync/src/test/resources/fixtures/*.json` with the
real web codec; `FixtureParityTest` decodes them into Room and re-encodes to identical maps.

## End-to-end with the Firebase emulators
1. `cd web && EMU_PORT_BASE=9600 npm run emulators` (auth 9600, firestore 9601, project `demo-cor925`, deployed rules).
2. Install the `playDebug` build on an emulator and opt in to the debug hook:
   ```
   adb shell run-as com.cor925.word mkdir -p files
   adb shell run-as com.cor925.word sh -c 'echo {\"host\":\"10.0.2.2\",\"authPort\":9600,\"firestorePort\":9601,\"projectId\":\"demo-cor925\",\"email\":\"e2e@example.test\",\"password\":\"e2e-pass-123\"} > files/debug-sync.json'
   ```
3. Launch the app; it signs in with the emulator account and syncs.
