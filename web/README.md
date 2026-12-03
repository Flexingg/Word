# Word web

React 19 + Vite + TypeScript PWA for Word, by Cor925. Google sign-in (Firebase Auth) and per-user data in
Firestore under `users/{uid}/apps/word/...`. The foundation provides the app shell (Living Flow glass nav, light/dark/AMOLED
themes), the static Bible content pipeline, a generic synced data layer over Firestore, shared stores (player, reading
position, sheets, toasts) and emulator/e2e tooling; features are built on top of it.

```
src/auth/        AuthProvider + useAuth (popup, redirect fallback, getRedirectResult, sign out)
src/app/         app shell: routes.tsx (the single wiring file), Shell (header, glass nav island / side rail), slots, theme
src/ui/          shared primitives (Button, Sheet, Card, Chip, Segmented, Toast, Icon, ...)
src/styles/      tokens.css (light / dark / AMOLED from the Android palette), base.css
src/data/        synced Firestore collections (schema, codecs, hooks), settings, notes
src/lib/         bible (verse ids, books, references), content (static Bible files), stores (player, position, sheets, toasts)
src/features/    one lazy-loaded route module per feature: today reader audio notes plans prayer progress search settings
src/screens/     SignInScreen
src/firebase.ts  SDK init from VITE_FIREBASE_*; connects emulators when VITE_USE_EMULATORS=true
scripts/         emulators.mjs, e2e-full.mjs, ports.mjs, ensure-content.mjs
```

**Feature agents: read [AGENTS.md](./AGENTS.md).**

## Run locally

Requires Node 20+ and JDK 21 (for the emulators). Rules come from the platform repo (`~/Desktop/cor925/firestore.rules`).

```sh
cd web
npm install
npm run content        # builds public/content from tools/pipeline/out/bible.db (gitignored output)
npm run emulators      # auth 9099, firestore 8180 (EMU_PORT_BASE=9300 for other ports)
npm run dev            # http://127.0.0.1:5174 (DEV_PORT=5300 for another port)
```

`.env.development` (committed) points at the `demo-cor925` project and sets `VITE_USE_EMULATORS=true`. In the
emulator sign-in popup choose "Add new account", enter any email/name and click "Sign in with Google.com".

## Scripts

| script | what |
| --- | --- |
| `npm run dev` / `build` / `preview` | Vite dev server, production build (`content` runs first when missing, then `tsc -b && vite build`), preview |
| `npm run content` | export the Bible, lexicon, cross references, plans, audio manifest/timings and `search.db` to `public/content` |
| `npm run typecheck` | `tsc -b` (strict) |
| `npm test` | vitest unit tests |
| `npm run test:emu` | Firestore/Auth emulator integration tests (starts and stops the emulators) |
| `npm run emulators` | auth + firestore emulators with the real rules |
| `npm run e2e` | Playwright against already running emulators; starts the dev server |
| `npm run e2e:full` | starts emulators, runs Playwright, stops everything |
| `npm run deploy` | `firebase deploy --only hosting:word` |

Run several agents/terminals side by side with distinct ports: `EMU_PORT_BASE=9300 DEV_PORT=5300 npm run e2e:full`.

### Content

`npm run content` runs `../tools/pipeline/export_web.py` (stdlib only). Output in `public/content/` (not committed; ~3.9k files,
37 MB, `search.db` ~12 MB): `meta.json` (version hash for cache busting), `books.json`, `chapters/{book}/{chapter}.json`,
`xrefs/...`, `lexicon/{H|G}/{lo}-{hi}.json`, `strongs/{H|G}/{lo}-{hi}.json` (occurrences, delta encoded), `plans/`,
`audio/manifest.json` + `audio/timings/{book}/{chapter}.json`, and `search.db` (SQLite fts5 for sqlite-wasm). It also refreshes
the bundled `src/lib/bible/books.json` (commit that when it changes). Firebase Hosting serves `/content/**` immutable except
`meta.json` (no-cache); clients append `?v=<version>`.

### e2e browser

`@playwright/test` is pinned to 1.58.2, whose Chromium is 145. `playwright.config.ts` uses an existing Chrome for
Testing at `~/.hermes/tools/chromium-1208/chrome-linux64/chrome` if present, or `CHROME_PATH`; otherwise run
`npx playwright install chromium` once.

## Environment variables

See `.env.example`: `VITE_FIREBASE_API_KEY`, `_AUTH_DOMAIN`, `_PROJECT_ID`, `_STORAGE_BUCKET`,
`_MESSAGING_SENDER_ID`, `_APP_ID`, and `VITE_USE_EMULATORS`. Dev/test ports: `EMU_PORT_BASE`, `DEV_PORT`
(or `VITE_AUTH_EMULATOR_PORT` / `VITE_FIRESTORE_EMULATOR_PORT`).

## Going live

1. Put the real web-app config in `.env.production` (not committed by default; the values are public identifiers, so
   committing them is fine if you prefer). **`VITE_FIREBASE_AUTH_DOMAIN` should be `word.cor925.com`** (served by Firebase
   Hosting). That makes the redirect sign-in handler first-party, so it works on mobile browsers that block
   third-party cookies and storage partitioning.
2. In Firebase console, Authentication > Settings > Authorized domains: add `word.cor925.com` (and the
   `*.web.app` / `*.firebaseapp.com` site domains if you want them). Enable the Google provider.
3. In Google Cloud OAuth client (Web), add `https://word.cor925.com/__/auth/handler` as an authorized redirect URI.
4. Map the hosting site: `firebase target:apply hosting word <site-id>` (this writes `.firebaserc`), and connect
   the custom domain `word.cor925.com` to that site.
5. `npm run build && npm run deploy`. Rules and indexes are deployed from the `cor925` repo, not from here.

## Notes

- The notes list orders by `updated` and filters tombstones (`deleted: true`) client side, so it needs no composite
  index. If the list grows large, switch to `where('deleted','==',false)` + `orderBy('updated','desc')`, which needs a
  composite index on `users/{uid}/apps/word/notes` (collection) `deleted ASC, updated DESC`.
- Deleting a note only sets `deleted: true` and bumps `updated`; documents are never hard deleted by the UI.
- No service worker yet (manifest only).
