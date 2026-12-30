# ADR-0001: Native Android (Kotlin + Jetpack Compose + Room + PaddleOCR ONNX) as Unified Mobile Stack

Blagoslov333 Money will be built as a native Android application using Kotlin, Jetpack Compose, Room (SQLite), CameraX, and on-device PaddleOCR (`PP-OCRv5` Cyrillic) via `onnxruntime-android`, superseding the earlier React Native + Expo recommendation in `docs/MOBILE_APP_BLUEPRINT_REPORT.md`. Because the first 6 months target the user's Android phone at `$0` extra spend — and both the sibling offers tracker report (`general-deals/docs/MOBILE_ARCHITECTURE_AND_DEDUP_REPORT.md`) and `ReMind Android` already standardize on Kotlin + Jetpack Compose with installed `android` CLI / Android SDK 36 / AVD — unifying on native Android eliminates cross-framework friction when merging Money and Offers later, delivers a smaller APK (~15–20 MB) with native `ACTION_SEND` PDF sharing, and avoids React Native native-bridge overhead for camera/ONNX/SQLite.

## Considered Options
- **React Native + Expo (TypeScript)** — Rejected for v1: gives iOS from day one, but conflicts with the sibling Offers Tracker's Kotlin/Compose recommendation, produces a heavier APK (~40–50 MB), and requires custom native prebuild/bridging for `op-sqlite`, `VisionCamera`, `onnxruntime-react-native`, and `expo-share-intent`.
- **Kotlin Multiplatform (KMP + SQLDelight)** — Deferred: shares Kotlin domain logic with future iOS SwiftUI, but adds unnecessary setup complexity during the 6-month Android-only validation phase; pure Kotlin domain modules can be extracted to KMP later if iOS becomes a priority.
- **Flutter (Dart + Drift)** — Rejected: Flutter/Dart SDK is not installed locally and introduces a third language across the Blagoslov333 ecosystem.

## Consequences
- Both `blagoslov333-money` and `blagoslov333` (Offers Tracker) share one native Android stack (Kotlin + Compose + Room + PaddleOCR ONNX), enabling a zero-rewrite merge when activating the bridge.
- Local Android Gradle builds require installing **JDK 17** alongside the already-installed Android SDK 36 (`java` on PATH is currently JDK 8).
- iOS support is explicitly deferred beyond the initial 6-month personal Android phase.
