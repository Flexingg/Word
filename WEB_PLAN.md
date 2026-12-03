# Word Web + Cor925 Platform — Game Plan

**Company:** Cor925 ("Everyone who competes in the games goes into strict training…" — 1 Corinthians 9:25).
**App roadmap:** Word (Bible + prayer) → Gauntlet (fitness/health) → Nibl (nutrition) → Centsible (finances).
**Goal of this plan:** ship Word on the web at `word.cor925.com` with Google sign-in and Firestore sync. Sync the existing native Android app through the same account, then publish it on Google Play under the Cor925 developer account.

---

## 1. Architecture decisions (recommended)

| Concern | Recommendation | Why |
|---|---|---|
| Firebase layout | **One Firebase project `cor925`** shared by every app | Firebase Auth is per project, so a single project gives one Cor925 account across Word, Gauntlet, Nibl and Centsible. Each app registers as its own web/Android app inside it. |
| Domains | `cor925.com` (landing, privacy, account deletion), `word.cor925.com`, later `gauntlet.` / `nibl.` / `centsible.` | Firebase Hosting supports several sites per project, each with its own custom domain. |
| Platform repo | New repo **`Flexingg/cor925`** holding `firestore.rules`, `firestore.indexes.json`, `firebase.json` (multi-site hosting), the landing site, the privacy policy and the delete-account page | A project has a single rules file. It shouldn't live inside any one app's repo. |
| Web stack | **React 19 + Vite + TypeScript PWA**, same as Gauntlet (`apps/web`) | One stack across Cor925. A shared UI/auth package (`@cor925/ui`, `@cor925/firebase`) can come later. |
| Where web code lives | `Word/web/` in this repo | Shares `tools/pipeline` output and plan JSON with Android. |
| Android | Keep it native (Kotlin/Compose). Add Firebase Auth + Firestore sync. | Don't throw away 38k lines. Room stays the local source of truth and a sync worker mirrors it to Firestore. |
| Bible content | **Not in Firestore.** Static files on Hosting/R2: per-chapter JSON (tokens, headings, footnotes, cross-refs) + lexicon JSON, exported from the existing `bible.db`. Search loads `bible.db` lazily with sqlite-wasm (OPFS cache). | Content is read-only and large (39 MB). Firestore reads cost money; static files are free and cache well. |
| User data | Firestore under `users/{uid}/apps/word/...` with offline persistence (IndexedDB on web) | Per-user isolation is a one-line rule. Each app gets its own namespace under the same user. |

### Firestore data model
```
users/{uid}                              displayName, photoURL, createdAt, apps: {word: true, ...}
users/{uid}/apps/word                    settings (goal, theme, typography, reminders)
users/{uid}/apps/word/notes/{uuid}       kind, title, bodyMd, anchorStart, anchorEnd, tags[], created, updated, deleted
users/{uid}/apps/word/highlights/{uuid}  verseStart, verseEnd, color, updated, deleted
users/{uid}/apps/word/bookmarks/{uuid}
users/{uid}/apps/word/sessions/{uuid}    start, end, kind(read|listen), verseStart, verseEnd   ← stats source of truth
users/{uid}/apps/word/chapterProgress/{chapterId}
users/{uid}/apps/word/plans/{planId}     subscription + progress map + overrides
users/{uid}/apps/word/customPlans/{id}
users/{uid}/apps/word/prayers/{uuid}     (people, groups, requests, answered)
users/{uid}/apps/word/milestones/{id}
```
Rules: `allow read, write: if request.auth.uid == uid;` plus field validation, tested with the Firestore emulator.
Sync semantics: every doc has `updated` (server timestamp) and `deleted` (tombstone). Conflicts resolve last-write-wins per document.

### Android sync changes needed
- Rows need **stable UUIDs** (several tables use auto-increment ids today) and `updated`/`deleted` columns. This is a Room migration.
- `SyncWorker`: push rows that changed locally since the last sync, and pull changed remote docs with a snapshot listener while the app is open.
- Google sign-in uses **Credential Manager + Firebase Auth**. Register the debug, upload and **Play App Signing** SHA-1/SHA-256 keys in Firebase.
- Markdown vault sync keeps working. It's a local export and independent of the cloud.

---

## 2. Phases

