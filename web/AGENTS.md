# Word web: guide for feature agents

You are building one feature area of the Word web app on top of a finished foundation: shell, design system, content
pipeline, synced data layer, shared stores and test tooling. **Stay inside your folders** (see Ownership); everything
shared is already wired so you never need to touch it. If you believe a shared file must change, do not change it:
describe the change (file, what, why) in your final report and work around it locally.

The reference for behaviour and look is the native Android app in `../` (Kotlin/Compose). When in doubt, copy what
Android does: `../PLAN.md` (feature plan), `../core/model` (reference parsing, habit/plan math), `../core/database`
(entities), `../core/designsystem` (look), `../feature/<name>` (screens).

## 1. Architecture in one page

```
src/
  main.tsx, App.tsx          providers + auth gate (signed out -> screens/SignInScreen, signed in -> app/AuthedApp)
  auth/AuthContext.tsx       Google sign-in (popup first, redirect fallback). DO NOT TOUCH. `useAuth()` -> { user, signOut }
  firebase.ts                SDK init, persistent offline cache, emulator wiring (ports from scripts/ports.mjs)
  app/                       SHARED SHELL: routes.tsx (the one wiring file), Shell.tsx, slots.tsx, theme.ts, shell.module.css
  ui/                        SHARED primitives (Button, Sheet, ...) + icons
  styles/                    tokens.css (themes), base.css (reset, .glass, .scripture, .sr-only)
  data/                      SHARED synced collections, schema, settings (Firestore)
  lib/bible/                 SHARED verse ids, book table, reference parser/formatter
  lib/content.ts             SHARED static Bible content fetchers (chapters, lexicon, xrefs, plans, audio, search.db)
  lib/stores/                SHARED player store, reading-position store, sheets, toasts, createStore
  features/<name>/index.tsx  YOURS: one lazy-loaded route module per feature
```

* **Routing.** `app/routes.tsx` lazy-imports `features/<name>/index.tsx` (default export) and mounts it at
  `/<name>/*`: today `/`, reader `/read/*`, audio `/listen/*`, notes `/notes/*`, plans `/plans/*`, prayer `/prayer/*`,
  progress `/progress/*`, search `/search/*`, settings `/settings/*`. Your module declares its own nested
  `<Routes>` (paths are relative to the mount point; see `features/reader/index.tsx`). Each feature is its own chunk and is
  wrapped in an error boundary, so a bug in your screen cannot take down the shell.
* **Global slots** (rendered by the shell, owned by features): the mini player above the nav island comes from
  `features/audio/slots.tsx` (default export; return `null` when idle); bottom sheets come from `openSheet()` (below).
* **State.** Server data = Firestore through `src/data` (live, offline-capable, last-write-wins). App state = tiny stores
  in `src/lib/stores` (`createStore` + `useStore`, no dependency). Per-component state = React.
* **Content** (the Bible text) is static JSON under `public/content`, never in Firestore.
* **Auth.** Everything inside the shell is signed in; `useAuth().user` is non-null there.

## 2. Ownership (who may edit what)

| Area | You may edit |
| --- | --- |
| today | `src/features/today/**`, `src/lib/today/**`, `e2e/today.spec.ts` |
| reader | `src/features/reader/**`, `src/lib/reader/**`, `e2e/reader.spec.ts` |
| audio | `src/features/audio/**` (incl. `slots.tsx`), `src/lib/audio/**`, `e2e/audio.spec.ts` |
| notes | `src/features/notes/**`, `src/lib/notes/**`, `e2e/notes.spec.ts` (the existing sign-in/notes round trip stays in `e2e/auth-notes.spec.ts`: keep it green) |
| plans | `src/features/plans/**`, `src/lib/plans/**`, `e2e/plans.spec.ts` |
| prayer | `src/features/prayer/**`, `src/lib/prayer/**`, `e2e/prayer.spec.ts` |
| progress | `src/features/progress/**`, `src/lib/progress/**`, `e2e/progress.spec.ts` |
| search | `src/features/search/**`, `src/lib/search/**`, `e2e/search.spec.ts` |
| settings | `src/features/settings/**`, `src/lib/settings/**`, `e2e/settings.spec.ts` |

