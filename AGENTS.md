# AGENTS.md

Instructions for AI coding agents working on **OpenThermalPrint**.

## Project facts

- OpenThermalPrint is an Android app for thermal printers: Kotlin, Jetpack Compose,
  Material 3, Hilt, multi-module Gradle.
- Repository: `https://github.com/OLEGator-Screb/OpenThermalPrint` (branch `main`).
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
`.keystore`, `.p12`, `.pfx`), passwords, or `release-signing.env`. These files are
gitignored and must stay outside the repository.

Every public release APK **must** be signed with the maintainer's production key via these
environment variables:

- `OTP_KEYSTORE`
- `OTP_KEYSTORE_PASSWORD`
- `OTP_KEY_ALIAS`
- `OTP_KEY_PASSWORD`

Without them, `:app:assembleRelease` silently falls back to the **debug key**. A
debug-signed APK must never be uploaded as a public release.

### Maintainer's local signing setup (this machine only, not in repo)

- Credentials: `~/.config/openthermalprint/release-signing.env` (mode 600). Load with:
  ```bash
  source ~/.config/openthermalprint/release-signing.env
  ```
- Keystore: `~/.android/OpenThermalPrint-release.jks` (PKCS12, alias `openthermalprint`).
- Backup copy: `~/Documents/OpenThermalPrint-release-key/` (mode 700, contains the
  keystore and credentials). Keep it private and never put it in the repo or a public
  release.
- Retired key: `~/.android/release.keystore.retired` (formerly
  `~/.android/release.keystore`; old weak password, used only for an early draft). It was
  replaced because it was insecure and its password had been exposed in logs. **Do not
  use it for releases.**

### Expected release certificate

- Subject DN: `CN=OpenThermalPrint, O=OpenThermalPrint, C=RU`
- Certificate SHA-256: `859967087067619308aa9def98746b945853074e87056873ffbd06f48c7909c4`

Always verify before publishing:

```bash
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
```

If the certificate SHA-256 does not match the value above, stop and ask the maintainer;
the APK is either debug-signed or signed with the wrong key.

### Release checklist

1. Update `versionCode` / `versionName` in `app/build.gradle.kts` if needed and run tests.
2. Build with signing env loaded:
   ```bash
   source ~/.config/openthermalprint/release-signing.env
   ./gradlew :app:assembleRelease --offline --console=plain
   ```
3. Check certificate fingerprint and package metadata:
   ```bash
   apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
   aapt2 dump badging app/build/outputs/apk/release/app-release.apk | head -3
   ```
4. Compute `sha256sum` of the APK.
5. Publish the APK to GitHub Releases (never attach debug/profile builds), update the
   checksum in the release notes, and keep the existing release tag consistent.
6. Never store the keystore or passwords in GitHub Actions artifacts, repository files,
   or chat messages visible to third parties. Do not upload the keystore anywhere.