| # | Milestone | Done when | Who |
|---|---|---|---|
| **P0** | **Cor925 platform** | Firebase project `cor925` exists (Blaze plan with a budget alert); Google provider enabled; Firestore in `nam5`; `cor925` repo with rules + emulator tests; `cor925.com` + `word.cor925.com` on Hosting; OAuth consent screen branded Cor925 with the logo; privacy policy + `/delete-account` pages live | **You:** create the project in the console, verify domain DNS, configure the OAuth consent screen. **Me:** everything in the repo plus CLI deploys. |
| **P1** | **Web skeleton + Google login** ← first target | `word.cor925.com` loads a React PWA; "Sign in with Google" works (popup on desktop, redirect on mobile); a `users/{uid}` doc is created; a test note round-trips to Firestore and shows up in a second browser | Me |
| **P2** | Content on web | `tools/pipeline/export_web.py` → chapter JSON + lexicon; reader with continuous scroll, typography, book picker, word-tap lexicon | Me |
| **P3** | User data on web | Highlights, bookmarks, notes (Markdown editor + ref auto-link), sessions/streaks/goal ring, plans, prayer. Stats logic ported to TS and **checked against shared JSON fixtures** so Android and web compute identical streaks. | Me (parallel agents per feature) |
| **P4** | Android ↔ Firestore | Room migration, sign-in screen, SyncWorker; a note made on the phone appears on the web and vice versa | Me; you test on a real phone |
| **P5** | Web parity extras | Audio player (R2 Opus with MP3 fallback for older Safari), search (sqlite-wasm FTS), Today screen, Year in Review, installable PWA | Me |
| **P6** | **Play Store** | Signed AAB, internal → closed → production track; store listing; Data safety form; content rating | Both (see §3) |

P0 + P1 are the "Firestore Google login working" milestone. P2/P3 and P4 can run in parallel once the data model is frozen.

---

## 3. Play Store checklist (Cor925 developer account)

- **Account type matters.**
  - *Organization* account: needs a legal entity (e.g. Cor925 LLC) and a free **D-U-N-S number** (takes days to weeks). Shows "Cor925" as the developer. **No 12-tester rule.**
  - *Personal* account: faster to open, but new personal accounts must run a **closed test with ≥12 testers for 14 consecutive days** before production. It also shows your legal name.
  - Every Cor925 app (Word, Gauntlet, Nibl, Centsible) goes under this one account, so choose now.
- **Package name is permanent once published.** Current id is `app.word.bible`. For the brand, consider `com.cor925.word` (then `com.cor925.gauntlet`, …). Switching means existing sideloaded installs must reinstall once.
- Play App Signing: enroll, then add its SHA-1 to Firebase or Google sign-in will fail in production builds.
- Required URLs: privacy policy (`cor925.com/privacy`) and **account deletion** (`cor925.com/delete-account`, plus an in-app delete option). Account deletion is mandatory for apps with sign-in.
- Data safety: declares email, name and user content (notes, prayers, reading activity) stored in Firebase, encrypted in transit, deletable on request, no ads, no sharing.
- Listing assets: 512 px icon, 1024×500 feature graphic, phone screenshots, short and full description, IARC rating questionnaire.
- Target SDK 36 (already set). R8 enabled. AAB, not APK.

---

## 4. Decisions (confirmed 2026-12-03)
1. **Android flavors:** `play` (Firebase Auth + Firestore sync, Play Store) and `foss` (local-only, no Play Services, F-Droid/sideload). Firebase code lives behind a `SyncBackend` interface with a no-op implementation in `foss`.
2. **Play account:** *Personal*. Every new app needs a closed test with ≥12 testers for 14 days, so line up ~15 testers (church, friends, family) early. Use the same tester group for every Cor925 app.
3. **Package id:** `com.cor925.word` (family: `com.cor925.gauntlet`, `.nibl`, `.centsible`). Applies to both flavors. Sideload users reinstall once.
4. **Domain:** `cor925.com` is registered, with DNS on Cloudflare. Firebase Hosting records must be **DNS-only (grey cloud)** so Google can issue the certificate.

## 5. Your to-do to unblock P0/P1
1. console.firebase.google.com → Add project → `cor925` (Analytics off). Upgrade to Blaze and set a $5 budget alert.
2. Build → Authentication → Get started → enable **Google** (support email = the Cor925 address).
3. Build → Firestore → Create database → `nam5`, production mode.
4. Tell me the project ID. I'll run `firebase login` here (it opens your browser) and do the rest from the CLI and repo.
5. When Hosting asks, add its TXT/A records for `cor925.com` and `word.cor925.com` in Cloudflare (grey cloud).
