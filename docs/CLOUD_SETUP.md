# Cloud sync, accounts and backup: setup

The app can keep notes in step across devices and keep a cloud backup, using a Firebase project you own. Until the
project's `google-services.json` is added the app builds and runs normally and the Account screen says sync is not
set up.

It needs only the free **Spark** plan: Authentication (email and password) and Firestore. No billing card, no Cloud
Functions, no Cloud Storage.

## 1. Create the project

1. Go to <https://console.firebase.google.com> and sign in with a Google account.
2. **Create a project** (any name, for example `Word`). Google Analytics is not needed; turn it off.

## 2. Register the Android app

1. On the project's home page choose the Android icon (**Add app**).
2. **Android package name:** `app.word.bible` (exactly).
3. Nickname: anything. **SHA-1:** leave blank (only needed for Google sign-in, which this does not use).
4. **Register app**, then **Download google-services.json**. Keep that file; skip the remaining "add the SDK" steps,
   they are already done.

## 3. Turn on email sign-in

**Build > Authentication > Get started > Sign-in method > Email/Password > Enable** (leave "Email link" off) > **Save**.

## 4. Create the database and set its rules

1. **Build > Firestore Database > Create database.**
2. Pick the location closest to you. **It cannot be changed later.**
3. Choose **Production mode**, then **Enable**.
4. Open the **Rules** tab, replace everything with the rules below, and press **Publish**.

```
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    // Everything lives under users/{uid}. A signed-in user can read and write only their own.
    match /users/{uid}/{document=**} {
      allow read, write: if request.auth != null && request.auth.uid == uid;
    }
  }
}
```

Without these rules the database refuses everything and the Account screen shows
"The cloud refused the sync. Check the Firestore rules".

## 5. Give the build the config file

Pick one:

- **Commit it.** Put the file at `app/google-services.json` and commit it. It holds identifiers, not secrets: the
  project can only be used by people who pass the rules above. This is the simplest.
- **Or use a GitHub secret.** Base64 the file (`base64 -w0 google-services.json`) and save it as the repository
  secret `GOOGLE_SERVICES_JSON_BASE64`. The workflow writes the file during the build.

## 6. Check it works

1. Install a new build, open **Settings > Account & sync**, choose **Create account**.
2. Make a note. In the Firebase console, **Firestore Database > Data** should show `users > {id} > notes`.
3. Sign in on a second device with the same account: the note appears.
4. **Back up now** should add `users > {id} > backup`.

## How it behaves

- **Sync is per note, latest edit wins.** If the same note is edited on two devices before they meet, the later edit
  is kept. A deletion is an edit and reaches the other devices.
- **Offline is fine.** Everything is saved locally first; changes are sent when the phone is online again. Sync runs
  while the app is open.
- **Backup** is one snapshot of everything (notes, highlights, bookmarks, reading history, plans, settings), replaced
  each time. Automatic backup runs about once a day when the app is opened while signed in.
- **Signing in uploads this phone's notes** to the account and brings the account's notes here. Signing out keeps all
  notes on the phone and stops syncing.
- **Deleting the account** removes the account, every synced note and the backup from the cloud. Notes on the phone are
  not touched.
- **Notes are stored unencrypted on Google's servers** (protected by the rules above and the account). End-to-end
  encryption is not implemented.
