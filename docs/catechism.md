# Catechism memory

This is the design and data contract for catechisms. The Android app, the web app and the Firestore rules all
follow it, and it extends [circles-schema.md](circles-schema.md).

## What it does

- **Write catechisms in the app.** Each one has a title, a description and numbered question/answer items.
  - Answers are Markdown in the same dialect as notes. Bible references in an answer ("Rom 3:23", "Ps 73:25–26",
    "1 Cor 10:31") are detected automatically and become tappable verse links. Tapping one opens a sheet with the
    verse text, plus "Open in reader" and "Memorize this verse".
  - You can also import or export a catechism as a Markdown file (format below), so a long catechism can be typed
    on a computer.
- **Memorize them with the existing memory system** (FSRS plus progressive cloze). Each item can become a memory
  card, and catechism cards are reviewed alongside verse cards. A filter lets you review only one catechism.
  - The card front is "Q1. What is the chief end of man?".
  - The back is the answer, hidden progressively through the same cloze stages as verses (stages 0 to 4).
  - Verse references in the answer always stay visible, as hints.
- **Recite mode:** run through the catechism in order (Q1, Q2 and on), reveal each answer, and mark yourself
  right or wrong. Mistakes feed into the memory cards' scheduling as a "Hard" rating. This is the classic family
  drill at the dinner table.
- **Share with a circle:**
  - **Publish to a circle:** members see the catechism and tap "Learn this", which copies it into their own
    catechisms and creates their cards. If the publisher edits it later, members get a "Catechism updated, apply?"
    prompt.
  - **Question of the week:** set from the catechism or the circle home. It shows on the circle home and the Today
    card, like the verse of the week.
  - **Progress:** while a member's `shares.memory` is on, their circle progress shows "Q1–12 memorized" for each
    catechism.

## Markdown format (import and export)

```markdown
# Westminster Shorter Catechism
Optional description paragraph(s).

## 1. What is the chief end of man?
Man's chief end is to glorify God (1 Cor 10:31), and to enjoy him forever (Ps 73:25–26).

## 2. What rule hath God given to direct us how we may glorify and enjoy him?
The Word of God, which is contained in the Scriptures of the Old and New Testaments (2 Tim 3:16; Eph 2:20),
is the only rule to direct us how we may glorify and enjoy him (1 John 1:3–4).
```

- `#` is the title. Each `## <number>. <question>` starts an item, and its body is the answer. The number is
  optional; when it is missing, items are numbered in order.
- An unrecognised file imports what it can and reports how many items it found.
- On re-import into an existing catechism, items are matched by number. Changed items are updated, and their
  memory cards keep their review history.

## Data

### Local (Room, the user database)

| table | columns |
|---|---|
| `catechisms` | `id` TEXT PK (UUID), `title`, `description`, `source_circle` TEXT?, `source_id` TEXT?, `source_rev` INT?, `created`, `updated`, `deleted` |
| `catechism_items` | `catechism_id` FK, `item_id` TEXT (UUID, stable across edits), `number` INT, `question` TEXT, `answer_md` TEXT, `position` INT; PK (`catechism_id`, `item_id`) |
| `memory_cards` (existing) | **new columns:** `kind` TEXT NOT NULL DEFAULT `'verse'` (`'verse'` \| `'catechism'`), `catechism_id` TEXT?, `item_id` TEXT?. For catechism cards, `verse_start` and `verse_end` are 0. |

The migration adds the tables and columns, and the sync triggers (see `SyncSchema`) for `catechisms`.
`catechism_items` changes are queued under the parent catechism's doc, like `note_tags` and notes.

### Cloud: personal sync

`users/{uid}/apps/word/catechisms/{id}`, with the standard sync envelope (`created`, `updated`, `deleted`) plus:

| field | type |
|---|---|
| `title` | string ≤ 200 |
| `description` | string ≤ 4000 |
| `items` | list ≤ 500 of maps `{id, n: int, q: string ≤ 1000, a: string ≤ 8000}` |
| `source` | map? `{circle, id, rev}` |

`memoryCards` docs gain optional `kind` (`"verse"` \| `"catechism"`), `catechismId` and `itemId`. A doc without
`kind` is a verse card.

### Cloud: circles

`circles/{cid}/catechisms/{catId}`

| field | type | notes |
|---|---|---|
| `title`, `description`, `items` | as above | |
| `rev` | int | +1 per publish of an update |
| `publishedBy`, `publishedByName` | | |
| `created`, `updated` | timestamp | |

- Any member may publish. Only the publisher or an owner may update or delete.
- A `"catechism"` activity is written on publish (the summary is "Randall shared the Westminster Shorter
  Catechism"), and on a significant update.
- The circle doc gains `catechismOfWeek: {catechismId, itemId, n, q, setBy, at}?`. It is a snapshot of the
  question, so the home screen doesn't need another read.
- `circles/{cid}/progress/{uid}` gains `catechisms: map {catId: memorizedCount}`. The keys are circle catechism
  ids; the count is cards in the review state with stability ≥ 21 days, the same "memorized" test as verses.
- The activity type list gains `"catechism"` and `"catechismOfWeek"`.
