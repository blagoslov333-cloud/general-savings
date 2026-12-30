# 001: Install JDK 17 and Scaffold Native Android Multi-Module Gradle Skeleton

## Parent PRD

`issues/prd.md` (grounded in `GLOSSARY.md` and `ADR-0001`–`ADR-0005`)

## Metadata

- **Type:** AFK
- **Phase:** Phase 0 (Prefactoring / Toolchain Root)
- **PVQ Required:** no

## What to build

Install and configure **JDK 17** (`JAVA_HOME`) alongside the already-installed Android SDK 36 (`<ANDROID_HOME>`), then scaffold the clean multi-module Gradle root under `android/` with a centralized version catalog (`gradle/libs.versions.toml`), Gradle wrapper, and 6 cleanly bounded modules (`:core-domain`, `:receipt-parser`, `:bridge-contract`, `:data-room`, `:capture-ocr`, `:app`) plus smoke verification that `./gradlew test` runs green in a single command. Also fix the stale shorthand `intended_consumer` string in the reference Python `ledger.py` to `blagoslov333-cloud/general-deals` while keeping all 7 existing Python tests green.

## Interfaces

- **Consumes:** `None` (root ticket; depends only on local Android SDK 36 and JDK 17).
- **Produces:**
  - Centralized Gradle Version Catalog (`android/gradle/libs.versions.toml`) and multi-module `android/settings.gradle.kts` declaring `:core-domain`, `:receipt-parser`, `:bridge-contract`, `:data-room`, `:capture-ocr`, `:app`.
  - Pure JVM Kotlin modules (`:core-domain`, `:receipt-parser`, `:bridge-contract`) runnable via `./gradlew :core-domain:test :receipt-parser:test :bridge-contract:test` without requiring an Android emulator.
  - Android library modules (`:data-room`, `:capture-ocr`) and Compose application module (`:app`, `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, zero custom colors per `ADR-0005`).

## Testing Decisions

- **Agreed Test Seam:** Root Gradle build & test lifecycle (`gradlew :core-domain:test :receipt-parser:test :bridge-contract:test`) plus existing Python reference suite (`pytest`).
- **Boundary Fakes:** None required for build skeleton; zero live network/device access during test execution once Gradle caches dependencies.
- **Worked-Literal Oracle & Edge Cases:**
  - `javac -version` -> `javac 17.*`
  - `gradlew :core-domain:test :receipt-parser:test :bridge-contract:test` -> exit code `0` (`BUILD SUCCESSFUL`).
  - Existing Python `pytest tests/test_money_manager.py` -> `7 passed`.

## Verification & SLO Gate

- `AFK`: `JAVA_HOME` pointing to JDK 17; `.\gradlew.bat :core-domain:test :receipt-parser:test :bridge-contract:test` passes with exit code `0`; `pytest -q tests/test_money_manager.py` -> `7 passed`; zero edits to `blagoslov333-cloud/general-deals`; `$0.00` extra spend.

## Acceptance criteria

- [x] JDK 17 installed/verified locally (`javac 17.*`) without breaking existing tools.
- [x] `android/` Gradle multi-module root scaffolded with `:core-domain`, `:receipt-parser`, `:bridge-contract`, `:data-room`, `:capture-ocr`, `:app` and `local.properties` pointing to Android SDK 36.
- [x] Pure-Kotlin JVM module tests execute and pass via Gradle wrapper (`BUILD SUCCESSFUL`).
- [x] Reference Python suite remains green (`7 passed`) and sibling `blagoslov333-cloud/general-deals` remains completely untouched.

## Out of Scope

- Cloud accounts, multi-device sync, iOS app, live merging with Blagoslov333 Offers Tracker, PSD2 Open Banking, automated Lidl/Kaufland login scraping, Play Store publishing, custom color palettes/themes (`ADR-0005`).
- Feature implementation inside `:core-domain`, `:receipt-parser`, `:bridge-contract`, `:data-room`, `:capture-ocr`, or `:app` UI screens (covered by `002`–`010`).

## Blocked by

- None - can start immediately

## User stories addressed

- Enables User stories 1–22 (Prefactoring / Single-Writer Gradle Root)
