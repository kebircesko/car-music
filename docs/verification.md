# Verification report — 9 October 2026 (Europe/Tirane)

**The project source and APK build are delivered for testing. First-version acceptance remains pending: 100 real user MP3 songs have not been supplied/tested on the real head unit.**

## Environment actually inspected

- Zorin/Ubuntu Linux; Java OpenJDK 21.0.12.1, Node.js 22.23.3, npm 10.9.9, FFmpeg installed.
- About 31 GB free initially; Android SDK, Gradle and ADB were absent from the inspected standard paths.
- Gradle 8.11.1 and Android command-line tools installed inside `.tooling/`; SDK platform 35, build-tools 35.0.0 and platform-tools installed there.
- Gradle distribution SHA-256 verified against its official checksum and pinned in the committed wrapper.
- `adb devices -l` returned no devices. The user reported USB problems and asked for Wi-Fi/hotspot installation.
- Computer-use browser inventory was empty; no browser interaction or visual UI inspection was performed. Admin verification was compilation and HTTP/API integration, not a claim of browser automation.

## Executed checks

| Check | Actual result |
|---|---|
| npm dependencies | Installed successfully; npm reported 0 known vulnerabilities at install time |
| Server TypeScript build | Passed |
| Admin TypeScript + Vite production build | Passed |
| Backend automated suite | 5 tests passed, 0 failed |
| Android JVM suite | 9 tests passed, 0 failed |
| Android final combined build | `testDebugUnitTest assembleDebug lintDebug assembleRelease`: BUILD SUCCESSFUL |
| Android lint | 0 errors; 29 advisory warnings (pinned dependency versions, SharedPreferences/style, exported media-session service) |
| APK debug signature | `apksigner verify` passed; APK Signature Scheme v2, one signer |
| APK metadata | `al.car.music`, version 0.1.0 / code 1, min API 26, target API 35 |
| Local admin integration | Vite page HTTP 200; proxied private songs API HTTP 401 without credentials |
| APK transfer page | HTTP download hash matched APK; unrelated workspace/private paths returned 404 |
| Interactive setup | Tested in an isolated temporary directory; valid scrypt hash, independent random secrets, `.env` permissions 0600 |
| Real head-unit testing | NOT PERFORMED |
| Real user MP3 testing | NOT PERFORMED |

The backend tests upload 100 distinct valid synthetic MP3 files in one multipart request and verify all downloads with SHA-256 and byte ranges, then add another song, reject duplicates, exercise refresh rotation, metadata-only changes, Unicode filename fallback, playlists and safe remote deletion.

The Android tests execute the production `DownloadEngine` and `SyncPlan` with 100 binary fixtures, interrupted HTTP response recovery, ignored/wrong ranges, checksum failure, audio-validation failure and crash-recovery staging. Offline queue tests execute the production `OfflineLibrary` with 100 existing local files, missing files, ordered playlists and retained remote-removed copies. These tests verify filesystem/queue logic, **not ExoPlayer playback on an Android device**.

The library CLI also ran against the local disposable smoke server with **100 generated synthetic MP3 fixtures**, fully decoded before and after download using FFmpeg. Report: 100 files, 380090 bytes, 101 audio requests including the interrupted/resumed first file, zero planned downloads on the second pass. These short synthetic files are not representative of a 5 GB music library and are not user songs.

## Artifacts

- Installable debug APK: `apps/android/app/build/outputs/apk/debug/app-debug.apk`
- Size: 21,513,668 bytes (about 20.5 MiB).
- SHA-256: `5ebf6070902f72bc928e73d1f850edd35f832cad2e343561f8300f222898b854`
- Release build: `apps/android/app/build/outputs/apk/release/app-release-unsigned.apk`. This is intentionally **unsigned**; no personal keystore/credentials were supplied. Use README release instructions before installing a release build.
- Automated reports: `apps/android/app/build/reports/tests/testDebugUnitTest/`, `apps/android/app/build/reports/lint-results-debug.html`.
- Build/test logs: `.tooling/android-final-build.log`, `.tooling/server-final-tests.log`, `.tooling/cli-integration.log`.

## Remaining acceptance work

Supply at least 100 distinct real MP3 files and confirm the head unit's Android version. Transfer the debug APK using `npm run share:apk`, configure the authenticated backend using `npm run setup`, and perform [the device checklist](device-testing.md). Test complete offline playback of every song, background/hardware controls, audio focus, reboot recovery, interrupted downloads and incremental additions on the actual unit. A 500-song / about 5 GB capacity run remains unmeasured. Production HTTPS/cloud deployment and personal release signing are not claimed as completed.

The download/storage architecture, 100+ bulk upload and first-version workflow are implemented in source. This report does **not** mark the first version complete because the required real-device / real-song gate is still open.

## Përditësimi 0.4.0 — 10 tetor 2026

Raporti më sipër dokumenton ndërtimin fillestar. Artefakti aktual dhe kontrollet e reja janë te [features-0.4.0.md](features-0.4.0.md): 24 teste JVM, 11 teste serveri dhe provat e adminpanelit në Chromium të izoluar. Nuk është kryer testim real Android për këtë përditësim dhe porta e pranimit me 100 MP3 reale mbetet e hapur.