Rules of thumb: an agent owns the feature folders it was assigned; the other rows are read-only for you. Unit tests live
next to the code (`*.test.ts`). **Shared, do not edit:** `src/app/**`, `src/ui/**`, `src/styles/**`, `src/data/**`,
`src/lib/bible/**`, `src/lib/content*.ts`, `src/lib/stores/**`, `src/auth/**`, `src/firebase.ts`, `src/main.tsx`,
`src/App.tsx`, `src/screens/**`, `index.html`, `public/**`, `vite.config.ts`, `playwright.config.ts`, `package.json`,
`scripts/**`, `e2e/helpers.ts`, the other features' e2e specs, `firebase.json`, `../tools/**`.

Things that look like they need a shared change, and what to do instead:

* **New npm package** (markdown renderer, sqlite-wasm, ...): install it for yourself with `npm install --no-save <pkg>`
  and list `<pkg>@<version>` in your report so the integrator adds it to `package.json` once. Prefer small or no deps.
* **New icon**: draw a local inline SVG in your feature folder and name the icon you wanted in your report.
* **New settings field / collection field / schema change**: the Firestore rules are fixed and `data/` is shared, so keep the
  extra state local to your feature (component state, or per-device localStorage) and report the proposal.
* **New content file** (e.g. verse of the day list): generate it client-side or ship a small static module inside your
  feature folder; report the exporter change you want.

## 3. Setup and commands

```sh
cd web
npm ci                    # in a fresh worktree
npm run content           # builds public/content (gitignored). Finds bible.db in the main worktree automatically.
npm run dev               # http://127.0.0.1:5174, needs the emulators for sign-in/data
npm run typecheck         # tsc -b (strict, noUncheckedIndexedAccess)
npm test                  # vitest unit tests (node environment; no jsdom: keep logic in pure functions and test those)
npm run test:emu          # Firestore/Auth emulator integration tests (src/**/*.emulator.test.ts), starts/stops the emulators
npm run e2e:full          # starts emulators + dev server, runs Playwright, stops everything
npm run build             # runs `content` first if public/content is missing
```

**Always use your own ports** so agents never collide (never use 8080):

```sh
EMU_PORT_BASE=9300 DEV_PORT=5300 npm run e2e:full                      # all specs
EMU_PORT_BASE=9300 DEV_PORT=5300 npm run e2e:full -- e2e/reader.spec.ts   # one spec
EMU_PORT_BASE=9300 DEV_PORT=5300 npm run test:emu
```

