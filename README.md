# SonTube

Lightweight Android YouTube client built with Kotlin, Jetpack Compose, and WebView. Two side-by-side variants are built from a single codebase using `-PsonTubeVariant`:

| Variant | Gradle property | Package ID | Target profile |
| --- | --- | --- | --- |
| **SonTube Lite** (default) | `-PsonTubeVariant=lite` | `com.sontubelite.vilson` | 2 GB RAM, low CPU/GPU, fast & lite effects, 360p default, Data Saver on, 2-page back/forward cache, English-only resources |
| **SonTube** | `-PsonTubeVariant=sontube` | `com.sontube.vilson` | 3 GB+ RAM, moderate CPU/GPU, smooth pre-rasterized rendering, 360p default, warm preload slot, PiP, blurred Mini-Player backdrop, Wi‑Fi HD art, Watch History & Player preferences |

## Building locally

Build debug APKs:

```bash
./gradlew :app:assembleDebug -PsonTubeVariant=lite
./gradlew :app:assembleDebug -PsonTubeVariant=sontube
```

Build compressed release APKs with ABI splits (`armeabi-v7a`, `arm64-v8a`, and `universal`):

```bash
./gradlew :app:assembleRelease -PsonTubeVariant=lite -PabiSplits=true
./gradlew :app:assembleRelease -PsonTubeVariant=sontube -PabiSplits=true
```

Run unit tests:

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:testDebugUnitTest -PsonTubeVariant=sontube
```

## Optional Firebase config

The `com.google.gms.google-services` plugin is applied automatically only when `app/google-services.json` is present. Builds without Firebase run cleanly with zero warnings or plugin overhead.

## CI / GitHub Releases

`.github/workflows/android-release.yml` builds all **6 release APKs** (Arm, Arm64, and Universal for both **SonTube Lite** and **SonTube**) using `-PabiSplits=true` and publishes them together on GitHub Releases. Required repository secrets: `KEYSTORE_BASE64`, `KEY_ALIAS`, `KEY_PASSWORD`, and `KEY_STORE_PASSWORD`.
