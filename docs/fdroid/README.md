# Submitting Word to F-Droid

F-Droid builds the **foss** flavor from source. Its recipe goes in the `fdroiddata` repository on GitLab.

1. Fork https://gitlab.com/fdroid/fdroiddata, using a GitLab account.
2. Copy `com.cor925.word.yml` to `metadata/com.cor925.word.yml`.
3. Copy `srclibs-WordWideWeb.yml` to `srclibs/WordWideWeb.yml`.
4. Open a merge request titled "New app: Word". Mention that it's a Bible reading/listening app,
   GPL-3.0, and that Scripture is the public-domain Berean Standard Bible.
5. Reviewers usually take 1–4 weeks and often ask for small changes. Answer them in the MR.

Store text, icon and screenshots come from `fastlane/metadata/android/en-US/` in this repo automatically.

Points reviewers may raise, with the answers:
- **Network during build:** `build_bible_db.py` downloads the BSB USFM from ebible.org (public domain) and cross-references
  from openbible.info (CC-BY 4.0). If they ask, mirror both zips into WordWideWeb and point the script at them.
- **Play-only code:** the recipe deletes `app/src/play*` and the `playImplementation` lines, so no Firebase or ML Kit
  remains. CI checks the same thing for the foss APK.
- **Audio streaming:** chapter audio streams from Cor925's own server (Cloudflare R2), and the server sees the user's IP.
  If they request it, add `AntiFeatures: NonFreeNet` only if the narration isn't freely licensed.
- **Signing:** F-Droid signs with its own key, so F-Droid installs can't update GitHub/Obtainium installs and the reverse.
  Reproducible builds would let F-Droid ship our signature later, but that's optional.
