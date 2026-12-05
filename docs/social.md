# Friends (Play build): design

Friends need accounts, so this exists only in the **play** flavor (Firebase Auth + Firestore) and later on the web app.
The foss build keeps the link-based plan partners (`PlanShare`); it never talks to a server.

**Principle: nothing is shared by default.** A new friendship shows only that you are both on Word. Each person
chooses, per friend, what that friend may see or do. Firestore security rules (repo `Flexingg/cor925`,
`firestore.rules`) enforce every rule below, not just the UI.

Friends are a **Cor925 account** concept (shared by Word, Gauntlet, Nibl and Centsible later). What a friend may see
is granted **per app**: `grants.word.*`.

## Per-friend permissions (what *I* share with *this friend*), all default `false`

| key | the friend may | data used |
|---|---|---|
| (always) | see we are friends: name and photo | `profiles/{uid}` |
| `grants.word.progress` | see my streak, today's goal, chapters covered and current plan day | `users/{me}/apps/word/public/summary` |
| `grants.word.notes` | read my notes, except any tagged `#private` | `users/{me}/apps/word/notes` where `shared == true` |
| `grants.word.plans` | invite me to / join a reading plan together, see check-ins | `sharedPlans/{id}` |
| `grants.word.coedit` | be invited to write a note together (live) | `sharedNotes/{id}` |

The permissions are not symmetric: A may share progress with B while B shares nothing with A. To invite someone to a
plan or a shared note, the invitee must have granted that permission to the inviter. The app checks this and so do the
rules.

## Firestore layout

```
profiles/{uid}                    displayName, photoURL, friendCode, updated
friendCodes/{code}                uid, created                      (code: 8 chars, unambiguous alphabet, rotatable)
friendRequests/{fromUid}_{toUid}  from, to, fromName, fromPhoto, created
users/{uid}/friends/{friendUid}   since, name, photoURL, grants: {word: {progress, notes, plans, coedit}}
users/{uid}/apps/word/public/summary
                                  streak, longestStreak, todayMinutes, goalMinutes, goalMet, chaptersCovered,
                                  activeDays7, plan: {id, title, day, totalDays} | null, updated
users/{uid}/apps/word/notes/{id}  (existing) + shared: bool  (false when tagged #private or deleted)
sharedPlans/{id}                  ownerUid, members: [uid], invited: [uid], planId, planTitle, days: [[ref...]],
                                  startDate, progress: {uid: {day: true}}, created, updated
sharedPlans/{id}/checkins/{auto}  uid, day, text (<= 500), created
sharedNotes/{id}                  ownerUid, members: [uid], invited: [uid], title, bodyMd, rev, updatedBy, updated, created
sharedNotes/{id}/presence/{uid}   name, editing: bool, cursor: int, lastSeen
```

### Friend flow (no Cloud Functions; the project is on Spark)
1. Everyone signed in gets a `profiles/{uid}` and a `friendCodes/{code}` on first use of Friends.
2. **Invite:** share `https://word.cor925.com/f/{code}` (an App Link opens Word; without the app, the web page explains and
   links to Play), show a QR code, or type the code.
3. **Request:** the recipient of the link looks up `friendCodes/{code}` (a single `get`, never `list`) and creates
   `friendRequests/{me}_{them}`. Requesting yourself is refused. If the other person already requested you, the UI
   accepts straight away.
4. **Accept:** the recipient writes `users/{me}/friends/{them}` and `users/{them}/friends/{me}` (allowed only while a
   request `{them}_{me}` exists, and only with all grants false), then deletes the request. **Decline:** delete the request.
5. **Remove:** either person deletes both friend docs. Shared plans and notes stay with their remaining members.

### Rule sketch
- `profiles/{uid}`: get for any signed-in user (uids are not listable); write by the owner only; no list.
- `friendCodes/{code}`: get for signed-in users; create/delete only with `uid == request.auth.uid`; no list or update.
- `friendRequests/{id}`: create when `id == from + '_' + to`, `from == auth.uid`, `to != from`; read and delete by `from`
  or `to`; no update. Each person also lists their incoming/outgoing requests with `where('to'|'from', '==', me)`.
- `users/{uid}/friends/{fid}`: the owner reads and writes their own; `fid` may read `users/{uid}/friends/{fid}` (to see
  what was granted); `fid` may **create** it only if `friendRequests/{uid}_{fid}` exists, with every grant false;
  `fid` may **delete** it (unfriend).
- `function grants(owner, viewer, key)`: `exists(users/owner/friends/viewer)` and
  `get(...).data.grants.word[key] == true`.
- `users/{uid}/apps/word/public/summary`: read if owner or `grants(uid, auth.uid, 'progress')`; write by the owner.
- `users/{uid}/apps/word/notes/{id}`: existing owner rules, plus read for a friend when
  `grants(uid, auth.uid, 'notes') && resource.data.shared == true`. Friends query with `where('shared', '==', true)`.
- `sharedPlans/{id}`: create by the owner with `members == [auth.uid]`; read by members and invitees; an invitee may move
  themselves from `invited` to `members` (or decline); a member may change only `progress[auth.uid]` and `updated`;
  adding someone to `invited` requires `grants(invitee, auth.uid, 'plans')`. Check-ins: members create their own, and
  all members read them.
- `sharedNotes/{id}`: the same membership model; members may update `title`, `bodyMd`, `rev`, `updatedBy` and `updated`;
  inviting needs `grants(invitee, auth.uid, 'coedit')`. Presence: each member writes only their own doc.
- Size limits on every text field. Everything not listed is denied.

## Android (play flavor)

- A `SocialBackend` interface with the Firestore implementation in the play source set and a no-op in foss, like
  `SyncBackend`. Foss hides every Friends entry point.
- **Friends screen** (Settings, plus a people icon on Today), with sections:
  - your code and link, with Share and a QR code
  - pending requests (Accept / Decline)
  - friends
- **Friend detail:**
  - their name and photo
  - **"What {name} can see"**: four switches (Progress, Notes, Read plans together, Write notes together), all off by
    default, with one-line explanations
  - what they share with you: their progress card if granted, and a read-only notes list if granted
  - Remove friend
- **Progress summary:** written when the habit engine updates (debounced, at most every few minutes) and only when at least
  one friend has the progress permission.
- **Note `shared` flag:** computed in the Firestore mapping as `!deleted && "private" !in tags`, so no Room change is
  needed. The web app's note writes must set it too.
- **Reading plans together:**
  - "Read with a friend" on a plan, for friends who allow it
  - their daily check-marks next to yours
  - check-ins in a short thread
  - the foss link-based partners stay
- **Writing notes together (live):** a shared note opens in the normal editor with a "Shared with Anna" banner.
  - Edits sync live through snapshot listeners.
  - Concurrent edits are merged with a 3-way text merge (diff-match-patch, Apache-2.0) against the last-synced base,
    writing with a transaction on `rev`.
  - Presence shows who is editing.
- **App Link** `https://word.cor925.com/f/{code}` opens the add-friend flow. `assetlinks.json` is already published for
  word.cor925.com.

## Account deletion
cor925.com/delete-account and the in-app delete must also remove:
- profile, friend code, both sides of every friendship and all requests
- membership in shared plans and notes, deleting those you own when no other member remains

## Play Console
The Data safety form must change before release: data becomes visible to other users at the user's request (notes and
progress shared with friends). Update it and mention friends in the privacy policy.
