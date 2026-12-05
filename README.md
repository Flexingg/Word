# Word

Native Android Bible reading and listening app (Kotlin, Jetpack Compose, Material 3 Expressive).
Two builds of the same app (`com.cor925.word`):

- **foss**: local-only, no Google Play Services, Firebase or other proprietary libraries. Distributed on F-Droid, GitHub
  releases (Obtainium) and Uptodown. Includes the Omalauncher widget integration.
- **play**: adds optional Google sign-in with Firestore sync (shared with [word.cor925.com](https://word.cor925.com)) and
  on-device slide text recognition (ML Kit). Distributed on Google Play.

See `PLAN.md` for the full design and `docs/play-store.md` for the store runbook.

## Build

Requirements: JDK 21 and the Android SDK (platform `android-36`, build-tools 36.x, platform-tools).

```sh
echo "sdk.dir=$HOME/android-sdk" > local.properties   # path to your SDK
./gradlew assembleDebug                                # app/build/outputs/apk/debug/app-debug.apk
./gradlew lint
./gradlew --stop                                       # free daemon memory when done
```

Memory-friendly settings live in `gradle.properties`.

## Modules

`app`, `core:{designsystem,model,database,data,media,modules}`, `feature:{today,reader,audio,notes,prayer,memory,plans,search,settings,progress,library}`.

## Wiki (Labs)

*foss build only (`Labs.enabled`); the Play build hides every entry point.*

Notes understand Obsidian-style wiki syntax: `[[Note]]`, `[[Note|alias]]`, `[[Note#heading]]` and inline `#tags` (`#theme/grace`). A `[[...]]` that parses as a Bible reference (`[[John 3:16]]`, `[[John 11#35]]`) is a verse link and opens the reader; any other target links to the note with that title (case-insensitive), or is a **topic** until a note with that title exists. Typing `[[` or `#` in the editor suggests titles, topics, references and tags; inline tags are added to the note's tags when you leave it. Linked and unlinked mentions appear under a note, renaming a note offers to update links to it, and **Notes > Wiki** opens topics, tags, recent notes and the graph view (a note's ⋮ menu opens its local graph). Everything is computed in memory from note bodies; no database schema is involved.

## Markdown vault

Settings > Notes & export > *Sync notes to a folder* keeps a folder of Markdown files (a Syncthing, Nextcloud, Git or Obsidian / Logseq vault works well) next to the app's notes. Everything lives under a `Word/` folder inside the one you choose. The *Play* build and the foss build with Labs off export one way only: Word writes, edits in the folder are not read back. In the foss build, **Two-way sync (Labs)** (on by default once a folder is chosen) also reads the folder back into the app.

**Files.** `Word/Notes/{yyyy}/{title-slug}--{shortid}.md` per note; `Word/Highlights/{NN Book}.md`, `Word/Bookmarks.md` and `Word/README.md` are export only (marked `generator: Word`, never read back).

**Front matter** (YAML, written by Word, all optional when you write a file yourself):

| key | meaning |
|---|---|
| `id` | the note's identity; written into any new file Word adopts. Do not duplicate it |
| `kind` | `verse`, `chapter`, `free`, `day` or `plan` (kept from the app for existing notes; new files become `free`) |
| `title` | note title; else the first `# heading`, else the file name |
| `created`, `updated` | ISO-8601 UTC (`2026-10-12T10:00:00Z`; plain dates also read) |
| `date`, `plan`, `plan_day` | daily and plan-day notes |
| `tags` | a block list, `[a, b]` or `a, b`; `#` is optional. Inline `#tags` in the body count too |
| `refs` | the passage label of an anchored note (informational) |

Obsidian's `aliases` and any other keys are tolerated and ignored (Word rewrites a file from its own keys only when the note changes in the app). A BOM, Windows line endings and files without any front matter are fine.

**What round-trips.** Title, body and tags. The body is exactly the note text: Word writes `# Title` and, for a passage note, a `> [[John 3:16]]` quote block above it, and strips both again on import, so a body that itself starts with `#` or `>`, code blocks, `[[wiki links]]`, unicode and blank lines come back unchanged (outer blank lines and `\r\n` are normalised). The passage a note is attached to, its kind and its dates are kept by the app and are not read from the file for existing notes.

**Who wins.** Each note is compared with what both sides last agreed on:

- only the file changed: the edit is imported (through the normal note save, so cloud sync sees it);
- only the app changed: the file is rewritten;
- both changed: the app's version stays in the file and yours is saved next to it as `{name} (conflict YYYY-MM-DD HHmm).md` (not imported; merge it by hand and delete it). Nothing is lost, and the settings screen counts conflicts;
- a new `.md` file without an `id` under `Word/Notes/` becomes a free note and Word writes the `id` into it. It keeps its name and folder;
- a file moved or renamed (same `id`) is followed, not re-created, and stays where you put it;
- a deleted file soft-deletes the note unless the note also changed (then the file comes back); a note deleted in the app deletes its file unless you edited it since (then the note comes back). If many files vanish at once (an unmounted or half-synced folder) nothing is deleted.

**Ignored.** `.obsidian/`, `.git/`, `.stfolder/`, `.trash/` and every other dot folder or file; temp and partial files (`name~`, `.tmp`, `.swp`, `.syncthing.*.tmp`, `~$*`); Syncthing `.sync-conflict-` files; non-`.md` files; files over 1 MB; and Word's conflict copies.

**When it runs.** On app start and resume, 10 s after any change in the app, daily, and on *Sync now*. Only files whose size or modification time changed since the last scan are read. Per-file bookkeeping (`export_path` / `export_hash` on the note row plus `files/vault-sync-state.json`) never touches the database schema.

## Prayer

The **Prayer** tab keeps a prayer list: requests for the people in your life, for whole groups, and for your own prayer life.

- **People and groups.** Add people and put them in groups you name yourself (Family, Church, Small group…); a person can be in several. The Praying list is sectioned by person or by group (⋮ menu), and the group chips filter every view.
- **Scripture.** Link passages to a prayer by typing a reference (`Phil 4:6-7`, `Psalm 23`); tap one to open it in the reader.
- **Reminders.** Each prayer can have reminders: every day, weekdays, chosen days, or once on a date. The notification's **Prayed** button counts the prayer as prayed; tapping it opens the prayer (`word://prayer/{id}`). Reminders pause while a prayer is marked answered.
- **Answered.** Mark a prayer answered with the date and a note on how it was answered; it moves to the Answered list, grouped by month. **Still praying** reopens it.

Prayers live in the user database (schema 5) and are part of the JSON backup.

## Memory verses (Labs)

*foss build only (`Labs.enabled`); the Play build has the tables but no entry points.*

Learn verses by heart with spaced repetition, offline and without an account.

- **Add.** Select verses in the reader, open the ⋮ menu and choose **Memorize**. One card covers the selected range.
- **Review.** Today shows "N verses to review" when cards are due (or Settings → Labs → Memory verses → ▶). Each card shows the verse with blanks; tap a blank or **Show all** to check yourself, then grade **Again / Hard / Good / Easy**. Each button shows when the verse would return ("10m", "3d"). A short summary closes the session. Up to 5 new verses start each day.
- **Progressive cloze.** The better a verse is known, the more is hidden: read it, then about 20%, 50% and 80% of the words (little words last), then only first letters. Blanks are fixed per card, punctuation stays visible, a Good or Easy with enough stability moves up a stage and Again drops one.
- **Scheduler.** [FSRS-6](https://github.com/open-spaced-repetition/free-spaced-repetition-scheduler) with the published default weights, 90% desired retention, learning steps 1 min and 10 min, relearning step 10 min (`core/model/.../memory/Fsrs.kt`, pure Kotlin).
- **Deck.** Settings → Labs → Memory verses lists every card with search, filters (due, new, learning, mature), **Reset progress**, **Remove**, and **Export deck as CSV** (reference, text, due, interval).
- **Backup.** Cards and the review log are in the JSON backup (format 6, merged by id, newest `updated` wins); older backups still restore. They are not part of cloud sync yet.

Memory verses live in the user database (schema 7: `memory_cards`, `memory_reviews`).

## Library (Labs)

*Labs: on in the foss build, off in the Play build.* **Settings → Library (Labs)** imports open-format modules from files you pick and shows them next to the BSB. Word never bundles or downloads modules; each one's license/About is shown after import and under its entry in the list.

| format | accepted | notes |
|---|---|---|
| SWORD (CrossWire) | `.zip` with `mods.d/*.conf` | own reader (no JSword). Drivers zText, zCom, RawText, RawCom (and the 4-byte zText4/zCom4/RawText4/RawCom4), ZIP (zlib) or no compression, **KJV versification** only. Encrypted (`CipherKey`), LZSS/BZIP2/XZ, RawGenBook and other versifications are refused with a message. OSIS, ThML and GBF markup become plain styled text. |
| USFM | `.usfm`, `.sfm`, or a `.zip` of them (ebible.org) | footnotes, cross references and headings are dropped; `copr.htm` becomes the About text |
| OSIS XML | `.xml`, `.osis` | streamed. Bibles (`<verse osisID>`, or `sID`/`eID` milestones) and commentaries (`<div annotateRef=...>`) |
| Markdown / text | `.md`, `.txt` | a book: headings make the table of contents |

In the reader, a verse's ⋮ menu has **Commentaries** (every installed commentary's entry for the verse) and **Compare translations** (BSB plus every installed Bible); the chapter's ⋮ menu has **Commentary** (chapter introductions and the first verse range). Books open from their entry in the Library list.

Each module lives in its own SQLite file `filesDir/modules/<id>.db` (Word's Room databases are untouched), the registry is `modules/registry.json`, and the imported originals are kept in `modules/src/`. **Export library** writes those originals as one zip, **Import library** reads it back; modules are not part of the JSON backup. Importing a file whose module id is already installed replaces it. Code: `core/modules` (importers, storage, `ModuleRepository`) and `feature/library` (screens and reader sheets). Real-module check: set `WORD_REAL_MODULES` to a folder with `KJV.zip`, `MHCC.zip` and `engwebp_usfm.zip` and run `./gradlew :core:modules:testDebugUnitTest --tests '*RealModulesTest'`.

## In launcher widgets (Omalauncher)

*foss build only; the Play build leaves the launcher provider out.*

Launchers can show your reading in widgets of their own. In [Omalauncher](https://github.com/Flexingg/omalauncher), a widget reads it with `source w = android.app("com.cor925.word")`, and the launcher ships `examples/word.owl` as a starting point. It reads the same figures Word's own widgets show, on the phone: no account or network.

> **Package id changed.** Word's application id is now `com.cor925.word` (it was `app.word.bible`), for both the `play` and `foss` builds. Update launcher widgets that call `android.app("app.word.bible")`; the content authority is now `com.cor925.word.omalauncher`. Existing sideloaded installs of the old id must be reinstalled once; export a backup first.

No launcher can read anything until you allow it. The first time one asks, it shows up in **Settings → Launchers**; turn it on there (`word://settings` opens Settings). Word has no app lock, so a launcher you allowed always gets the summary. Launchers showing it are told to read it again when you read or listen, when where you'd continue changes, and with Word's widgets every two hours.

What a launcher gets (`w.data`), version 1. Dates are the phone's local `YYYY-MM-DD`; durations are whole minutes:

| field | |
|---|---|
| `v` | `1` |
| `date` | today, the day the figures are for |
| `streak`, `longestStreak` | the current streak and the longest, in days |
| `graceDays`, `todayDone` | grace days held, and whether today already counts for the streak |
| `goal` | today's goal: `{type, current, target, met, fraction}`; `type` is `minutes`, `chapters` or `plan` (today's plan readings), `fraction` 0 to 1 |
| `today` | `{minutes, readMinutes, listenMinutes, chapters}` |
| `week` | this week a day at a time, as the Today screen's dots: `{date, day, active, today, future, protected}`; `day` is `mon` to `sun`, `protected` a missed day a grace day covered |
| `last7Days` | `{minutes, activeDays, chapters}` for the 7 days up to today |
| `plan` | today's readings in your plans, `{done, total}`, or null with none today |
| `bible` | `{chapters, covered, fraction}`: chapters read or listened to of the whole Bible |
| `totalMinutes` | all the time in the Word, ever |
| `verse` | the verse of the day, `{ref, text, link}`, or null; `link` opens it in the reader |
| `continue` | where Continue resumes, `{mode, fresh, label, book, chapter, verse, link}`: `mode` is `read` or `listen`, `fresh` true before you've read anything, `label` like `John 3`; or null |
| `links` | `word://` links for a widget's taps: `today`, `continue`, `progress`, `search`, `flagged`, `settings` |

Fields are only ever added. It's served by `LauncherDataProvider` in the `widget` module (authority `com.cor925.word.omalauncher`), following Omalauncher's `docs/APP_DATA.md`.

## License

Word is free software under the [GNU General Public License v3.0](LICENSE). Scripture is the Berean Standard
Bible (public domain).

## Third-party licenses

Scripture font: Source Serif 4 (SIL OFL 1.1), see `core/designsystem/FONT-LICENSE-SourceSerif4.md`.

## Audio

Chapter audio streams from the R2 bucket configured in `core/media/build.gradle.kts` (`AUDIO_BASE_URL`,
`AUDIO_PREFERRED_EXT`; both overridable in Settings > Listening > Advanced). `.opus` is preferred with an
automatic fallback to `.mp3`. `tools/audio/manifest.json` (committed; regenerated by `tools/audio/make_manifest.py`)
is bundled as an asset for chapter durations and download sizes.

## CI & releases

GitHub Actions (`.github/workflows/build.yml`) builds `bible.db` from WordWideWeb, runs the unit tests and builds the APK:

- **Push to `main`:** the rolling **nightly** pre-release is replaced with a fresh APK.
- **Tag `vX.Y.Z`** (`git tag v0.2.0 && git push origin v0.2.0`): a versioned release with the APK and `SHA256SUMS`.
- **Pull requests:** build and test only.
- **Manual run on a branch** (Actions > Build > Run workflow): a `preview-<branch>` pre-release with that branch's APK, replaced on each run.

Release signing uses the repo secrets `WORD_KEYSTORE_BASE64`, `WORD_KEYSTORE_PASSWORD`, `WORD_KEY_ALIAS` and `WORD_KEY_PASSWORD`. Without them, CI publishes a debug-signed APK. To build a signed release locally, export `WORD_KEYSTORE_FILE` plus the same variables, then run `./gradlew :app:assembleRelease`.
