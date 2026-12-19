# Asser Launcher — Universal Build & Maintenance Rules

This repository (`savant47/asser-launcher`) contains two ultra-lightweight, 100% Google-Services-Free (Zero-GMS), zero-dependency pure-Java Android modules:
- `:tv-launcher` (`com.asser.launcher`, `minSdk 19`, `compileSdk 34`, `targetSdk 28`) — Ultra-light TV default launcher for **JAC Android 4.4.4 (KitKat, API 19) (`CVTE_MSD338_512M`, 512MB RAM, 4GB storage)**.
- `:phone-remote` (`com.asser.remote`, `minSdk 21`, `compileSdk 34`, `targetSdk 34`) — Ultra-light phone companion (Remote + Cast + APK Pusher).

All contributors and AI agents MUST strictly follow these **12 Universal App Build & Maintenance Rules**:

1. **Mandatory CI Watch & Self-Healing:** Maintain `scripts/ci_watch.sh` (using `git credential fill` at runtime, zero hardcoded tokens) to poll GitHub Actions for the pushed commit. After EVERY `git push`, run `bash scripts/ci_watch.sh`. If it fails, extract exact errors (`error:`, `e: file:///`, `FAILURE:`, `What went wrong:`), fix, commit, push, and re-run (up to 3 attempts) until `CI_SUCCESS`. Never mark a task done while CI is failing.
2. **Strict `+1` Versioning & Protected Files:** Auto-increment `versionCode` and `versionName` strictly by `+1` from the latest published release tag (`v1.0.1`, `v1.0.2`, ...). Never touch CI workflows, signing configs, Gradle versioning, or the in-app updater unless explicitly requested.
3. **Secrets & Credential Safety:** Never hardcode, commit, or print tokens, API keys, passwords, or keystores in scripts or logs. Use runtime credential helpers (`git credential fill`) and CI Secrets (or a dedicated non-sensitive release signing keystore committed only if no secret exists) safely.
4. **Modular Architecture:** Put every feature/helper into small, focused `.java` classes under dedicated packages instead of bloating monolithic Activities.
5. **Pre-Push Static Verification:** Before every push, verify balanced delimiters (`{}`, `()`, `[]`), valid imports, declaration order, scope shadowing, XML validity, and strict `Build.VERSION.SDK_INT` guards matching `minSdk`/`compileSdk`/`targetSdk` (`minSdk 19` for `:tv-launcher`, `minSdk 21` for `:phone-remote`, `compileSdk 34`).
6. **Built-In Diagnostic Logger:** Include a lightweight in-memory ring-buffer diagnostic logger tracking clicks, navigation, heap MB, slow UI ops/jank, LAN cast/remote events, and download speeds/errors.
7. **Smooth Performance & Zero-Jank:** Keep ALL networking, JSON parsing, file I/O, `SharedPreferences` writes, and APK downloads strictly off the main thread (`ExecutorService` / background threads). Virtualize app/store lists using `GridView`/`ListView` with ViewHolder recycling. Avoid heavy bitmaps, blur, gradients, or animations so RAM stays under ~15MB on 512MB KitKat hardware.
8. **Theme-Safe Caching (Light & Dark Modes):** High-contrast TV-readable dark palette (and optional light/dark switch where applicable) with zero hardcoded unreadable text colors inside cached views.
9. **Zero-Reflow UI Interactions:** Focus highlights, selection borders, and clock updates must NEVER trigger layout reflows or shift grid elements.
10. **Typography, Symbols & Consistency:** Clean Arabic RTL layout (`android:supportsRtl="true"`), crisp legible font sizes for TV viewing distance, consistent styling across dialogs and lists.
11. **GMS-Free & Resilient Local Networking:** ZERO Google Play Services, ZERO Firebase, ZERO AndroidX/Compose/third-party Gradle libraries (`dependencies {}` completely empty!). Use pure JDK + raw Android SDK (`DatagramSocket`, `ServerSocket`, `HttpURLConnection`, `MessageDigest`, `WindowManager`, `AudioManager`). Protect LAN discovery/control with `X-Account-Token = SHA-256(email.trim().lowercase())`, permit LAN cleartext traffic, and provide manual enable toggle + manual IP fallback.
12. **Smart Prompting & No-Op Discipline:** On verification-only requests, make NO edits, commits, or pushes if already correct. Always protect core files and prevent regressions.

## Quick Verification Notes for Pure-Java `minSdk 19`
- Keep `dependencies {}` strictly empty in both `:tv-launcher/build.gradle` and `:phone-remote/build.gradle`.
- Never import `androidx.*`, `android.support.*`, `com.google.android.gms.*`, or `com.google.firebase.*`.
- Guard every API > 19 call in `:tv-launcher` with `Build.VERSION.SDK_INT` checks:
  - API 21 (`LOLLIPOP`): `setElevation`, `setTint`, Material theme resources
  - API 22 (`LOLLIPOP_MR1`): native TLS 1.2 default on `HttpsURLConnection` (use `Tls12SocketFactory` below API 22)
  - API 23 (`M`): `Settings.canDrawOverlays`, `requestPermissions`
  - API 24 (`N`): `content://` URI via custom pure-Java `ApkFileProvider` instead of `file://`
  - API 26 (`O`): `TYPE_APPLICATION_OVERLAY`, `NotificationChannel`, `startForegroundService`, 2-arg `Notification.Builder`
  - API 33 (`TIRAMISU`): 3-arg `registerReceiver` with `RECEIVER_NOT_EXPORTED`/`RECEIVER_EXPORTED`
- Keep all APKs tiny and fast on 512MB RAM / 4GB storage hardware.
