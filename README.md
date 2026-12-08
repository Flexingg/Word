# Word

Native Android Bible reading and listening app (Kotlin, Jetpack Compose, Material 3 Expressive).
Two flavors of the same app (`com.cor925.word`). Only **play** is built, tested and released by CI (APK on GitHub
Releases and Nightly, AAB for Google Play internal testing); **foss** still compiles locally but is no longer shipped:

- **foss**: local-only, no Google Play Services, Firebase or other proprietary libraries. Not released any more (it was
  on F-Droid, GitHub releases and Uptodown).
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

`app`, `core:{designsystem,model,database,data,media,modules,circles}`, `feature:{today,reader,audio,notes,prayer,memory,plans,search,settings,progress,library,circles}`.

## Wiki

Notes understand Obsidian-style wiki syntax: `[[Note]]`, `[[Note|alias]]`, `[[Note#heading]]` and inline `#tags` (`#theme/grace`). A `[[...]]` that parses as a Bible reference (`[[John 3:16]]`, `[[John 11#35]]`) is a verse link and opens the reader; any other target links to the note with that title (case-insensitive), or is a **topic** until a note with that title exists. Typing `[[` or `#` in the editor suggests titles, topics, references and tags; inline tags are added to the note's tags when you leave it. Linked and unlinked mentions appear under a note, renaming a note offers to update links to it, and **Notes > Wiki** opens topics, tags, recent notes and the graph view (a note's ⋮ menu opens its local graph). Everything is computed in memory from note bodies; no database schema is involved.

## Markdown vault

Settings > Notes & export > *Sync notes to a folder* keeps a folder of Markdown files (a Syncthing, Nextcloud, Git or Obsidian / Logseq vault works well) next to the app's notes. Everything lives under a `Word/` folder inside the one you choose. With **Two-way sync** (on by default once a folder is chosen) Word also reads the folder back into the app; turn it off and the sync is one way: Word writes, edits in the folder are not read back. This is the same in the foss and play builds. In the play build, edits imported from the folder are saved like any other edit, so they reach your cloud copy too.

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

## Memory verses

Learn verses by heart with spaced repetition. Works offline and without an account; with Google sign-in (play build) the deck syncs to your other devices.

- **Add.** Select verses in the reader, open the ⋮ menu and choose **Memorize**. One card covers the selected range.
- **Review.** Today shows "N verses to review" when cards are due (or Settings → Study tools → Memory verses → ▶). Each card shows the verse with blanks; tap a blank or **Show all** to check yourself, then grade **Again / Hard / Good / Easy**. Each button shows when the verse would return ("10m", "3d"). A short summary closes the session. Up to 5 new verses start each day.
- **Progressive cloze.** The better a verse is known, the more is hidden: read it, then about 20%, 50% and 80% of the words (little words last), then only first letters. Blanks are fixed per card, punctuation stays visible, a Good or Easy with enough stability moves up a stage and Again drops one.
- **Scheduler.** [FSRS-6](https://github.com/open-spaced-repetition/free-spaced-repetition-scheduler) with the published default weights, 90% desired retention, learning steps 1 min and 10 min, relearning step 10 min (`core/model/.../memory/Fsrs.kt`, pure Kotlin).
- **Deck.** Settings → Study tools → Memory verses lists every card with search, filters (due, new, learning, mature), **Reset progress**, **Remove**, and **Export deck as CSV** (reference, text, due, interval).
- **Backup.** Cards and the review log are in the JSON backup (format 6, merged by id, newest `updated` wins); older backups still restore.
- **Cloud sync (play build).** Cards sync as the Firestore collection `memoryCards` and the review log as `memoryReviews`, like notes and highlights (last write wins per card, deletions are tombstones, reviews are append-only).

Memory verses live in the user database (since schema 7: `memory_cards`, `memory_reviews`).

## Library

**Settings → Study tools → Library** imports open-format modules from files you pick and shows them next to the BSB. Word never bundles or downloads modules; each one's license/About is shown after import and under its entry in the list.

| format | accepted | notes |
|---|---|---|
| SWORD (CrossWire) | `.zip` with `mods.d/*.conf` | own reader (no JSword). Drivers zText, zCom, RawText, RawCom (and the 4-byte zText4/zCom4/RawText4/RawCom4), ZIP (zlib) or no compression, **KJV versification** only. Encrypted (`CipherKey`), LZSS/BZIP2/XZ, RawGenBook and other versifications are refused with a message. OSIS, ThML and GBF markup become plain styled text. |
| USFM | `.usfm`, `.sfm`, or a `.zip` of them (ebible.org) | footnotes, cross references and headings are dropped; `copr.htm` becomes the About text |
| OSIS XML | `.xml`, `.osis` | streamed. Bibles (`<verse osisID>`, or `sID`/`eID` milestones) and commentaries (`<div annotateRef=...>`) |
| Markdown / text | `.md`, `.txt` | a book: headings make the table of contents |

In the reader, a verse's ⋮ menu has **Commentaries** (every installed commentary's entry for the verse) and **Compare translations** (BSB plus every installed Bible); the chapter's ⋮ menu has **Commentary** (chapter introductions and the first verse range). Books open from their entry in the Library list.

Each module lives in its own SQLite file `filesDir/modules/<id>.db` (Word's Room databases are untouched), the registry is `modules/registry.json`, and the imported originals are kept in `modules/src/`. **Export library** writes those originals as one zip, **Import library** reads it back; modules are not part of the JSON backup. Importing a file whose module id is already installed replaces it. Code: `core/modules` (importers, storage, `ModuleRepository`) and `feature/library` (screens and reader sheets). Real-module check: set `WORD_REAL_MODULES` to a folder with `KJV.zip`, `MHCC.zip` and `engwebp_usfm.zip` and run `./gradlew :core:modules:testDebugUnitTest --tests '*RealModulesTest'`.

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

## Circles

Small private groups (spouse, family, Bible study) in the play build; see `docs/circles-proposal.md` and the Firestore contract in `docs/circles-schema.md`. Entry points: Settings > Study tools > Circles, the "Your circles" card on Today, `word://circles`, and invite links `https://word.cor925.com/j/{cid}/{token}` (App Link, play manifest). `core:circles` holds the models, the contract mapping, `CirclesBackend` and the logic; the Firestore implementation is `app/src/play/.../FirestoreCirclesBackend.kt`; the foss build binds a no-op backend and shows "not available in this build". Needs Google sign-in; everything else works offline without an account.