`EMU_PORT_BASE=N` => auth `N`, firestore `N+1`, hub `N+2`, logging `N+3`, firestore websocket `N+4`. Pick a base like
`9300 + 10 * k`, dev port `5300 + k`. For interactive work: `EMU_PORT_BASE=9300 npm run emulators` in one terminal,
`EMU_PORT_BASE=9300 DEV_PORT=5300 npm run dev` in another (in the emulator's Google popup choose "Add new account").
The emulators use the real, deployed rules (`~/Desktop/cor925/firestore.rules`): a write that the rules reject fails in
tests exactly like production. Kill everything you start. `e2e:full` does that for you.

**e2e conventions.** Import from `./helpers`: `signIn(page, name)` (Auth emulator popup, creates or reuses the account,
returns `{ email, uid }`), `uniqueName(prefix)`, `goTab(page, 'Notes')`, `openAccountMenu(page)`, `adminDoc(path)` /
`adminList(path)` (read Firestore as admin to assert what was stored). Make every test independent: a fresh
`uniqueName(...)` account per test. In dev builds `window.__word` exposes `{ openSheet, closeSheet, player, toast,
positionStore }` for driving shared stores from a test. Use role/label/test-id selectors, not CSS classes (they are
hashed).

## 4. Content API (`src/lib/content.ts`, `src/lib/bible`)

Static files in `public/content` are built by `tools/pipeline/export_web.py` from `bible.db` (do not edit it). Every fetch
goes through an in-memory LRU and an IndexedDB cache keyed by the content version (`meta.json`), so repeats are free and
the app works offline once a chapter was read.

```ts
getChapter(book, chapter): Promise<ChapterContent>       // { verses:[{id,v,p,t}], headings:[{v,l,t}], footnotes:[{v,m,pos,t}] }
getChapterXrefs(book, chapter): Promise<ChapterXrefs>    // { "43003016": [[toStart,toEnd,votes], ...top 20] }
getLexiconEntry('G25'): Promise<LexiconEntry | null>     // { strongs, lemma, translit, pron, def (markdown), deriv, see[] }
getOccurrences('G25'): Promise<number[]>                 // verse ids, ascending (the reverse concordance)
getPlanIndex() / getPlan(id)                             // WordWideWeb plan JSON: readings:[{day, sections:[{label, reference}]}]
getChapterAudio(book, chapter): Promise<{urls, duration, bytes} | null>   // urls = [.opus, .mp3]; null for Galatians (no audio yet)
getVerseTimings(book, chapter): Promise<number[] | null> // start ms of each verse (index 0 = verse 1)
getSearchDbUrl(): Promise<string>                        // versioned URL of search.db (SQLite, fts5) for sqlite-wasm
getBooksJson(), getAudioManifest(), getMeta(), prefetchChapters([...])
plainText(tokens), parseTokens(tokens), verseAt(starts, ms), startOfVerse(starts, verse), decodeDeltas(...)
```

Tokens (`ChapterVerse.t`) are the compact bible.db form: `"text"`, `["text","G1161"]` (Strong's), `["text",null,1]` (supplied
words, render italic), `[n]` (line break; `n` = para flags). Spacing is inside the strings; concatenating them (a break =
one space) gives the verse text (`plainText`). `ChapterVerse.p` / break flags: bits 0-2 poetry indent level, `8` starts a
paragraph, `16` blank line before (`PARA_*` constants in `contentTypes.ts`). Footnote markers go after `pos` characters of the
plain verse text. Full format notes: `../tools/pipeline/README.md`.

`search.db` tables: `verses(id, text)` + `verses_fts` (fts5, porter, external content: query with
`SELECT rowid, snippet(verses_fts,0,'<b>','</b>','…',12) FROM verses_fts WHERE verses_fts MATCH ? ORDER BY rank`),
`lexicon(strongs, lemma, translit, definition<=200 chars)` + `lexicon_fts`, `books(id, osis, name, testament)`.

**Bible helpers (`src/lib/bible`, synchronous, no fetch)**

```ts
books.get(43) / books.name(43) / books.verseCount(43,3) / books.nextChapter(b,c) / books.prevChapter(b,c) / books.find('jn')
verseId(43,3,16) = 43003016; decodeVerseId(id); chapterId(43,3) = 43003; chapterIdOf(verseId); END_OF_CHAPTER = 999
parseReference('jn 3:16-18' | 'rom 8 28' | 'Genesis 1' | 'Gen 1-9' | 'John 3:16-4:2') -> { book, chapter, verseStart?, verseEnd?, endChapter? } | undefined
findReferences(text) -> [{ start, end, ref }]       // for auto-linking references in notes
refRange(ref) -> { start, end }                      // verse id range (whole chapter = verse 1 .. last verse)
formatReference(ref) / formatVerseId(id) / formatSelection(ids) / formatVerseList([16,17,18,20]) = "16-18, 20"
readPath({ book, chapter, verse? }) -> '/read/john/3?v=16'      // always build reader links with this
bookParam(id) / resolveBookParam('jn')                          // route param <-> book
parseStrongs('g26') = 'G26'
```

Same grammar and aliases as Android `ReferenceParser`; tests pin both. Chapter notes anchor to verse 0 of the chapter and
multi-chapter ranges end at verse 999 of the last chapter (as on Android).

## 5. Data layer (`src/data`, import from `'../../data'`)

Firestore `users/{uid}/apps/word/{collection}/{docId}`; schema in `data/schema.ts` mirrors the Android Room entities
(read its header comment). Collections: `notes highlights bookmarks sessions chapterProgress plans customPlans
milestones verseFlags prayers prayerPeople prayerGroups`. Doc ids: uuid for notes/highlights/sessions/customPlans/prayers/
prayerPeople/prayerGroups; the verse id string for `bookmarks` and `verseFlags`; chapter id `BBCCC` for
`chapterProgress`; the plan id for `plans`; the milestone id for `milestones`.

```ts
const { docs, loading, fromCache, hasPendingWrites, error } = useCollection('highlights', { orderBy: ['verseStart', 'asc'] });
const hl = useWriter('highlights');                           // bound to the signed-in user
hl.put({ verseStart, verseEnd, color: 'yellow' });            // create (uuid) -> { id, done: Promise }
useWriter('bookmarks').put({ label: '' }, String(verseId));   // explicit id: create or replace
hl.patch(id, { color: 'blue' });                              // partial update of an existing doc
hl.remove(id);                                                // tombstone (deleted: true); the doc is never deleted
const { doc } = useDoc('prayers', id);
```

* Each doc is `Doc<'highlights'>` = your data fields + `{ id, created: Date, updated: Date, deleted, pending }`.
  `updated` is always the server timestamp (last write wins); tombstones are already filtered from `docs`.
* `put` replaces the schema's data fields (optional fields passed as `undefined` are cleared) and keeps `created` of an
  existing doc. It also un-deletes a tombstoned doc, so "toggle bookmark on" is just `put`.
* `QuerySpec`: `{ where?: [field, op, value][], orderBy?: [field, 'asc'|'desc'], limit? }`. **Avoid combining `where` with
  `orderBy` on another field** (needs a composite index we do not deploy). Order by one field and filter in memory.
* Identical subscriptions share one Firestore listener; subscribing in several components is cheap.
* Writes work offline and resolve `done` when the server acknowledges. Show state with `<SyncBadge fromCache hasPendingWrites />`.
* Non-React: `subscribe(uid, name, listener, spec)`, `put(uid, name, data, id?)`, `patch`, `remove`.
* Times inside docs are epoch ms numbers; `created`/`updated` are Dates. Note `kind` for day notes is `'day'`, as on Android.
* Rules reject anything else: unknown collections, note `kind`s, wrong types. The emulator test
  `src/data/collection.emulator.test.ts` proves every collection round-trips; run `npm run test:emu` if you change nothing but
  doubt a write.

**Settings** (the `users/{uid}/apps/word` doc): `const { settings, update } = useSettings()` /
`useSetting((s) => s.reader)`. `settings` is a fully-defaulted `WordSettings` (`appearance`, `reader`, `audio`, `habit`,
`readerPosition`, `lastMode`); `update({ reader: { fontSize: 22 } })` is optimistic and deep-merges into Firestore. Defaults and
clamping live in `data/settingsModel.ts`. The theme (`appearance.theme`) is applied by the shell; you only call `update`.

## 6. Stores (`src/lib/stores`)

**Player** (shared by reader follow-along, audio, today, plans):

```ts
const chapter = usePlayer((s) => s.chapter);     // { book, chapter } | null
const verse = usePlayer((s) => s.verse);         // 1-based verse being read aloud | null (drive follow-along from this)
usePlayer((s) => s.playing) / positionMs / durationMs / speed / status / queue / error
player.play({ book: 43, chapter: 3 }, 16);       // chapter (optionally from verse 16)
player.toggle(); player.pause(); player.resume(); player.stop();
player.seekToVerse(18); player.seekToMs(ms); player.setSpeed(1.25); player.next(); player.previous();
player.enqueue([{ book, chapter }], startIfIdle?); player.setQueue([...]); player.clearQueue();
```

The **audio agent** owns the engine: in `features/audio/slots.tsx` call
`registerPlayerEngine((api) => ({ play(item) {...}, resume, pause, stop, seekToMs, seekToVerse, setSpeed, next, previous }))`
(implement `PlayerEngine`; report state with `api.set({ status, chapter, positionMs, durationMs, verse, ... })`; `playing` is derived).
That module is loaded as soon as the shell mounts, so the engine exists app-wide. Until then a stub records
`chapter`/`verse` only (no sound), so other agents can code against the final API; a `play()` issued before registration
is replayed. Build audio URLs with `getChapterAudio()` and verse times with `getVerseTimings()` (+ `verseAt`). Opus first, mp3
fallback for old Safari. The mini player component is the default export of `slots.tsx` and sits in `<MiniPlayerSlot/>`
(the shell measures it and keeps content and toasts clear via `--mini-h`).

**Reading position**: `usePosition()` -> `{ book, chapter, verse, scrollOffset, updatedAt }`; call
`setPosition({ book, chapter, verse })` as the user reads (debounced save to settings `readerPosition`, mirrored to localStorage,
newest device wins); `savePositionNow()` flushes. `/read` redirects to it.

**Sheets** (any feature, no shared file edits):

```ts
const id = openSheet({ id: 'lexicon', title: 'G25 · agapao', size: 'auto' | 'full', content: <LexiconSheet strongs="G25" />, onClose });
closeSheet(id);
```

The shell's `<SheetHost/>` renders them with the `Sheet` primitive (swipe the handle down / Escape / backdrop to close, focus
trapped and restored). Same id replaces. Lazy content: wrap it in your own `<Suspense>`. A sheet you render yourself:
`<Sheet open onClose title="...">...</Sheet>` from `ui`.

