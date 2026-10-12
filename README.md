# Word

Native Android Bible reading and listening app (Kotlin, Jetpack Compose, Material 3 Expressive).
No Google Play Services, Firebase or proprietary dependencies; distributed by sideload / F-Droid.
See `PLAN.md` for the full design.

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

`app`, `core:{designsystem,model,database,data}`, `feature:{today,reader,audio,notes,plans,search,settings}`.

## Licenses

Scripture font: Source Serif 4 (SIL OFL 1.1), see `core/designsystem/FONT-LICENSE-SourceSerif4.md`.

## CI & releases

GitHub Actions (`.github/workflows/build.yml`) builds `bible.db` from WordWideWeb, runs the unit tests and builds the APK:

- **Push to `main`:** the rolling **nightly** pre-release is replaced with a fresh APK.
- **Tag `vX.Y.Z`** (`git tag v0.2.0 && git push origin v0.2.0`): a versioned release with the APK and `SHA256SUMS`.
- **Pull requests:** build and test only.

Release signing uses the repo secrets `WORD_KEYSTORE_BASE64`, `WORD_KEYSTORE_PASSWORD`, `WORD_KEY_ALIAS` and `WORD_KEY_PASSWORD`. Without them, CI publishes a debug-signed APK. To build a signed release locally, export `WORD_KEYSTORE_FILE` plus the same variables, then run `./gradlew :app:assembleRelease`.
