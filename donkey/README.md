# Balaam's Donkey (`com.cor925.donkey`)

Shared, unobtrusive 3-tier AI assistant library for the Cor925 app suite (**Word**, **Salt**, **Coins/Centsible**, **Gauntlet**).

## Modules (zero Word imports — ready to extract into a shared repo)

- **`:donkey:core`** — `DonkeyRouter` (Tier 1 → Tier 2 → Consent/Turbo Gate → Tier 3), `DonkeySettingsRepository`, tool-calling loop with confirm-before-write actions.
- **`:donkey:cloud`** — Zero-dependency BYOK HTTP clients for Anthropic (Claude), Gemini, OpenAI, DeepSeek, and Custom OpenAI-compatible endpoints (OpenRouter, Ollama, etc.).
- **`:donkey:bridge`** — On-device `ContentProvider` federation protocol (`com.cor925.permission.DONKEY_BRIDGE`) allowing Cor925 apps to share opt-in, read-only tool summaries (e.g. correlate Word reading streaks with Coins spending or Salt macros).
- **`:donkey:ui`** — Custom `DonkeyIcons.Donkey` vector, compact `DonkeyBottomSheet`, explicit cloud-handoff consent card, and reusable `DonkeySettingsScreen`.

## Flavor-specific On-Device AI (Tier 2)

- **`play` flavor** (`app/src/play/.../PlayOnDeviceEngine.kt`): Android AICore / MediaPipe LLM Inference (`com.google.mediapipe:tasks-genai`) with optional Gemma `.task` download or local import.
- **`foss` flavor** (`app/src/foss/.../FossGemmaEngine.kt`): Pure FOSS Gemma model manager (zero Google Play / MediaPipe / AICore classes) with optional in-app Gemma `.gguf` download or local file import.

## Privacy & Cloud Consent

- Cloud fallback is **OFF by default** and must be manually enabled in Settings with the user's own API key (stored in local-only `balaams_donkey_secrets`, never synced or backed up).
- **Explicit permission by default:** every cloud handoff pauses and shows what context is being sent (`Send once` / `Stay offline`).
- **Turbo mode:** opt-in toggle in Settings allowing automatic escalation to the configured cloud model without per-request confirmation.
- **Cross-app sharing:** off by default per app; read-only by design.