**Toasts**: `toast('Saved', { kind: 'success' | 'error' | 'info', action: { label: 'Undo', onClick } })`.
**Your own store**: `createStore({...})` + `useStore(store, selector)` (selectors must return primitives or stable refs).

## 7. UI primitives (`src/ui`, import from `'../../ui'`)

`Button` (variant filled|tonal|ghost|danger, size, icon, loading, `to` for links), `IconButton` (`label` required), `Card`
(surface|tonal|gold|glass|outline, `to`/`onClick` makes it interactive), `Chip` (selected, onRemove, dot), `Sheet`, `Segmented`
(radio group) and `Tabs` (tablist), `Spinner`, `EmptyState`, `PageHeader`, `ComingSoon`, `SyncBadge`, `ToastHost`, and
`Icon` (`iconNames` lists the ~55 inline SVG icons: today read listen notes plans prayer progress search settings play pause
bookmark highlight share copy flame check plus trash edit tag ...). Start every page with `<PageHeader title=... />`.
Interactive elements must have accessible names (role/label), min 44px touch targets, and visible focus (the base styles do it).

## 8. Styling conventions

* **CSS Modules per feature**: `reader.module.css` next to your components, `import s from './reader.module.css'`, `className={s.verse}`.
  Class names are hashed so five agents never collide. No global CSS from features; no inline colours.
