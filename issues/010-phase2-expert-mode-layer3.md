# 010: Build Opt-In Layer 3 Expert Mode (VAT/QR Vault, Rule Editor, Rollover, Swipe Catch-up)

## Parent PRD

`issues/prd.md` (grounded in `GLOSSARY.md` and `ADR-0005`)

## Metadata

- **Type:** AFK
- **Phase:** Phase 2
- **PVQ Required:** no

## What to build

Add the opt-in **Разширен режим (Експерт)** switch inside `Още` (default OFF so Layer 1 stays untouched for beginners) unlocking four deep power modules over the existing `:data-room` DAOs with zero schema rewrite and stock Material 3 system styling (`ADR-0005`):
1. **VAT (`А/Б/В/Г`) & NRA H-18 QR Fiscal Vault:** Searchable fiscal archive showing original QR strings, FM numbers, VAT summaries, and local receipt attachments.
2. **Learned Categorization Rule Editor:** Inspect, edit, or delete user-taught POS abbreviation rules (`category_corrections`).
3. **Per-Category Rollover Envelopes:** Opt-in monthly surplus carryover toggle per category (`monthly_budgets.rollover_enabled`).
4. **15-Second *Swipe Catch-up* Batch Triage:** Fast swipe deck reviewing unconfirmed receipts/items accumulated after skipped days.

## Interfaces

- **Consumes:** `005` `:data-room` DAOs; `008` `:app` `Още` settings shell.
- **Produces:**
  - Feature-flagged `ExpertModeSettings`, `FiscalVaultScreen`, `RuleEditorScreen`, `RolloverToggle`, `SwipeCatchupScreen`.

## Testing Decisions

- **Agreed Test Seam:** ViewModel tests + Compose UI tests verifying Expert Mode OFF leaves primary tabs 100% unchanged and Expert Mode ON exposes all 4 Layer 3 modules cleanly.
- **Boundary Fakes:** Real in-memory Room DB + fixed `Clock`.
- **Worked-Literal Oracle & Edge Cases:**
  - Default `expertModeEnabled = false` -> zero Layer 3 entries visible on `Днес`, `Бюджет`, `Бележки`.
  - Deleting a learned rule reverts future classification of that POS token back to default `:core-domain` classifier.
  - Enabling rollover on a category with `25.00 €` unused in Month M carries `+25.00 €` into Month M+1 effective category limit without altering real-balance **Safe-to-Spend**.

## Verification & SLO Gate

- `AFK`: `.\gradlew.bat testDebugUnitTest :app:assembleDebug` passes `100%`; cold start remains `<= 400 ms`; zero custom hex colors introduced.

## Acceptance criteria

- [ ] All 4 Layer 3 modules work behind opt-in `Разширен режим` (default OFF) with zero regression on Phase 1 Layer 1 simplicity.
- [ ] Unit and Compose UI tests verify rollover math, rule deletion, fiscal vault queries, and swipe catch-up state transitions.

## Out of Scope

- Live merging with Blagoslov333 Offers Tracker, cloud/CRDT sync, PSD2 Open Banking, iOS app.

## Blocked by

- Blocked by `issues/008-compose-receipts-radar-accounts-security.md`

## User stories addressed

- User story 21
