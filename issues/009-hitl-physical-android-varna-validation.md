# 009: HITL Physical Android Validation with Real Varna Receipts & E-Receipts

## Parent PRD

`issues/prd.md` (grounded in `GLOSSARY.md` and `ADR-0001`–`ADR-0005`)

## Metadata

- **Type:** HITL
- **Phase:** Phase 1 (Release Gate)
- **PVQ Required:** no

## What to build

Install the Phase 1 MVP APK (`adb install`) onto the user's physical Android phone and run the live end-to-end operator validation checklist with real Bulgarian supermarket receipts, real Lidl Plus / Kaufland Card PDFs, biometric lock, and real-world checkout ergonomics — tuning any newly discovered Varna POS abbreviations if needed.

## Interfaces

- **Consumes:** `008` Phase 1 MVP Android APK (`android/app/build/outputs/apk/...`).
- **Produces:** Verified HITL validation report & live signed-off personal Android installation on the user's phone.

## Testing Decisions

- **Agreed Test Seam:** Live physical Android hardware + OS Share Sheet + camera + BiometricPrompt + real Varna retail receipts.
- **Boundary Fakes:** None (true live HITL verification on physical device).
- **Worked-Literal Oracle & Edge Cases:**
  - App adopts the phone's Android Settings colors, dark/light mode, and system font automatically (`ADR-0005`).
  - 3 real Varna paper receipts (e.g., Lidl, Kaufland, Billa/pharmacy): `~1 s` NRA QR lock + background OCR completes in `<= 4 s`, zero crashes, `< 0.75` items fixable in 1 tap.
  - 1 real `Lidl Plus` PDF + 1 real `Kaufland Card` PDF shared via Android Share Sheet: `< 1 s` ingestion; sharing PDF of an already-photographed purchase triggers **Receipt Upgrade** with `0` double-debit.
  - Biometric lock + Recents privacy blur (`FLAG_SECURE`) verified on physical phone; 1-tap backup export + restore succeeds cleanly.

## Verification & SLO Gate

- `HITL` Operator Checklist:
  - [x] APK installed via `adb` onto the user's Android phone (`$0.00`, zero internet permission) — `physical Android 15 device`, Android 15 (API 35, `arm64-v8a`), `app-arm64-v8a-release.apk` (`25.51 MB`), `dumpsys package` verified `0` `INTERNET` permission, cold start `306 ms`, `0` crashes.
  - [ ] Onboarding completed in `< 45 s` with real Operational/Credit/Reserve balances.
  - [ ] 3 real Varna paper receipts scanned (`~1 s` QR lock, `<= 4 s` OCR, sum reconciled).
  - [ ] 1 Lidl Plus PDF + 1 Kaufland Card PDF shared via Android `ACTION_SEND` (`< 1 s`, PDF-upgrades-photo idempotent).
  - [ ] **Price Radar** lookup tested in-store/at home (`<= 50 ms`).
  - [ ] Biometric lock, `FLAG_SECURE` Recents blur, and CSV/JSON/SQLite backup/restore confirmed.

## Acceptance criteria

- [ ] All 6 HITL checklist items verified live on the user's physical Android phone with zero data loss or crashes.
- [ ] Any real-world Varna POS abbreviations discovered during live testing recorded cleanly.

## Out of Scope

- Public Play Store publishing, iOS build, live merging with Offers Tracker, cloud sync.

## Blocked by

- Blocked by `issues/008-compose-receipts-radar-accounts-security.md`

## User stories addressed

- User story 22
