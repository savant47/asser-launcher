# Asser Launcher (`savant47/asser-launcher`)

Ultra-lightweight, 100% Google-Services-Free (Zero-GMS), Zero-AndroidX, pure-Java Android multi-module project built specifically for **JAC Android 4.4.4 (KitKat, API 19) TV (`CVTE_MSD338_512M`, 512MB RAM, 4GB storage)** and an ultra-light **Phone Remote & Cast** companion.

## Modules
1. **`:tv-launcher`** (`com.asser.launcher`, `minSdk 19`, `compileSdk 34`, `targetSdk 28`)
   - Default TV Home (`CATEGORY_HOME`, `CATEGORY_DEFAULT`, `CATEGORY_LEANBACK_LAUNCHER`) with pinned favorite apps and Arabic RTL D-pad UI.
   - Permanent top-right **Floating Clock** overlay (`TYPE_SYSTEM_OVERLAY` on API 19–25, `TYPE_APPLICATION_OVERLAY` on API 26+) updated strictly via `ACTION_TIME_TICK`.
   - **Stock Launcher Freeze & RAM Cleaner** (`BackgroundBlockerAndCleaner`) detecting `com.cvte.*`, `com.mstar.*`, `com.android.launcher*`, and other `CATEGORY_HOME` packages, with Root Freeze (`su -c pm disable`) and copy-ready ADB over Wi-Fi commands.
   - **GitHub App Store + F-Droid Classic Bootstrap** with KitKat **TLS 1.2** (`Tls12SocketFactory`), live KB/s progress, and pure-Java `ApkFileProvider` for API 24+ installs without AndroidX.
   - **LAN / Hotspot Receiver** (UDP `47991` discovery + HTTP `47992` JSON server protected by `X-Account-Token = SHA-256(email.trim().lowercase())`) with built-in lightweight `CastPlayerActivity` and optional `RemoteAccessibilityService`.
   - Ring-buffer **Diagnostic Logger** (200 entries).

2. **`:phone-remote`** (`com.asser.remote`, `minSdk 21`, `compileSdk 34`, `targetSdk 34`)
   - Single-screen Arabic RTL **Remote + Cast + APK Pusher** (zero launcher intent, zero external libraries).
   - Wi-Fi UDP `47991` discovery + `/24` Hotspot/Subnet probe (`192.168.43.x`, etc.) + manual IP fallback.
   - D-pad, media/volume keys, quick clock/RAM toggles, URL Cast + `ACTION_SEND` Share Sheet integration.
   - Remote TV app launcher (`GET /apps`), GitHub store downloader + local `.apk` picker (`ACTION_OPEN_DOCUMENT`), and direct LAN push (`POST /push-apk`).

## Releases & CI
- Every push to `main` builds signed release APKs via GitHub Actions (`.github/workflows/build.yml`) using Gradle 8.5 + AGP 8.2.2 + JDK 17.
- Auto-increments `versionName` and `versionCode` strictly by `+1` starting from `v1.0.1` (`1001`).
- Governance rules are documented in [GEMINI.md](GEMINI.md) and [AGENTS.md](AGENTS.md).
