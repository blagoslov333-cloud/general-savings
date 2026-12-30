# 002: Build Pure-Kotlin Core Domain Engine and SafeToSpendBalance PVQ Proof

## Parent PRD

`issues/prd.md` (grounded in `GLOSSARY.md`, `ADR-0002`, `ADR-0005`)

## Metadata

- **Type:** AFK
- **Phase:** Phase 0
- **PVQ Required:** yes

## What to build

Implement `:core-domain` as a pure-Kotlin deep module (zero Android dependencies) covering integer EUR-cent (`Long`) accounting, exact `BGN -> EUR` conversion (`1.95583`, `BigDecimal`, `HALF_UP`), **Operational Accounts** vs. **Credit Card Accounts** vs. **Reserve Accounts**, **Income Entries**, **Account Transfers**, **Scheduled Obligations** (with end-of-month `due_day` clamping, prior-month overdue pinning, 1-tap settlement debit vs. auto-match zero-debit rules), **Savings Goals** (carved strictly from Operational Accounts, zero double-subtraction), the real-balance **Safe-to-Spend** + pace/daily-pace calculator, the canonical 18 **Categories** ↔ 4 **Super-Groups** rollup, the 45+ Bulgarian POS abbreviation + Cyrillic/Latin homoglyph normalizer & category classifier (with `0.99` learned-rule precedence and `< 0.75` review cutoff), and the personal **Price Radar** unit-price median engine (`€/кг`, `€/л`, `€/бр`, `N >= 2` delta threshold, refund exclusion). Author and red-first prove the `SafeToSpendBalance` PVQ Triad spec, seal `.formal/invariants.lock`, and emit `SPEC_AUDIT.md`.

## Interfaces

- **Consumes:** `001` Gradle `:core-domain` pure-Kotlin target.
- **Produces:**
  - `MoneyCents` (`Long` EUR cents) & `CurrencyConverter.bgnToEurCents(bgn: BigDecimal): Long`
  - `CanonicalTaxonomy`: 18 canonical `Category` values, 4 `SuperGroup` rollups, 14 `OFFERS_CATEGORY_GROUPS` subset
  - `SafeToSpendCalculator.compute(snapshot: LedgerSnapshot, yearMonth: YearMonth, today: LocalDate): SafeToSpendSummary`
  - `ObligationMatcher.matchExpense(expense, unpaidObligations): Long?` & `ObligationSettler.settleManually(...)`
  - `CategoryClassifier.classify(rawName: String, learnedRules: Map<String, Category>): ClassificationResult`
  - `PriceRadarQuery.lookup(query: String, items: List<PriceHistoryItem>): List<PriceRadarEntry>`

## Testing Decisions

- **Agreed Test Seam:** Public `:core-domain` APIs (`SafeToSpendCalculator`, `CurrencyConverter`, `CategoryClassifier`, `ObligationMatcher`, `PriceRadarQuery`) — never internal regex/helper functions.
- **Boundary Fakes:** Inject deterministic `LocalDate` / fixed `Clock`; zero Android/DB/network dependencies.
- **Worked-Literal Oracle & Edge Cases:**
  - `Operational(145000 + 18000) - CreditCard(8500) - UnpaidObligations(15660) - Goals(30000)` with `Reserve(250000)` -> `SafeToSpend = 108840` cents (`1,088.40 €`), Reserve `250000` strictly excluded.
  - `AccountTransfer(Operational -> CreditCard, 8500)` -> `Operational` `-8500`, `CreditCard` `-8500`, net `SafeToSpend` delta = `0`.
  - `AccountTransfer(Operational -> Reserve, 20000)` -> `Operational` `-20000`, `Reserve` `+20000`, `SafeToSpend` `-20000` (never double-subtracted by Goals).
  - Manual `"Отбележи платено"` (`1950` cents) -> `Operational` `-1950` AND `UnpaidObligations` `-1950`, net `SafeToSpend` delta = `0`; auto-match against existing receipt -> `0` extra account debit.
  - `bgnToEurCents("19.56")` -> `1000` cents (`10.00 €`); `due_day = 31` in `2026-02` -> clamps to `2026-02-28`; `SafeToSpend <= 0` -> `dailyPaceCents = 0`, `deficitCents = abs(SafeToSpend)`; `PriceRadar` with `N = 1` -> `deltaPct = null` (`Първа покупка`), `N = 2` (`7.30` median, `7.20` last) -> `-1%`, negative refund rows excluded.

## Verification & SLO Gate

- `AFK`: `.\gradlew.bat :core-domain:test` passes `100%`; `pvq_solve` on `SafeToSpendBalance` Triad spec proves red-first failure under concrete mutation and green pass after restore; `pvq_check_invariants` returns `passed=true, lock_ok=true`; `PriceRadarQuery.lookup` over `5,000` synthetic items completes in `<= 50 ms`.

## Acceptance criteria

- [x] All `:core-domain` public interfaces implemented in integer EUR cents with zero floating-point drift.
- [x] All worked-literal edge cases (credit card repayment, reserve isolation, due-day clamping, manual vs. auto-match obligation settlement, 45+ BG POS abbreviations/homoglyphs, Price Radar normalization) verified by failing-first TDD tests.
- [x] `SafeToSpendBalance` PVQ Triad spec authored, red-first mutation proven, sealed into `.formal/invariants.lock`, and recorded in 3-line `SPEC_AUDIT.md`.

## Out of Scope

- Room SQLite persistence (`005`), receipt OCR/PDF parsing (`003`), Compose UI (`007`–`008`), PSD2 Open Banking, cloud sync, multi-currency wallet balances beyond conversion to Canonical Currency (`EUR`).

## Blocked by

- Blocked by `issues/001-jdk17-and-gradle-multi-module-root.md`

## User stories addressed

- User story 2, User story 3, User story 7, User story 8, User story 9, User story 16
