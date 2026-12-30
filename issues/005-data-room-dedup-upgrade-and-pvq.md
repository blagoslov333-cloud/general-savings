# 005: Build Room SQLite v2 Repository, Atomic Dedup/Receipt Upgrade, Backup & PVQ Proof

## Parent PRD

`issues/prd.md` (grounded in `GLOSSARY.md`, `ADR-0002`, `ADR-0003`)

## Metadata

- **Type:** AFK
- **Phase:** Phase 1
- **PVQ Required:** yes

## What to build

Implement `:data-room` as an Android Room SQLite v2 module persisting all 12 tables (`accounts`, `income_entries`, `account_transfers`, `monthly_budgets`, `receipts`, `receipt_items`, `recurring_rules`, `manual_transactions`, `goals`, `category_corrections`, `receipt_attachments`, `merchant_aliases`, `meta_kv`) in integer EUR cents with soft-delete/UUID metadata. Wire `MoneyRepository` for transactional 2-step deduplication (exact `qr_payload` unique index + single-candidate non-QR `(merchant_slug, receipt_date, total_cents ±2)` check) and atomic **Receipt Upgrade** (digital PDF replaces prior `photo_ocr` line items, preserves `manually_corrected` category assignments + learned rules, cancels in-flight OCR flag, leaves account debit idempotent or adjusts strictly by `new_total - old_total` if no prior QR), plus `BackupManager` (1-tap CSV, JSON, and SQLite export + staging-validated atomic restore with rollback). Author and red-first prove the `ReceiptDedupUpgrade` PVQ Triad spec, seal `.formal/invariants.lock`, and update `SPEC_AUDIT.md`.

## Interfaces

- **Consumes:** `001` Gradle `:data-room`; `002` `:core-domain`; `003` `:receipt-parser`; `004` `:bridge-contract`.
- **Produces:**
  - `MoneyRepository.ingestReceipt(parsed: ParsedReceipt, accountId: String): IngestOutcome`
  - `MoneyRepository.observeTodayState(yearMonth: YearMonth): Flow<TodayState>`
  - `MoneyRepository.addAccount / addIncome / recordTransfer / settleObligation / upsertGoal / correctLineItem`
  - `MoneyRepository.clearSampleData()`
  - `RoomBudgetBridgeProvider : BudgetBridgeProvider`
  - `BackupManager.exportAll(format: ExportFormat, targetUri)` & `BackupManager.restore(sourceUri): RestoreResult`

## Testing Decisions

- **Agreed Test Seam:** `MoneyRepository`, `RoomBudgetBridgeProvider`, and `BackupManager` backed by real in-memory Room SQLite databases (never mocked DAOs).
- **Boundary Fakes:** Real in-memory Room DB + temp directory file adapter + fixed `Clock`.
- **Worked-Literal Oracle & Edge Cases:**
  - Ingest QR photo (`2485` cents) then ingest Lidl Plus PDF with same QR (`2485` cents) -> `IngestOutcome.UpgradedFromPhoto(deltaCents = 0)`, Operational Account debited once (`-2485`), manual category correction on item preserved.
  - Ingest two identical non-QR `250` cent coffees same day at same merchant -> returns `IngestOutcome.AmbiguousMatchNeedsChoice` instead of silent drop.
  - Ingest photo without QR (`2400` cents misread) then digital PDF (`2485` cents) -> `UpgradedFromPhoto(deltaCents = 85)`, Operational Account adjusted by `-85` (total debit `2485`).
  - Corrupt SQLite/JSON passed to `BackupManager.restore` -> validation fails in staging DB, live DB completely untouched (rollback invariant).
  - `clearSampleData()` wipes all `is_sample = 1` rows while preserving any real user rows.

## Verification & SLO Gate

- `AFK`: `.\gradlew.bat :data-room:testDebugUnitTest` passes `100%`; `pvq_solve` on `ReceiptDedupUpgrade` proves red-first mutation failure and green restore; `pvq_check_invariants` returns `passed=true, lock_ok=true`; `observeTodayState` query runs in `< 50 ms` on 5,000 items.

## Acceptance criteria

- [x] Room schema v2 persists all entities in integer EUR cents with unique nullable index on `qr_payload`.
- [x] Transactional 2-step dedup, atomic **Receipt Upgrade**, and staging-validated backup restore verified against real in-memory Room SQLite.
- [x] `ReceiptDedupUpgrade` PVQ Triad spec red-first proven, sealed into `.formal/invariants.lock` (`SAFETY_1..6`, `sha256:577d58b1ef31...`), and reflected in `SPEC_AUDIT.md`.

## Out of Scope

- Cloud/CRDT sync, Android `ContentProvider` cross-APK IPC (`ADR-0004`), CameraX/ONNX capture (`006`), Compose UI (`007`–`008`).

## Blocked by

- Blocked by `issues/002-core-domain-safe-to-spend-and-pvq.md`
- Blocked by `issues/003-receipt-parser-12-receipt-parity.md`
- Blocked by `issues/004-dormant-bridge-contract.md`

## User stories addressed

- User story 3, User story 14, User story 19