* **Tokens only** (`src/styles/tokens.css`): `--bg --text --text-muted --outline-soft --surface-0..4 --primary --on-primary
  --primary-container --on-primary-container --secondary-container --tertiary(-container) --danger --ok`, highlight colours
  `--hl-yellow|green|blue|red|purple|orange`, radii `--radius-xs|sm|(default)|lg|pill`, motion `--ease-spring --ease-out --dur-fast
  --dur --dur-slow`, `--gutter` (16px). Themes (light parchment, dark, AMOLED) switch by themselves; never hardcode a colour, and
  check your screen in all three (Settings -> Appearance) and at 390px and 1280px wide.
* **Global utility classes** (the only ones): `glass` (frosted floating chrome), `scripture` (serif reading text; honours
  `--scripture-size` / `--scripture-leading`, set them from `settings.reader`), `sr-only`.
* **Mobile first, 16px gutter, no horizontal scroll.** The shell pads `main` for the floating nav and mini player; do not add your
  own fixed bottom bars below the nav. Floating elements of your own go above it (`bottom: calc(var(--nav-h) + var(--nav-gap)*2 + var(--mini-h) + var(--safe-bottom) + 12px)`).
* **Breakpoints** (`src/lib/layout.ts`): 600px = tablet (Android `WIDE_MIN_DP`: side rail, content beside it), 1100px = large (list/detail
  two-pane in Notes and Prayer, wider card grids). Stylesheets repeat the number in `@media (min-width: ...)` (`layout.test.ts` fails on any
  other value); JS uses `useIsWide()` / `useIsLarge()`. Prefer a container query (`container-type: inline-size`) when a component's layout
  depends on its own width, as the reader margin and note editor do. Never put `container-type` on an element that has `position: fixed`
  descendants (it is a containing block for them). The scripture column stays ~760px; only the margin-notes column adds width.
* **Motion**: springy but calm. Use the `--ease-spring`/`--dur*` tokens in CSS transitions. Reduced motion (OS setting or the
  in-app one) is applied globally by `base.css`, so just don't use JS-driven animation without checking
  `matchMedia('(prefers-reduced-motion: reduce)')` and `document.documentElement.dataset.reduceMotion`.
* Scripture text uses `font-family: var(--font-scripture)` (Source Serif 4, bundled in `public/fonts`).

## 9. Definition of done for your feature

1. `npm run typecheck`, `npm test`, `npm run build` and your e2e (`e2e:full` with your own ports) pass, and the existing
   `auth-notes` and `shell` specs still pass.
2. The placeholder in `features/<name>/index.tsx` is replaced; the default export is still the route component.
3. Works signed out -> in -> out, offline-tolerant (data layer), at 390px and desktop width, in all three themes.
4. Android parity for behaviour (check the Kotlin), including edge cases.
5. Final report: what you built, files touched, and a **"Shared changes needed"** list (package deps, icons, schema, content
   exporter, anything outside your folders). Do not push; commit only inside your folders.
