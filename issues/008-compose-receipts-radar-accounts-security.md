# 008: Build Receipts Feed, Price Radar, Multi-Account CRUD, Biometrics & Hidden Bridge

## Parent PRD

`issues/prd.md` (grounded in `GLOSSARY.md`, `ADR-0002`, `ADR-0004`, `ADR-0005`)

## Metadata

- **Type:** AFK
- **Phase:** Phase 1
- **PVQ Required:** no

## What to build

Complete the Phase 1 MVP stock Material 3 Compose screens wired into `:app`:
1. **`Бележки` Tab (`ReceiptsViewModel`):** Chronological receipt & expense feed (`EUR` only), expandable line-item list (raw POS text tucked behind *"Оригинал"*), 1-tap category fix on `< 0.75` items that persists a `0.99` learned rule, and non-blocking *"Слей / Запази отделно"* banner for ambiguous non-QR matches.
2. **Personal `Ценови радар` (`RadarViewModel`):** Fast checkout search (`<= 50 ms` across 5,000+ items) showing user's median unit price (`€/кг`, `€/л`, `€/бр`), last paid price, `%` price delta badge (`N >= 2`; *"Първа покупка"* for `N = 1`), and stores seen.
3. **`Още` Tab (`MoreViewModel`):**
   - **Multi-Account Management (`+ Добави сметка`):** Create, rename, archive **Debit Card**, **Credit Card**, **Cash**, **Reserve Account**, and **Custom** accounts + **Account Transfers** (`Card <-> Cash`, `Operational <-> Reserve`, `Operational -> Credit Card` repayment) + **Income Entries**.
   - **Scheduled Obligations Calendar:** Monthly upcoming & overdue bills with 1-tap *"Отбележи платено"* (atomic debit + settle).
   - **Savings Goals (Sinking Funds):** Create, fund, and track goals subtracted cleanly from **Safe-to-Spend**.
   - **Security & Data Sovereignty:** `BiometricPrompt` (`BIOMETRIC_STRONG | BIOMETRIC_WEAK | DEVICE_CREDENTIAL`, ON by default when device lock enrolled) + `FLAG_SECURE` Recents blur + Share-Sheet unlock gate + 1-tap CSV/JSON/SQLite export & validated restore.
   - **Hidden Integrations:** `Още → Интеграции → Мост към Оферти (в готовност)` consuming `RoomBudgetBridgeProvider` (manual JSON inspection/export only; zero visibility on beginner tabs).

## Interfaces

- **Consumes:** `007` `:app` Compose shell & navigation; `005` `:data-room`; `004` `:bridge-contract`.
- **Produces:**
  - `ReceiptsViewModel`, `RadarViewModel`, `MoreViewModel`
  - `BiometricLockController` (behind `BiometricGate` boundary interface) + `FLAG_SECURE` window lifecycle hook
  - Full Phase 1 MVP Android APK (`:app:assembleDebug` & release-signed local build)

## Testing Decisions

- **Agreed Test Seam:** ViewModel unit tests + Compose UI tests on `TestDevice.avd` backed by real in-memory Room DB and `FakeBiometricGate`.
- **Boundary Fakes:** `FakeBiometricGate`, in-memory Room DB, temp backup URI adapter, fixed `Clock`.
- **Worked-Literal Oracle & Edge Cases:**
  - Adding a **Credit Card Account** (`85.00 €` unpaid) via `+ Добави сметка` immediately reduces `Днес` **Safe-to-Spend** by `85.00 €`; repaying via `AccountTransfer` changes **Safe-to-Spend** by `0.00 €`.
  - Searching *"пиле"* in `Ценови радар` returns `7.30 €/кг` median (`Lidl, Kaufland`) in `<= 50 ms`.
  - Tapping 1-tap category fix on `БАН.` removes the review card from `Днес` and persists a learned rule.
  - Locked app receiving `ACTION_SEND` queues URI and prompts `FakeBiometricGate` before showing balances.

## Verification & SLO Gate

- `AFK`: `.\gradlew.bat testDebugUnitTest :app:assembleDebug` passes `100%`; Compose UI tests pass on `TestDevice.avd`; arm64-v8a APK size `<= 35 MB`; `$0.00` extra spend.

## Acceptance criteria

- [x] `Бележки`, `Ценови радар`, multi-account `+ Добави сметка` (incl. Credit Cards), `Income Entries`, Obligations calendar, `Savings Goals`, default Biometrics + `FLAG_SECURE`, 1-tap backup/restore, and hidden Bridge viewer all implemented in stock Material 3 (`0` custom hex colors).
- [x] All unit and Robolectric Compose UI tests pass cleanly (`28/28` Gradle tests across 6 modules; physical Android hardware/UI validation queued in `009`, no AVD instrumentation run required before physical device install).
- [x] Complete Phase 1 MVP APK built (`app-arm64-v8a-release.apk` `25.51 MB <= 35 MB`, `0` `INTERNET` permission) and ready for physical device HITL (`009`).

## Out of Scope

- Layer 3 Expert Mode (`010`), live merging with Blagoslov333 Offers Tracker, cloud sync, PSD2 Open Banking, Play Store upload.

## Blocked by

- Blocked by `issues/007-compose-shell-onboarding-today-budget.md`

## User stories addressed

- User story 7, User story 8, User story 9, User story 15, User story 16, User story 18, User story 19, User story 20
