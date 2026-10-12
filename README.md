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

`app`, `core:{designsystem,model,database,data,media}`, `feature:{today,reader,audio,notes,plans,search,settings}`.

## Licenses

Scripture font: Source Serif 4 (SIL OFL 1.1), see `core/designsystem/FONT-LICENSE-SourceSerif4.md`.

## Audio

Chapter audio streams from the R2 bucket configured in `core/media/build.gradle.kts` (`AUDIO_BASE_URL`,
`AUDIO_PREFERRED_EXT`; both overridable in Settings > Listening > Advanced). `.opus` is preferred with an
automatic fallback to `.mp3`. `audio-opus/manifest.json` (gitignored) is bundled as an asset when present;
without it the app uses an empty manifest (no durations or sizes).
