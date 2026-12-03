# Word — Android Bible Reading & Listening App

**Goal:** help the user read and listen to the Bible *more, and more consistently*, and keep all of their study notes in one place, stored as plain Markdown so they last.
**Platform:** Native Android: Kotlin, Jetpack Compose, Material 3 Expressive.
**Content source:** [Flexingg/WordWideWeb](https://github.com/Flexingg/WordWideWeb) (cloned at `~/Desktop/WordWideWeb`).

---

## 1. What WordWideWeb gives us (audit)

| Asset | Location | Format | Notes |
|---|---|---|---|
| BSB text | `bibles/BSB/BER-{Book}/{Book} {n}.md` | Obsidian Markdown, 66 books / 1,189 chapters | Each verse is `###### n` followed by text with inline Strong's tags: `Lazarus [[G2976]]`. Supplied words appear as `[man]`, and `{on}` marks translator moves. Has nav links and YAML frontmatter. **No section headings, footnotes, or cross-refs.** |
| Lexicon | `lexicon/{H,G}{n}.md` | Markdown, 14,197 entries (8,674 H / 5,523 G) | Lemma, transliteration, pronunciation, definition, derivation ("from [[G906]]"), see-also. |
| Audio | R2: `https://pub-7ee8…r2.dev/{Book}_{n}.mp3` | One MP3 per chapter, Azure Neural TTS | All 1,189 chapters are live on R2 (spot-checked). Files are large (Gen 1 = 8.8 MB), roughly **9 GB in total**. **No verse timings.** |
| Plans | `plans/*.json` | Day → readings JSON | Bible in a Year, NT in 90 Days. |
| Search index | `data/search_index.json` | 11 MB verse list | Not needed. We rebuild it as SQLite FTS5. |
| Web app logic | `js/stats-*.js`, `backup-restore.js` | Vanilla JS | Useful as reference for the stats/streak math and the backup schema. |

Licensing: the BSB has been public domain since 2023, Strong's is public domain, and the repo is Apache-2.0. Nothing blocks shipping.

---

## 2. Feature plan

### 2.1 Today (home): the habit engine
The app opens here. Everything on this screen is meant to make the next step obvious and small.
- **Continue card:** a single large tap target to resume reading *or* listening at the exact verse you left off, with the mode you last used.
- **Daily goal ring:** a user-chosen goal (minutes, chapters, or "today's plan reading"). It fills from reading and listening alike. Uses an expressive shape-morph animation when completed.
- **Streak:** current and longest streak, plus a weekly view. **Grace days / streak freeze** (earn 1 per 7-day streak, hold up to 2) so one missed day doesn't wipe progress. The tone is encouraging, never guilt-based.
- **Verse of the day** (curated list), shareable as an image.
- **Today's plan readings**, shown as chips with checkmarks and a "Listen to all" button that queues the whole day's reading.
- **Gentle nudges:** reminder notifications at a time learned from the user's habits (or a fixed time), with copy like "5 minutes with John 11?" and quick actions (*Listen now* / *Read now*).

### 2.2 Reader
- Continuous vertical scroll that flows across chapter boundaries, plus a horizontal-swipe chapter mode as an option.
- Typography: serif/sans choice, size, line height, margins, verse numbers inline or hidden, paragraph mode or verse-per-line, and supplied words shown in *italics* (from the `[ ]` markup).
- **Tap any word → lexicon bottom sheet**: Hebrew/Greek lemma, transliteration, pronunciation, definition, and "See every occurrence" (a reverse Strong's concordance, e.g. all 116 uses of G26 ἀγάπη).
- **Verse selection** (long-press, then drag to extend) opens a floating toolbar with: Highlight (5–8 colors), Note, Bookmark, Copy, Share (text or styled image), and Listen from here.
- Book/chapter picker: an expressive grid sheet with testament tabs. Read chapters get a filled tint, so the picker doubles as a progress map.
- Reading-time tracking that pauses when the app is backgrounded or idle. A chapter counts as "read" after a dwell/scroll threshold.
- Immersive mode (hide bars on scroll) and keep-screen-on while reading.

### 2.3 Listening
- Media3 ExoPlayer inside a `MediaLibraryService`. This gives background playback, lock screen and notification controls, Bluetooth, Wear OS, and **Android Auto** support.
- Streams from the existing R2 bucket. **Downloads** per chapter, per book, per plan, or the whole Bible, handled by WorkManager with a storage indicator.
- Speed 0.5×–2.5× with pitch kept the same, a sleep timer (time-based or end of chapter), and skip ±15 s / previous/next verse / chapter.
- **Follow-along mode:** the reader highlights and auto-scrolls to the verse being read aloud, and tapping a verse seeks the audio to it. This needs verse timings (see §3.3).
- Queue: continuous play through a book, a plan day, or a custom playlist. A loop for a verse range helps with memorization.
- Listening time and "listened chapters" count toward goals, streaks, and plan progress just like reading.
- Mini-player that morphs into the full player (expressive container transform), with a waveform scrubber.

### 2.4 Notes: Markdown-first, built to last
- **Note types:** Verse/passage note (anchored to a range), Chapter note, and Free note (journal, sermon notes, prayer list). All support tags.
- Markdown editor: formatting toolbar, live preview toggle, checklists, and **auto-linking of references**. Typing `John 3:16` or `Jn 3:16-18` turns it into a tappable link that opens the verse.
- Notes appear inline in the reader as a margin dot on anchored verses. A Notes tab offers search, filter by book/tag/date, and a timeline view.
- **Export / longevity:**
  - **Vault sync (main path):** the user picks a folder via the Storage Access Framework (it can be a Syncthing, Drive, or Obsidian folder). Word writes one `.md` per note with YAML frontmatter (`id, created, updated, tags, refs`) and links in **Obsidian wikilink style that matches WordWideWeb's existing conventions** (`[[John 11#3]]`). Highlights are written to `Highlights/{Book}.md`. Changes are written continuously, in one direction.
  - One-tap **"Export everything"** to a `.zip` of Markdown.
  - Full JSON backup/restore for app state (plans, stats, settings), compatible with WordWideWeb's backup schema where possible.
  - Phase 2 (optional): two-way sync, i.e. importing edits made in Obsidian.

### 2.5 Plans
- The bundled plans from WordWideWeb, plus more: chronological, Gospels in 30 days, Psalms & Proverbs monthly, and 5×5×5 (NT).
- **Custom plan builder:** pick books or a range and an end date (or chapters per day) → the plan is auto-split. Splits can be **balanced by verse count or by audio minutes** so each day takes about the same time.
- **Catch-up / rebalance:** when you fall behind, choose between "spread the missed days across the remainder" or "shift the end date". This avoids the discouragement of falling far behind.
- Each day's readings can be listened to as a queue, and a day is marked done whether it was read or heard.

### 2.6 Progress & insights
- A calendar heatmap (GitHub style) of reading plus listening minutes.
- A Bible coverage map showing every chapter as a cell, colored read / listened / both.
- Milestones as gentle, expressive celebration moments: first book finished, a whole testament, the whole Bible, and 7/30/100/365-day streaks.
- Weekly summary notification ("You spent 48 min in the Word this week, 3 chapters in Romans") and a **Year in Review**.

### 2.7 Search
- SQLite FTS5 full-text search with phrase support and filters (testament, book, range).
- Strong's search (`G26`, `H2617`) and lemma search.
- Notes and highlights search from the same bar.
- Typing a reference such as `rom 8 28` jumps straight to the passage.

### 2.8 Home-screen & system surfaces
- Glance widgets: Verse of the day, Streak + goal ring, and Continue (resume read/listen).
- Quick Settings tile ("Resume listening"), app shortcuts (Read / Listen / New note), and share-target ("Share to Word" creates a note from any text).

### 2.9 Theming & accessibility
- **Material 3 Expressive:** `MaterialExpressiveTheme`, dynamic color (Material You) with seed-color fallbacks, an expressive motion scheme, shape morphing, `ButtonGroup`, `FloatingToolbar`, `LoadingIndicator`, flexible top app bars, and a wavy progress indicator for audio and plans.
- Light / Dark / AMOLED black, plus a sepia "paper" reader theme.
- TalkBack labels, scalable text, minimum touch targets, and reduced-motion support.

---

## 3. Technical design

### 3.1 Stack
| Concern | Choice |
|---|---|
| Language/UI | Kotlin 2.x, Jetpack Compose, `material3` (expressive APIs) |
| Architecture | Single activity, MVVM + UDF (ViewModel + StateFlow), Navigation Compose (type-safe routes) |
| DI | Hilt |
| Database | Room. **Two DBs:** `bible.db` (read-only, prebuilt asset) and `user.db` (notes, highlights, plans, stats) |
| Settings | DataStore (Proto or Preferences) |
| Audio | Media3 ExoPlayer + `MediaLibraryService` |
| Background | WorkManager (downloads, vault sync, reminders, widget refresh) |
| Widgets | Jetpack Glance |
| Markdown | `commonmark-java` for parsing/export; a custom Compose renderer for preview |
| Min / target SDK | minSdk 26 (Android 8), targetSdk 36 |
| Build | Gradle KTS + version catalog; JDK 21 is installed. We need to install the SDK platform and build-tools (only `cmdline-tools` exists in `~/android-sdk`). |

### 3.2 Content pipeline (`tools/pipeline`, Python)
A script converts WordWideWeb → `bible.db`, which is shipped in `assets/` and opened with `Room.createFromAsset`.
```
books(id, name, abbrev, testament, chapter_count, aliases)
verses(id = BBCCCVVV, book, chapter, verse, text_plain, text_rich)  -- rich = token JSON: [{w:"Lazarus", s:"G2976", supplied:false}, ...]
verses_fts(text_plain)                                              -- FTS5, porter tokenizer
lexicon(strongs PK, lemma, translit, pronunciation, definition_md, derivation)
strongs_occ(strongs, verse_id)                                      -- reverse concordance
plans(id, name, json)
```
- Parse `###### n` verse markers. Split each line into word + `[[Strong's]]` tokens. Map `[x]` to the supplied/italic flag and keep `{x}` as plain text. Strip nav lines and frontmatter.
- Validate counts against the canonical 31,102 verses. Expected size is about 20–30 MB uncompressed. Strong's tags can be stored compactly if size becomes an issue.
- Optional enrichments (public domain / open licence): **BSB section headings** and **cross-references** (OpenBible.info TSK data, CC-BY). Both are high value and missing from the source.

### 3.3 Audio pipeline
1. **Verse timings (enables follow-along).** Run **forced alignment** (`ctc-forced-aligner` / MMS, CPU-capable) over the existing MP3s against the cleaned verse text. The output is `timings/{Book}_{n}.json` → `[{v:1,start:0.00,end:4.31},…]`, stored in `bible.db`. This avoids paying to regenerate audio. Fallback: re-synthesize with Azure using SSML `<bookmark mark="v3"/>`, which gives exact timings.
2. **Re-encode for mobile:** the current MP3s are about 9 GB in total. Speech at **Opus 32–48 kbps** is about 1.1–1.5 GB for the whole Bible with no audible loss for TTS. Upload as `{Book}_{n}.opus` to R2 next to the existing files (the web app is unaffected). Downloads get roughly 6–8× smaller.
3. **On-device TTS fallback:** Android `TextToSpeech` for offline use with no download. It gives word-level highlighting for free and works for any passage.

### 3.4 User data model (`user.db`)
```
highlights(id, verse_start, verse_end, color, created)
bookmarks(id, verse_id, label, created)
notes(id uuid, kind, title, body_md, anchor_start?, anchor_end?, tags, created, updated, export_path, export_hash)
plans_subscribed(plan_id, start_date, mode), plan_progress(plan_id, day, completed_at, via[read|listen])
sessions(id, start, end, kind[read|listen], verse_start, verse_end)   -- source of truth for all stats
chapter_progress(chapter_id, read_at?, listened_at?, read_count, listen_count)
```
Stats (streaks, goals, heatmap) are derived from `sessions`. This ports the logic from `stats-calculator.js`.

### 3.5 Module layout
```
Word/
├── app/                      # Activity, nav graph, Hilt setup
├── core/designsystem/        # Expressive theme, shapes, motion, shared components
├── core/data/                # Repositories
├── core/database/            # Room: BibleDb (asset) + UserDb
├── core/model/               # Ref parsing (“Jn 3:16-18”), VerseId, domain models
├── core/markdown/            # Export/import, reference auto-linker
├── feature/today/  feature/reader/  feature/lexicon/  feature/audio/
├── feature/notes/  feature/plans/   feature/progress/ feature/search/  feature/settings/
├── widget/                   # Glance
└── tools/pipeline/           # Python: build bible.db, alignment, re-encode
```

---

## 4. Implementation phases

| # | Milestone | Deliverable | Parallelizable work |
|---|---|---|---|
| **0** | Toolchain & skeleton | SDK installed; multi-module Gradle project builds; expressive theme; nav shell with bottom bar (Today · Read · Listen · Notes · Plans); CI build | Pipeline work can start at the same time |
| **1** | Content pipeline | `bible.db` with verses, tokens, lexicon, FTS, concordance; verse count validated; pipeline tests | — |
| **2** | Reader + lexicon | Continuous reader, typography settings, book picker, word-tap lexicon sheet, concordance list, search + reference jump | Phase 3 can run alongside |
| **3** | Listening | Media3 service streaming from R2, mini/full player, speed, sleep timer, downloads, Android Auto browse tree | Alignment job runs on the server in the background |
| **4** | Annotations & notes | Highlights, bookmarks, verse/chapter/free notes, markdown editor, reference auto-linking, notes tab | — |
| **5** | Markdown export | SAF vault sync worker, zip export, JSON backup/restore, round-trip tests | — |
| **6** | Habit engine | Sessions tracking, goals, streaks with grace days, Today screen, reminders, milestones | Plans (7) can run alongside |
| **7** | Plans | Bundled plans, custom builder (balanced by verses/minutes), catch-up/rebalance, listen-the-day | — |
| **8** | Follow-along audio | Load timings, verse highlight + autoscroll, tap-to-seek, verse loop; Opus downloads | — |
| **9** | Surfaces & polish | Glance widgets, QS tile, shortcuts, share target, progress/heatmap/Year in Review, accessibility pass, baseline profiles | — |
| **10** | Release | Signing, R8, Play listing or F-Droid/sideload APK, privacy (no tracking; all data local) | — |

Rough order of effort: phases 0–5 give a usable daily-driver MVP (read, listen, notes with export). Phases 6–9 add the encouragement features that are the app's distinguishing feature.

---

## 5. Decisions (confirmed 2026-10-12)
1. **Notes:** one-way vault sync (SAF folder) + zip export. Two-way sync deferred.
2. **Audio:** re-encode all chapters to Opus and save locally at `~/Desktop/Word/audio-opus/`; the user uploads to R2 manually. Forced alignment for verse timings runs locally (Phase 8).
3. **Enrichments:** add BSB section headings and OpenBible.info cross-references.
4. **Distribution:** originally sideload / F-Droid only with id `app.word.bible`. Now two flavors (see WEB_PLAN.md §4): `foss` (no Google libraries) and `play` (Firebase sync); package id `com.cor925.word` for both.
