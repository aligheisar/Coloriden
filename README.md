# Color Iden

An Android camera app that detects objects in a scene and extracts a color palette for each one, running entirely on-device.

## Features

- **Real-time object detection**: Tracks multiple objects in the camera viewfinder with bounding overlays, tap-to-focus, flash control, and photo picker import.
- **Per-object color extraction**: Pulls dominant and accent swatches for each detected region with readable color names and copyable `HEX`, `RGB`, and `HSL` values.
- **Bounding box editor**: Move, resize, add, or remove detection boxes on saved photos and re-run palette extraction per region.
- **Local archive**: Saves captures to an on-device Room database with search, color-family filtering, and three views (**Timeline**, **By Object**, and **Similar Shots** grouped via perceptual difference hashing).
- **Configurable settings**: Adjust theme mode, Material You dynamic colors, max objects per scene (`1–5`), label sensitivity, swatch count (`4–6`), default color format, post-capture preview behavior, and haptics.

## Tech Stack

- **UI**: Kotlin, Jetpack Compose, Material 3, Navigation Compose
- **Camera & Imaging**: CameraX, Android Photo Picker, Coil
- **Vision & Color**: LiteRT CPU inference (YOLO26n detection and YOLO26n-seg instance masks), bundled ML Kit Image Labeling, AndroidX Palette, perceptual `dHash`
- **Storage**: Room, Jetpack DataStore Preferences

## Permissions

- `CAMERA` for live viewfinder detection and capture
- `VIBRATE` for optional haptic feedback

No `INTERNET` permission is declared; detection, naming, and storage run locally. The detector and instance-segmentation models are bundled for first-launch offline use.

## Model Licensing

The bundled Ultralytics YOLO26 models and this application are distributed under AGPL-3.0. See [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for model provenance, checksums, and runtime notices.

## Build & Test

Requires JDK 21 and Android SDK (compile/target SDK 36, min SDK 24).

```bash
# Run unit and Robolectric tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Build release APK
./gradlew :app:assembleRelease
```

## CI & Releases

- **Build & Test** (`.github/workflows/build.yml`): Runs unit tests and builds the debug APK on pushes and pull requests to `main` or `master`.
- **Release** (`.github/workflows/release.yml`): Builds debug and release APKs on `v*` tags or manual workflow dispatch and attaches them to a GitHub Release. Publishing fails unless `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, and `RELEASE_KEY_PASSWORD` repository secrets are configured; the release uses only the stable protected upload key.

## Backup & Restore

Android cloud backup and device transfer are enabled. Backups include the Room
database, files under `files/captures/` (scene photos and segmentation masks),
and app preferences. Restored database paths are normalized to the restored
app's `files/captures/` directory so capture and mask references remain valid.
