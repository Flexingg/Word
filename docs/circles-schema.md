# Circles: data contract

This document is the single source of truth for the shape of Circles data. It is shared by the Android app
(`feature/circles`, `core/circles`), the web app (`web/src/features/circles`) and the Firestore rules
(`cor925/firestore.rules`). If any of them needs a change, change this file first.

Conventions:
- All times are Firestore `Timestamp`s written with `serverTimestamp()` unless marked `millis` (a client epoch-ms number).
- IDs are random 20-character Firestore auto-IDs unless stated.
- `uid` is the Firebase Auth uid.
- `VerseId` is the app's packed integer `book*1_000_000 + chapter*1_000 + verse`, the same encoding already used by
  notes and highlights sync.
- Text caps are enforced by the rules (see the per-field notes). The client trims to the caps before writing.

## Circle

`circles/{cid}`

| field | type | notes |
|---|---|---|
| `name` | string ≤ 60 | |
| `kind` | `"couple"` \| `"group"` | "couple" only offers the "Share everything" preset; it adds no other rules |
| `owners` | string[] ≤ 5 | uids; always a subset of `members` |
| `members` | string[] ≤ 50 | uids; the clients query with `where('members','array-contains', uid)` |
| `created` | timestamp | |
| `updated` | timestamp | |
| `lastJoin` | map `{uid, token}` | only written when a member joins (see Join) |
| `verseOfWeek` | map? `{start: VerseId, end: VerseId, setBy: uid, at: timestamp}` | C4 |

- **Create:** the creator is the sole owner and member. `members/{uid}` is created in the same batch.
- **Update by an owner:** `name`, `verseOfWeek`, `owners` (only to promote or demote members), and `members`
  (only to remove others).
- **Update by a member:** `verseOfWeek`, and leaving (`members` minus self, and `owners` minus self if they are an owner,
  as long as another owner remains or they are the last member).
- **Delete:** only when the caller is the last member. Subcollections are deleted by the client first.

## Membership

`circles/{cid}/members/{uid}`. A member writes only their own doc; owners may delete anyone's doc when removing
that member.

| field | type | notes |
|---|---|---|
| `displayName` | string ≤ 60 | from the Google account; editable |
| `photoUrl` | string ≤ 500 \| null | |
| `shares` | map `{progress: bool, highlights: bool, memory: bool}` | defaults: progress `true`, the others `false`; the "couple" preset sets all `true` |
| `joined` | timestamp | |
| `token` | string? | the invite token used to join; not present for the creator |

## Invites

`circles/{cid}/invites/{token}`. `token` is 32 URL-safe random characters, the doc id.

| field | type |
|---|---|
| `createdBy` | uid (must be an owner) |
| `expires` | timestamp, at most 30 days ahead (the default is 7) |
| `created` | timestamp |

- **Link:** `https://word.cor925.com/j/{cid}/{token}`. Android handles it with an App Link (autoVerify); the web
  app handles it with a route.
- **Read:** anyone signed in may `get` an invite by its exact path. Knowing the token is the proof. Nobody can
  list invites except owners.
- **Revoke:** an owner deletes the invite.
- **Join (one batch):**
  1. Create `members/{me}` with `token`.
  2. Update `circles/{cid}`:
     - `members: arrayUnion(me)`
     - `lastJoin: {uid: me, token}`
     - `updated`

  The rules allow this from a non-member only when `invites/{token}` exists and is unexpired, and the diff adds
  exactly `me`.

- **Preview before joining:** the circle doc is not readable by non-members. So the invite also stores
  `circleName` (string ≤ 60) and `inviterName` (string ≤ 60), which are shown on the join screen.

## Progress

`circles/{cid}/progress/{uid}` is written only by that member, and only while `shares.progress` is true. It is
deleted when the member turns sharing off.

| field | type |
|---|---|
| `streak` | int |
| `todayDone` | bool |
| `todayLabel` | string ≤ 80 (for example "John 3" or "Plan day 12") |
| `planName` | string ≤ 80 \| null |
| `planDay` | int \| null |
| `updated` | timestamp |

## Highlights layer

`circles/{cid}/highlights/{uid}` is written only by that member, only while `shares.highlights` is on.

| field | type | notes |
|---|---|---|
| `items` | map `{"<start>-<end>": "<color>"}` | at most 3000 entries; color names are as in personal highlights |
| `margin` | map `{"<VerseId>": "<text ≤ 280>"}` | short margin notes the member chose to show; at most 500 entries |
| `updated` | timestamp | |

## Prayer

`circles/{cid}/prayers/{pid}`

