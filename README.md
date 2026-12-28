# Snowline

Offline-first Android ski & snowboard telemetry tracker built with Kotlin, Jetpack Compose (Material 3), and MapLibre Native.

## Features

- **Sensor-fused telemetry**: Combines GNSS, adaptive barometric altitude filtering (weather-drift `p₀` compensation with GNSS Kalman fallback), and pocket-invariant IMU kinematics for vertical drop, speed, slope pitch, turn G-force, and jump detection.
- **Automatic run & lift segmentation**: Hysteresis state machine with mid-run stop merging, piste/lift matching, and crash-safe WAL SQLite storage.
- **Smart on-mountain tracking**: Foreground location service with lock-screen Pause/Resume/End actions, cold-weather Eco Mode, volume-down pause shortcut, crash/reboot session recovery, battery-optimization checks, and conservative drive-home auto-pause protection.
- **Interactive maps & offline tiles**: MapLibre Native maps with OpenTopoMap, Esri Satellite, OpenFreeMap Vector, and worldwide OpenSnowMap pistes & lifts overlays, color-coded speed/altitude/slope tracks with legend, focused run highlighting, session picker, and downloadable offline map regions (`z11–z15`).
- **Resorts & live alpine weather**: Offline spatial detection for 131 global ski resorts, searchable Resort Passport & Explorer with Nearby sorting and bookmarks, live blended MET Norway + Open-Meteo dual-elevation weather, OpenSkiMap stats, lift-pass links, and zoomable trail maps.
- **Logbook, stats & backups**: All-time and per-season totals, search & metadata editing (snow condition, gear, notes), tail-trimming, duplicate-protected multi-day import (GPX, KML, KMZ, SKIZ, CSV, Snowline ZIP), full ZIP backup/restore, GPX/KML export, and shareable PNG ski-day summary cards.
- **Localization & theming**: System / Light / Dark themes (optional Material You dynamic color) and English / German (`en`, `de`) per-app language support.

## Architecture

- **`:core-engine`** — Pure Kotlin library containing domain models, geo math, ring buffers, GNSS/barometer/IMU filters, run segmentation, drive-home detector, spatial resort index, piste matcher, binary 44-byte trackpoint codec, GPX/KML exporters, and streaming log importers.
- **`:app`** — Android application (Jetpack Compose, Material 3, Navigation Compose, MapLibre Native 13.8.1, WAL SQLite, manual `AppContainer` DI).

## Requirements

- Android 8.0+ (API 26)
- JDK 21 & Android SDK 36

## Build & Test

```bash
./gradlew :core-engine:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

The release APK is written to `app/build/outputs/apk/release/app-release.apk`.

## Release Signing & Automated Releases

- **Local signing**: create an untracked `keystore.properties` in the repo root (gitignored) with:
  ```properties
  storeFile=snowline-release.jks
  storePassword=<your-store-password>
  keyAlias=snowline
  keyPassword=<your-key-password>
  ```
- **Automated CI releases**: every push to `main` runs `.github/workflows/release.yml` (unit tests, lint, signed release build, `apksigner` verification, and SHA-256 checksum) and publishes a GitHub Release tagged `v1.0.<commit-count>-<short-sha>` using repository secrets:
  - `SIGNING_KEYSTORE_BASE64`
  - `SIGNING_KEY_ALIAS`
  - `SIGNING_STORE_PASSWORD`
  - `SIGNING_KEY_PASSWORD`
