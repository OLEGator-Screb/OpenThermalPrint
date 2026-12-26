# AGENTS.md

Instructions for AI coding agents working on **OpenThermalPrint**.

## Project facts

- OpenThermalPrint is an Android app for thermal printers: Kotlin, Jetpack Compose,
  Material 3, Hilt, multi-module Gradle.
- Repository: `https://github.com/OLEGator-Screb/OpenThermalPrint` (branch `main`).
- Website: `https://sqroot.tech/projects/OpenThermalPrint/` (English:
  `https://sqroot.tech/projects/OpenThermalPrint/en/`).
- Keep the app module at the repository root `app/`. Do not move it to `tools/app`.
- User-facing documentation is in English: `README.md`, `DEVELOPERS.md`,
  `docs/PLUGINS.md`, `docs/ARCHITECTURE.md`, `docs/screenshots/README.md`.
- Respond to the maintainer in Russian unless asked otherwise.
- Build offline with JDK 17 where available:
  `./gradlew :app:assembleDebug --offline --console=plain`.
- Do not rewrite or overwrite `README.md` during unrelated tasks; the maintainer edits it
  directly on GitHub.

## Release signing (critical)

**Never commit, push, print, or publish private signing material**: keystores (`.jks`,
`.keystore`, `.p12`, `.pfx`), passwords, or signing environment files. These files are
gitignored and must stay outside the repository.

Every public release APK **must** be signed with the production key via these environment
variables:

- `OTP_KEYSTORE`
- `OTP_KEYSTORE_PASSWORD`
- `OTP_KEY_ALIAS`
- `OTP_KEY_PASSWORD`

Without them, `:app:assembleRelease` silently falls back to the **debug key**. A
debug-signed APK must never be uploaded as a public release.

## Release checklist

1. Update `versionCode` / `versionName` in `app/build.gradle.kts` if needed and run tests.
2. Build with the signing environment variables set:
   `./gradlew :app:assembleRelease --offline --console=plain`.
3. Check the certificate fingerprint and package metadata with `apksigner` and `aapt2`.
   If the certificate is not the production certificate, stop and ask the maintainer.
4. Compute the APK SHA-256 and publish only the release APK to GitHub Releases with the
   checksum in the release notes.
5. Never store keystores, passwords, or signing environment files in CI artifacts,
   repository files, or public messages.