| field | type | notes |
|---|---|---|
| `text` | string ≤ 2000 | |
| `forWhom` | string ≤ 80 \| null | |
| `author` | uid | equals the creator |
| `authorName` | string ≤ 60 | |
| `private` | bool | in a couple circle this is just a label ("Just us"); visibility is the same, since the circle is the boundary |
| `answered` | timestamp \| null | |
| `praise` | string ≤ 1000 \| null | the note added when it was answered |
| `prayedBy` | map `{uid: "YYYY-MM-DD"}` | each member writes only their own key (the local date of the last "I prayed") |
| `prayedCount` | int | +1 per "I prayed" tap, updated with `increment(1)` in the same write |
| `sourceId` | string? | the id of the personal prayer this was shared from (P4) |
| `created`, `updated` | timestamp | |

- Any member can create a prayer. Text and `forWhom` can be edited by the author only. `answered` and `praise`
  can be set by any member. A prayer can be deleted by its author or an owner.

`circles/{cid}/prayers/{pid}/updates/{autoId}` holds `text` (≤ 1000), `author`, `authorName` and `created`. Any
member can create one; only the author can edit or delete it.

## Shared notes (live)

`circles/{cid}/notes/{nid}`

| field | type | notes |
|---|---|---|
| `title` | string ≤ 200 | |
| `body` | string ≤ 200 000 | Markdown, in the same dialect as personal notes |
| `rev` | int | +1 on every write; the rules require `rev == resource.rev + 1` |
| `updatedBy` | uid | must equal the caller |
| `kind` | `"note"` \| `"meeting"` \| `"journal"` \| `"answer"` | `journal` is the couples devotion (C3), one per day, id `journal-YYYY-MM-DD`; `answer` is not used here (answers live under questions) |
| `studyId` | string? | |
| `passage` | map? `{start, end}` VerseIds | |
| `bookRef` | map? `{bookId, bookTitle, section, sectionTitle, start, end, quote?}` | `bookId` ≤ 128, titles ≤ 200, `section`/`start`/`end` ≥ 0, `quote` ≤ 500 |
| `day` | `"YYYY-MM-DD"`? | for journal and meeting notes |
| `created`, `updated` | timestamp | |

**Write algorithm (both clients):**
- The client keeps `base` (the body at the last synced `rev`) and `local` (the editor text).
- To save, it runs a transaction:
  1. Read the doc.
  2. If `doc.rev == baseRev`, write `local`.
  3. Otherwise, run a diff-match-patch 3-way merge: `patch_apply(patch_make(base, local), doc.body)`.
  4. Write the merged text with `rev = doc.rev + 1`.
- Saves are debounced to 600 ms while typing.
- Remote snapshots that arrive while the user is typing are merged the same way into the editor, keeping the cursor
  position through the patch mapping.

`circles/{cid}/notes/{nid}/presence/{uid}` holds `name`, `editing` (bool) and `at` (timestamp). Each member writes
only their own presence doc. Clients write it every 20 s while the editor is open and delete it on close. A doc
older than 60 s counts as gone.

## Studies

`circles/{cid}/studies/{sid}`

| field | type |
|---|---|
| `title` | string ≤ 120 |
| `description` | string ≤ 2000 |
| `bookId` | string? ≤ 128 |
| `bookTitle` | string? ≤ 200 |
| `schedule` | list ≤ 200 of maps `{start: VerseId, end: VerseId, label: string ≤ 80, week: int?, bookId?: string, section?: int}` |
| `current` | int (index into `schedule`) |
| `follow` | map? `{uid, name, start?: VerseId, end?: VerseId, verse?: VerseId?, bookId?: string, section?: int, block?: int, at: timestamp}`; null when nobody is leading |
| `createdBy` | uid |
| `created`, `updated` | timestamp |

- Any member may create or edit a study. Only the person who leads (`follow.uid`) changes `follow`, except that
  anyone may set it when it is null or older than 2 hours. Anyone may clear it.
- **Follow-me:** the leader writes `follow` on every passage or verse change (throttled to 1 per 2 s). Followers
  subscribe with a snapshot listener.

`circles/{cid}/studies/{sid}/questions/{qid}`

| field | type |
|---|---|
| `text` | string ≤ 1000 |
| `index` | int (the schedule entry it belongs to) |
| `author`, `authorName` | |
| `order` | number (for drag reordering) |
| `created` | timestamp |

`.../questions/{qid}/answers/{aid}` holds `text` (≤ 4000), `author`, `authorName`, `created` and `updated`. Any
member can create one; only the author can edit or delete it.

## Books (imported EPUB / TXT shared to circle)

`circles/{cid}/books/{bookId}`

| field | type | notes |
|---|---|---|
| `title` | string ≤ 200 | |
| `author` | string ≤ 200 | |
| `language` | string ≤ 32 | |
| `about` | string ≤ 4000 | |
| `format` | string ≤ 32 | `"epub"` \| `"markdown"` \| `"txt"` |
| `contentHash` | string ≤ 128 | |
| `sectionCount` | int ≥ 1 | |
| `toc` | list ≤ 500 of maps `{idx: int, level: int, title: string ≤ 200}` | |
| `addedBy` | uid | equals the creator |
| `addedByName` | string ≤ 60 | |
| `created`, `updated` | timestamp | |

