# 007: Build Stock System Android Compose Shell, Onboarding, Today, Budget & 3-Icon FAB

## Parent PRD

`issues/prd.md` (grounded in `GLOSSARY.md`, `ADR-0001`, `ADR-0002`, `ADR-0005`)

## Metadata

- **Type:** AFK
- **Phase:** Phase 1
- **PVQ Required:** no

## What to build

Build the `:app` stock Jetpack Compose Material 3 shell obeying `ADR-0005` (**Zero-Custom-Theme System Android UI**: `dynamicLightColorScheme(context)` / `dynamicDarkColorScheme(context)` on API 31+, stock Material 3 defaults on API < 31, system font family & scaling, **zero custom hex constants**). Implement:
1. **3-Step `< 45 s` Onboarding (`OnboardingViewModel`):** Step 1 initial Operational (`Card`, `Cash`) + optional Reserve Account (`Buffer`); Step 2 monthly Scheduled Obligations; Step 3 first receipt scan/share or *"Разгледай с примерни данни"* (`is_sample = true` with 1-tap clear).
2. **`Днес` Tab (`TodayViewModel`):** Clean single-column centered **Safe-to-Spend** hero (`EUR` only, `tnum` tabular numerals, zero `лв.` second line), daily pace (`€/ден`), calm system-role pace bar, conditional 1-tap review card (visible ONLY when low-confidence `< 0.75` items exist), top 3 Super-Groups, and last 3 receipts.
3. **`Бюджет` Tab (`BudgetViewModel`):** 4 clean **Super-Groups** expanding smoothly on tap into the underlying 18 **Categories** with editable monthly pace limits.
4. **Central Thumb-Zone 3-Icon `+` FAB (`CaptureViewModel`):** Tapping `+` reveals **3 clean stock Material Icons without body text** (`Icons.Outlined.PhotoCamera` -> camera capture, `Icons.Outlined.AttachFile` -> file/PDF picker, `Icons.Outlined.RocketLaunch` -> 3-tap manual expense `Amount -> Category -> Confirm`), plus Android `ACTION_SEND` Share Sheet entry point.

## Interfaces

- **Consumes:** `005` `:data-room` (`MoneyRepository`); `006` `:capture-ocr` (`CaptureCoordinator`).
- **Produces:**
  - `BlagoslovMoneyTheme` (strictly `dynamicLightColorScheme` / `dynamicDarkColorScheme` + stock fallback — zero custom colors)
  - `OnboardingViewModel`, `TodayViewModel`, `BudgetViewModel`, `CaptureViewModel` with `StateFlow` UI state and `Channel` one-off navigation events
  - 4-tab `NavigationBar` (`Днес`, `Бюджет`, `Бележки`, `Още`) + center 3-icon `+` FAB scaffold

## Testing Decisions

- **Agreed Test Seam:** ViewModel state-flow unit tests + Jetpack Compose UI tests on `TestDevice.avd` against in-memory Room DB.
- **Boundary Fakes:** In-memory Room DB + `FakeCaptureCoordinator` + fixed `Clock`.
- **Worked-Literal Oracle & Edge Cases:**
  - `Днес` renders `1,173.40 €` and zero `лв.`, `JSON`, `кохорти`, `бенчмарк`, or `OCR` text nodes.
  - Clicking a **Super-Group** expands its exact canonical **Categories** (8 / 6 / 3 / 1 totaling 18).
  - Tapping `+` displays exactly 3 icon buttons (`contentDescription` for Camera / Paperclip / Rocket) with zero paragraph text.
  - Cold start to interactive `Днес` <= `400 ms` p95; `0` custom hex color constants in `:app` theme.

## Verification & SLO Gate

- `AFK`: `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug` passes `100%`; Compose UI instrumentation test passes on `TestDevice.avd`; static check confirms zero custom hex colors and zero banned jargon strings on primary tabs.

## Acceptance criteria

- [x] Stock Material 3 + `dynamicColorScheme` theme inherits host Android colors/light-dark/font with zero custom palette constants (`ADR-0005`).
- [x] Onboarding (`< 45 s`), `Днес` (`EUR`-only Safe-to-Spend), `Бюджет` (4 Super-Groups -> 18 Categories), 3-icon `+` FAB (no text), and 3-tap manual entry pass unit & Compose tests (`AppSeamTest` + Robolectric `MoneyAppUiSeamTest`).
- [x] Debug APK assembles cleanly via `./gradlew :app:assembleDebug` (plus R8-shrunk release `app-arm64-v8a-release.apk` at `25.51 MB <= 35 MB`).

## Out of Scope

- `Бележки`, `Ценови радар`, `Още` multi-account/calendar/biometrics screens (`008`), Layer 3 Expert Mode (`010`), custom branding themes (`ADR-0005`).

## Blocked by

- Blocked by `issues/005-data-room-dedup-upgrade-and-pvq.md`
- Blocked by `issues/006-capture-ocr-camerax-onnx-share-intent.md`

## User stories addressed

- User story 4, User story 5, User story 6, User story 10, User story 11, User story 17
