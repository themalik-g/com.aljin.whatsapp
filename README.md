# Al-Jin WhatsApp (`com.aljin.whatsapp`)

Lightweight, **source-code-only** repository for the Al-Jin Android app (~2 MB).

All heavy prebuilt binary assets (Termux `arm64-v8a` Node.js native runtime and the pre-bundled bot archive) live in [`themalik-g/jin-resources`](https://github.com/themalik-g/jin-resources) and are **automatically downloaded and SHA-256 verified by Gradle** when you build the project.

## Quick Start (Android Studio)

1. **Clone or open** this repository in Android Studio (`File -> Open`).
2. Wait for **Gradle Sync** — Android Studio automatically downloads:
   - Gradle 8.8 (via the committed Gradle Wrapper)
   - Android SDK / Build-Tools / NDK / CMake (as configured in `app/build.gradle.kts`)
   - All Maven / AndroidX / Compose / OkHttp / Room / Shizuku dependencies
3. Click **Build** or **Run** — Gradle's `preBuild` hook automatically runs:
   - `:app:downloadRuntimeLibs` → fetches `runtime-arm64-v8a-1.0.0-lite-4.tar.gz` (~35 MB), verifies SHA-256, and extracts to `app/src/main/jniLibs/arm64-v8a/`
   - `:app:downloadBotBundle` → fetches `bot_bundle-1.0.0-lite-4.tgz` (~6.4 MB), verifies SHA-256, and places it at `app/src/main/assets/bot_bundle.tgz`

## Command-Line Usage

```bash
# Pre-download runtime libs + bot bundle without building
./gradlew :app:downloadAllResources

# Build debug APK (auto-downloads resources if missing)
./gradlew assembleDebug

# Rebuild bot_bundle.tgz directly from local bot-src/ (requires Node.js + npm)
./gradlew :app:buildBotBundleFromSource

# Or build APK using your locally edited bot-src/
./gradlew assembleDebug -Paljin.buildBotBundleFromSource=true

# Force re-download of runtime libs + bot bundle
./gradlew :app:cleanDownloadedResources :app:downloadAllResources
```

## Configuration Overrides

You can override defaults in `gradle.properties` or via `-P` flags:

| Property | Default |
| --- | --- |
| `aljin.runtimeVersion` | `1.0.0-lite-4` |
| `aljin.resourcesBaseUrl` | `https://raw.githubusercontent.com/themalik-g/jin-resources/main` |
| `aljin.runtimeUrl` | `<baseUrl>/v<version>/runtime-arm64-v8a-<version>.tar.gz` |
| `aljin.runtimeSha256` | `3e61a5c6e2aa8b8b59764d54c9efdcc308d94e93346b5335ccaf06eeb3daa1a9` |
| `aljin.botBundleUrl` | `<baseUrl>/v<version>/bot_bundle-<version>.tgz` |
| `aljin.botBundleSha256` | `7fdb4c098099454842551cb9475a2d6bcfc47d2579679f8a8412259c82db76e2` |
| `aljin.buildBotBundleFromSource` | `false` |

## Repository Layout

- `app/src/main/java/` — Kotlin / Jetpack Compose Android app
- `app/src/main/cpp/` — Native PTY bridge (`pty_bridge.c`, built via CMake)
- `app/src/main/aidl/` — Shizuku IPC interface
- `app/src/main/assets/usr/etc/tls/cert.pem` — CA certificate bundle
- `bot-src/` — Node.js Al-Jin Lite bot source code
- `gradle/wrapper/` — Gradle 8.8 wrapper

> **Note:** Prebuilt `.so` libraries downloaded into `app/src/main/jniLibs/arm64-v8a/` are intentionally kept unstripped (`keepDebugSymbols` in `app/build.gradle.kts`). Running `llvm-strip` on them breaks their patched `PT_LOAD` alignment and causes `SIGSEGV` (exit 139).