- Any member may read or add a book (`addedBy == me`). Only the creator or an owner may delete a book.

`circles/{cid}/books/{bookId}/chapters/{idx}` (doc id is `string(idx)`):

| field | type | notes |
|---|---|---|
| `idx` | int ≥ 0 | |
| `level` | int ≥ 1 | |
| `title` | string ≤ 200 | |
| `text` | string ≤ 200 000 | `Mk`-encoded blocks separated by `\n`, so line `i` (1-based `i+1`) is block `i+1` |
| `updated` | timestamp | |

`circles/{cid}/books/{bookId}/highlights/{uid}` is written only by `uid == me()`, only while `shares.highlights` is true; size < 900 KB.

| field | type | notes |
|---|---|---|
| `items` | map ≤ 3000 `{"<section>:<start>-<end>": "<color>"}` | |
| `margin` | map ≤ 500 `{"<section>:<block>": "<text ≤ 280>"}` | |
| `updated` | timestamp | |

## Cross-references

`circles/{cid}/crossRefs/{xrefId}`

| field | type | notes |
|---|---|---|
| `sourceKind`, `targetKind` | `"bible"` \| `"book"` | |
| `sourceBookId`, `targetBookId` | string? ≤ 128 | required when kind is `"book"` |
| `sourceSection`, `targetSection` | int? ≥ 0 | |
| `sourceStart`, `sourceEnd`, `targetStart`, `targetEnd` | int ≥ 0 | VerseId or 1-based block index (`0` = chapter) |
| `sourceLabel`, `targetLabel` | string? ≤ 200 | |
| `note` | string ≤ 500 | |
| `author` | uid | equals the creator |
| `authorName` | string ≤ 60 | |
| `created`, `updated` | timestamp | |

- Any member may read or create (`author == me`). Only the author or an owner may update/delete.

## Plans together

`circles/{cid}/plans/{planId}`

| field | type | notes |
|---|---|---|
| `planRef` | string | the built-in plan id, or `custom:<id>` |
| `name` | string ≤ 120 | |
| `days` | list ≤ 1000 of strings | each is a day's readings encoded as `"start-end;start-end"` with VerseIds (no nested arrays) |
| `startDate` | `"YYYY-MM-DD"` | |
| `progress` | map `{uid: {day: int, updated: timestamp}}` | each member writes only their own key |
| `createdBy` | uid | |
| `created`, `updated` | timestamp | |

`.../plans/{planId}/reflections/{uid_day}` holds `day` (int), `text` (≤ 2000), `author`, `authorName` and `created`.

## Activity

`circles/{cid}/activity/{autoId}` is written by the client that performed the action. Any member can create
one, only with `uid == me`, and it is never edited except for `reactions`.

| field | type |
|---|---|
| `type` | `"joined"` \| `"prayer"` \| `"prayerUpdate"` \| `"answered"` \| `"note"` \| `"study"` \| `"follow"` \| `"verse"` \| `"plan"` \| `"reading"` \| `"verseOfWeek"` \| `"book"` \| `"crossRef"` |
| `uid`, `name` | the actor |
| `ref` | string? (the path of the related doc) |
| `summary` | string ≤ 200 (rendered as is) |
| `verse` | map? `{start, end, comment ≤ 500}` (for `"verse"`, the S6 share) |
| `bookQuote` | map? `{bookId, bookTitle, section, sectionTitle, start, end, quote ≤ 500, comment ≤ 500}` |
| `reactions` | map `{uid: "🙏" \| "❤️" \| "🙌" \| "amen"}`; each member writes only their own key |
| `at` | timestamp |

- **When to write each type** (both clients must do this, because notifications and the future push are driven by activity):
  - `joined`, `prayer`, `prayerUpdate`, `answered`, `verse`, `verseOfWeek`, `book` and `crossRef`: on the action.
  - `note`: when a shared note is created (meeting and journal notes included), and on a member's first save to a note
    after 60 minutes without saving it. `ref` is the note path.
  - `study`: when a study is created. `follow`: when a member starts leading (not on each move). `plan`: when a circle
    plan starts.
  - `reading`: not written yet, because progress already shows it.
- Clients show the last 50 activity docs. Activity docs older than 60 days are deleted opportunistically by any
  member's client: on opening a circle, at most 50 per run.
- Future Blaze: a Cloud Function `onCreate(activity)` sends pushes. No client change is needed.

## Account deletion

For each circle the user is in:
1. Delete their `members`, `progress`, `highlights`, book `highlights` and presence docs.
2. Remove their `prayedBy` and `reactions` keys where feasible. These are best-effort.
3. Leave the circle. If they are the last member, delete the circle and all its subcollections.

Their prayers, notes and answers stay with the circle, and they are shown as written by "Former member".
