# Sentry

Standalone source of **Sentry** (v1.5.0) — the AI chatbot + WhatsApp/Instagram
auto-reply Android app — extracted from the `1-aftab/Aesterisks` monorepo.
Nothing from the main Aesterisks app is included.

## What's inside

| Path | Purpose |
|---|---|
| `sentry/` | The full Android module (sources, resources, orb animation assets, `version.json`) |
| `settings.gradle.kts` | Standalone settings — only `include(":sentry")` |
| `build.gradle.kts`, `gradle/`, `gradlew*`, `gradle.properties` | Root Gradle build + wrapper + version catalog |
| `app/aura-debug.jks` | The pinned debug keystore `sentry/build.gradle.kts` signs with (`../app/aura-debug.jks`) so builds install **in place** over official Sentry releases |
| `.github/workflows/sentry-ci.yml`, `sentry-apk.yml` | PR compile check + release APK workflow (Termux submodule step removed — no submodule here) |
| `LICENSE`, `.gitignore` | Repo license and ignore rules |

Version comes from `sentry/version.json` (currently `version_code 7`,
`version_name 1.5.0`).

## Build

Requirements: **JDK 21** (Gradle toolchain auto-provisions via foojay resolver)
and the **Android SDK** (Android Studio is the easiest way — it installs
platform 37 on first sync).

```bash
chmod +x gradlew
./gradlew :sentry:assembleDebug
```

APK: `sentry/build/outputs/apk/debug/sentry-debug.apk`

Bump versions by editing `sentry/version.json` only.

## Adaptations vs. the monorepo

1. `settings.gradle.kts` includes only `:sentry` (the `:app` and
   `:termux-terminal-emulator` modules belong to Aesterisks and are not here).
2. The two Sentry workflows no longer fetch the Termux git submodule.

Everything else is byte-identical to the monorepo at the Sentry v1.5.0 release.
