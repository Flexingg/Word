# Next batch: Circles (family, spouse and Bible-study groups)

Status: **approved 2026-12-08** (Blaze later: Plan A now, built so push can be added; invite link only; no kids' view; full web support). It replaces the public friends design in `social.md`
(friend codes, requests and spam handling are no longer needed).

The app is now for family and friends, not the public. So the design assumes you trust the people in a group,
it optimizes for studying together, and it drops anything that only matters to the Play Store review.

---

## 0. Foundations

| # | Change | Why |
|---|---|---|
| F1 | **One build.** CI ships only the Firebase (play) build. The foss flavor still compiles but is no longer released. | Ends "works in one build, not the other" bugs. |
| F2 | **Updates through Play internal testing** (up to 100 people, no review). GitHub Nightly stays for your own testing. | Automatic updates for family without Obtainium. |
| F3 | **Sign-in is needed for Circles only.** Reading, notes and prayers still work offline with no account. | Keeps the app usable by anyone who doesn't want an account. |
| F4 | **The Firestore rules are rewritten around circles.** The old friends rules are removed, each rule has tests, and they are deployed with this batch. | Security comes from the server, not the app. |

## 1. Circles: the core idea

A **circle** is a small group of people, such as "Us" (you and your wife), "Randall family", or "Tuesday night study".
You can be in any number of circles.

- **Joining by invite link.** You create a circle and get a link (`word.cor925.com/j/<token>`) to share by text
  or as a QR code. The person signs in with Google and is in. Links expire after 7 days or can be revoked, and the
  owner can remove a member.
- **Roles.** The owner (or owners) can invite, remove members and rename the circle. Members do everything else.
- **What you share with each circle.** These are per circle, not per person, because that matches how a family or
  study group actually works:
  - **Progress** (streak, today's reading, plan day). Default: on.
  - **Highlights** in the circle's reader layer. Default: off.
  - **Memory-verse activity.** Default: off.
  - Notes and prayers are never shared automatically. You choose each one ("Share to circle…").
  - **"Us" preset for couples:** creating a 2-person circle offers "Share everything" as one switch.
- **Circle home screen:** members, their progress, the active study, the prayer list and recent activity.

## 2. Group Bible study

| # | Feature | Details |
|---|---|---|
| S1 | **Studies** | A circle can have one or more studies: a title, plus a schedule of passages ("Romans 1, week 1"). Each passage gets a study page with the passage, discussion questions, shared notes and everyone's margin notes for that passage. |
| S2 | **Live shared notes** | A note in a circle can be edited by every member at the same time. It shows who is editing, merges edits as you type (3-way merge, no lost words), works offline and merges on reconnect. Wiki links and verse links work as in personal notes. |
| S3 | **Discussion questions** | The leader (or anyone) adds questions to a passage. Members answer under each question, threaded, with answers synced live. |
| S4 | **"Follow me" mode** | During a meeting the leader turns on Follow. Members' readers jump to the leader's passage and verse, and their highlight shows. Members can step away and tap "Back to leader". |
| S5 | **Circle highlights layer** | In the reader, a toggle shows highlights and margin notes from circle members who share them, colored per person. |
| S6 | **Share a verse** | From the verse menu: "Share to circle…" with an optional comment. It appears in the circle's activity and as a card in the study page. |
| S7 | **Plans together** | A circle runs a reading plan together: everyone's day, "caught up" badges, and a short reflection per day visible to the circle. |
| S8 | **Meeting notes** | A one-tap "Meeting notes" note per session, live-shared, linked to that week's passage. |

## 3. Prayer

| # | Feature | Details |
|---|---|---|
| P1 | **Circle prayer list** | Requests belong to a circle: text, who it's for, author and date. Members can add requests. |
| P2 | **"I prayed"** | A tap records that you prayed today. The request shows "Prayed by Sarah, Mom · 3 today". |
| P3 | **Updates and answered** | The author (or anyone) posts updates. "Answered" moves it to an Answered list with a praise note, and the history is kept. |
| P4 | **Share an existing prayer** | Your personal prayers can be shared into a circle (it copies them and links back). Personal prayer groups stay as they are. |
| P5 | **Reminders** | The existing prayer reminders can include a circle's list ("Pray for the family list at 9pm"). |
| P6 | **Private requests** | A request can be marked "Just us" in a couples circle, or shared to all circles at once. |

## 4. Family and couples touches

| # | Feature | Details |
|---|---|---|
| C1 | **Activity on Today** | A short "Your circles" card: "Mom finished John 3 · New prayer request from Sarah · Study notes updated". |
| C2 | **Encourage** | A one-tap "🙏 / ❤️ / Amen" reaction on activity, readings and prayer updates. |
| C3 | **Couples devotion** | In "Us": a shared daily devotion journal (one live note per day, auto-created), and "Pray for each other" requests. |
| C4 | **Memory verses together** | A circle verse of the week: everyone gets the card, and shows who has it memorized. |

## 5. Notifications

There are no server push notifications without Cloud Functions, which need the Firebase **Blaze** plan. Blaze is
pay-as-you-go: for a family-sized app it is realistically $0/month, but it needs a card on file.

- **Plan A (no Blaze):**
  - While the app is open, everything is live (Firestore listeners).
  - In the background, a check every ~30 minutes shows local notifications, such as "New prayer request in Family"
    or "Sarah edited Study notes".
  - Follow-me and live notes only work while the app is open, which is expected.
- **Plan B (Blaze):**
  - Real pushes within seconds: a new request, someone starts Follow-me, @mentions.
  - It also lets us host APKs and add Cloud Functions for clean-up, such as removing a member everywhere.

**Decided:** Plan A now. Blaze is coming later, so every event that should push is written as an `activity` doc that a future Cloud Function can fan out to FCM without app changes.

## 6. Web (word.cor925.com)

Full parity wherever a browser can do it: circles (create, join by link, members, sharing), prayer lists, live
shared notes, studies and questions, plans together, activity and reactions, the couples journal, the verse of the
week, and Follow-me (follow the leader in the web reader, or lead from it). Background notifications are Android-only.

## 7. Clean-up

- Remove the friends design, friend codes and requests from the rules and docs (`social.md` is replaced by this document).
- The Data safety form and public privacy policy become low priority. They stay accurate, but are no longer a blocker.
- The delete-account page also removes circle membership.

## 8. Data model (Firestore)

```
circles/{cid}                    name, owners[], members[], created, kind ("couple" | "group")
circles/{cid}/members/{uid}      displayName, photo, shares {progress, highlights, memory}, joined
circles/{cid}/invites/{token}    createdBy, expires   (joining = proving you hold the token)
circles/{cid}/prayers/{pid}      text, forWhom, author, answered, prayedBy {uid: day}, updated
circles/{cid}/prayers/{pid}/updates/{uid_ts}
circles/{cid}/notes/{nid}        title, body, rev, updatedBy, studyId?, passage?   (live co-edit)
circles/{cid}/notes/{nid}/presence/{uid}
circles/{cid}/studies/{sid}      title, schedule [{passage, week}], follow {uid, verse, at}
circles/{cid}/studies/{sid}/questions/{qid}  (+ answers/{aid})
circles/{cid}/activity/{eid}     type, uid, ref, at, reactions {uid: emoji}  (kept 60 days)
circles/{cid}/progress/{uid}     streak, today, planDay   (written by each member's app)
circles/{cid}/highlights/{uid}   compact per-member layer (only when shared)
```

Rules: only members read anything in a circle; each member writes only their own progress, presence, highlights
and "prayed" marks; only owners invite or remove. Every case has a rules test.

## 9. Build order

1. **Circles core:** create, invite link, join, members, per-circle sharing, rules and tests, and the circle home screen.
2. **Prayer lists:** P1–P4, plus activity (C1, C2).
3. **Live shared notes:** S2 and presence, then meeting notes (S8) and the couples devotion journal (C3).
4. **Studies:** S1, S3, S6, then plans together (S7).
5. **Reader layer and Follow-me:** S5, S4.
6. **Background notifications** (Plan A), C4, P5, P6.
7. **Web:** prayer lists and shared notes.
8. **One build in CI** (F1) and clean-up (section 7), done alongside.

Each step ships to Nightly when done, so you and your wife can test as it lands.

Exact field contract: [circles-schema.md](circles-schema.md).
