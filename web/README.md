# Word web

React 19 + Vite + TypeScript PWA for Word, by Cor925. Google sign-in (Firebase Auth) and per-user data in
Firestore under `users/{uid}/apps/word/...`. P1 milestone: sign-in, profile doc, and a Notes panel that proves the
Firestore round trip (live list, create, edit, tombstone delete, offline/pending indicator).

```
src/auth/        AuthProvider + useAuth (popup, redirect fallback, getRedirectResult, sign out)
src/data/        Firestore repos: profile.ts, notes.ts (typed converter), noteModel.ts (pure, unit tested)
src/screens/     SignInScreen, HomeScreen
src/components/  Header, NotesPanel, NoteForm, SyncBadge
src/firebase.ts  SDK init from VITE_FIREBASE_*; connects emulators when VITE_USE_EMULATORS=true
```

## Run locally

Requires Node 20+ and JDK 21 (for the emulators). Rules come from the platform repo (`cor925/firestore.rules`).

```sh
# 1. emulators (auth 9099, firestore 8180, UI 4000)
cd ../../cor925
npx -y firebase-tools@15 emulators:start --only auth,firestore --project demo-cor925

# 2. the app (http://127.0.0.1:5174)
cd ../Word/web
npm install
npm run dev
```

`.env.development` (committed) points at the `demo-cor925` project and sets `VITE_USE_EMULATORS=true`. In the
emulator sign-in popup choose "Add new account", enter any email/name and click "Sign in with Google.com".

## Scripts

| script | what |
| --- | --- |
| `npm run dev` / `build` / `preview` | Vite dev server, production build (`tsc -b && vite build`), preview |
| `npm run typecheck` | `tsc -b` (strict) |
| `npm test` | vitest unit tests |
| `npm run e2e` | Playwright against the running emulators and the dev server (starts `npm run dev` if needed) |
| `npm run deploy` | `firebase deploy --only hosting:word` |

### e2e browser

`@playwright/test` is pinned to 1.58.2, whose Chromium is 145. `playwright.config.ts` uses an existing Chrome for
Testing at `~/.hermes/tools/chromium-1208/chrome-linux64/chrome` if present, or `CHROME_PATH`; otherwise run
`npx playwright install chromium` once.

## Environment variables

See `.env.example`: `VITE_FIREBASE_API_KEY`, `_AUTH_DOMAIN`, `_PROJECT_ID`, `_STORAGE_BUCKET`,
`_MESSAGING_SENDER_ID`, `_APP_ID`, and `VITE_USE_EMULATORS`.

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
