# Word on Google Play: console runbook

Everything to paste into Play Console for **Word** (`com.cor925.word`). The listing text and images live in
`fastlane/metadata/android/en-US/` (F-Droid reads the same folder).

## 0. Builds

| What | Where |
|---|---|
| App bundle (.aab) | GitHub → Releases → **Nightly** (`word-play-<ver>.aab`), once the signing secrets are set. Tag `vX.Y.Z` for a named release. |
| Version code | CI uses the workflow run number, so every build is higher than the last. The first local bundle was code 1 (0.1.0). |
| Signing | Upload key = `~/.config/word-release/word-release.jks`. Google re-signs with the **app signing key** (Play App Signing). |

After the first upload, copy **Setup → App signing → App signing key certificate** SHA-1 and SHA-256 into
Firebase (project `cor-1-9-25` → Project settings → Android app `com.cor925.word` → Add fingerprint).
Without them, Google sign-in fails for installs from Play. The upload key's fingerprints are already registered.

## 1. Create app

- App name: **Word: Bible, Audio & Prayer**
- Default language: English (United States)
- App or game: **App** · Free or paid: **Free**
- Declarations: Developer Program Policies ✔, US export laws ✔

## 2. Store listing (Grow → Store presence → Main store listing)

| Field | Value |
|---|---|
| App name | `title.txt` (27/30) |
| Short description | `short_description.txt` (74/80) |
| Full description | `full_description.txt` |
| App icon | `images/icon.png` (512×512) |
| Feature graphic | `images/featureGraphic.png` (1024×500) |
| Phone screenshots | 2–8 images in `images/phoneScreenshots/` (see below) |
| Category | **Books & Reference** |
| Tags | Bible, Books & reference, Lifestyle |
| Email | support@cor925.com (must be a working inbox) |
| Website | https://cor925.com |
| Privacy policy | https://cor925.com/privacy |

**Screenshots to take** (on the phone: power + volume down, portrait, 1080p or higher; light theme reads best):
1. Today: goal ring, streak and the Continue card
2. Reader: a chapter with a highlight
3. Word study: a tapped word's Hebrew/Greek sheet
4. Listen: mini player with follow-along
5. Prayer list
6. Plans or Progress

## 3. App content (Policy → App content)

**Privacy policy:** https://cor925.com/privacy

**Ads:** No, the app does not contain ads.

**App access:** "All or some functionality is restricted" → Instructions: *"Sign-in is optional. Everything
except cloud sync works without an account. To test sync, tap Settings → Account → Sign in with Google and use any
Google account."* No credentials are needed.

**Content rating** (IARC questionnaire): category **Reference, News, or Educational**. Answer **No** to violence,
sexuality, language, controlled substances, gambling, user interaction/sharing (users cannot talk to each other),
location sharing and digital purchases. Expected result: **Everyone / PEGI 3**.

**Target audience:** **13–15, 16–17, 18+**. Don't tick under-13, which would bring in the Families policy.
"Appeals to children?": No.

**News app:** No. **Health app:** No. **Financial features:** none. **Government app:** No.

**Data safety:**

| Question | Answer |
|---|---|
| Collects or shares required user data types? | **Yes** |
| All data encrypted in transit? | **Yes** |
| Way to request deletion? | **Yes** (in app: Settings → Account → Delete account; web: https://cor925.com/delete-account) |
| Account creation method | **OAuth (Sign in with Google)**. Account deletion URL: https://cor925.com/delete-account |

Data types, all **Collected**, **not shared**, **optional** (only when the user signs in), purpose **App functionality** + **Account management**:

| Category | Type | Notes |
|---|---|---|
| Personal info | **Name** | From Google sign-in |
| Personal info | **Email address** | From Google sign-in |
| Photos and videos | — | Not collected. The profile photo is a URL, and slide scans are read on device. |
| App activity | **Other user-generated content** | Notes, highlights, bookmarks, prayers, plans |
| App activity | **App interactions** | Reading/listening sessions, chapter progress, milestones |
| Audio | — | Not collected. Dictation runs through the phone's speech service, and no audio reaches us. |
| Location, contacts, financial, health, messages, device IDs | — | Not collected |

"Is data processed ephemerally?": No (it's stored so it can sync). Not shared: Firebase is a service provider, which
Play doesn't count as sharing.

**Religious beliefs:** Play lists "Religious or political beliefs" under Personal info. Word doesn't ask for
it, and notes/prayers are covered by "Other user-generated content". If a reviewer pushes back, also tick
*Religious or political beliefs* with the same settings (collected, optional, not shared, app functionality).

## 4. Testing

1. **Internal testing** (no review wait, up to 100 people): Testing → Internal testing → Create release → upload
   the .aab → add a tester list. Testers open the opt-in link, then install from Play. Use this to confirm Play-signed
   Google sign-in works after the fingerprints are in Firebase.
2. **Closed testing** (needed for production on a personal account): at least **12 testers opted in for 14
   days in a row**. Promote the internal build to closed testing, add the testers' Gmail list, and send them the
   opt-in link. Testers must stay opted in; ask them to open the app a few times and leave feedback (Play asks
   about this).
3. **Apply for production** (Dashboard) after 14 days. The questions cover how testers were recruited, what
   feedback changed, and why the app is ready. Keep a short log of tester feedback while the test runs.

## 5. Before production

- [ ] App signing SHA-1/SHA-256 added to Firebase
- [ ] support@ and privacy@cor925.com receive mail
- [ ] Screenshots uploaded
- [ ] Data safety, content rating, target audience, ads and app access all show ✔ in App content
- [ ] 12+ testers × 14 days
