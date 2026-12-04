# Color Iden

Offline Android app for multi-object camera detection, per-object color palette extraction, and local visual archiving—built by [@aligheisar](https://github.com/aligheisar) with Jetpack Compose and Material 3 Expressive.

## Overview

> Offline Android camera app for multi-object detection and color palette extraction with a local visual archive.

## Features

- **Live Multi-Object Detection**: Tracks multiple objects simultaneously with animated bounding rectangles and live color accents—no fixed center reticle and no internet connection required.
- **Per-Object Color Palettes**: Extracts dominant and accent swatches (`HEX`, `RGB`, `HSL`) with human-readable color names for every detected object in a scene.
- **Interactive Box Editor**: Move, resize via corner handles, add, or remove object boxes on any saved capture with automatic on-device re-analysis.
- **Grouped Local Archive**: Browse saved scenes in **Timeline**, **By Object**, or **Similar Shots** (clustered offline via perceptual difference hashing), with search and color-family filters.
- **Customizable Preferences**: Configure theme mode (System / Light / Dark), Material You dynamic colors, max objects (`1–5`), detection sensitivity, default color format, swatch count (`4–6`), haptics, and local storage cleanup.
- **Privacy First**: Runs 100% on-device with zero network permissions.

## App Identity & Stack

- **Application ID**: `com.aligheisar.coloriden`
- **UI**: Kotlin, Jetpack Compose, Material 3 Expressive, Navigation Compose
- **Camera & Media**: CameraX, Android Photo Picker, Coil
- **On-Device Vision & Color**: ML Kit Object Detection, ML Kit Image Labeling, AndroidX Palette, perceptual `dHash` clustering
- **Persistence**: Room Database & Jetpack DataStore Preferences

## Building & Testing

```bash
# Run unit & Robolectric tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Build release APK
./gradlew :app:assembleRelease
```

## GitHub Actions & Releases

- **Build & Test** (`.github/workflows/build.yml`): Runs unit tests and uploads the debug APK artifact on pushes and pull requests to `main`/`master`.
- **Release Version** (`.github/workflows/release.yml`): Builds debug and release APKs on `v*` tag pushes or manual dispatch and attaches them directly to GitHub Releases.
