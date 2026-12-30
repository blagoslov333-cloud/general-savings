# 004: Build Isolated Dormant Budget Bridge Module (:bridge-contract)

## Parent PRD

`issues/prd.md` (grounded in `GLOSSARY.md` and `ADR-0004`)

## Metadata

- **Type:** AFK
- **Phase:** Phase 0
- **PVQ Required:** no

## What to build

Implement `:bridge-contract` as a pure-Kotlin Gradle library module (zero Android UI dependencies) owning the canonical `blagoslov333.bridge.v1` schema (`EUR_TO_BGN = 1.95583`, the exact 14 shared `OFFERS_CATEGORY_GROUPS`, `integration_status = "designed_not_merged"`), the read-only `BudgetBridgeProvider` interface, `BridgeV1Context` DTOs, deterministic JSON exporter, `budget_pressure_multiplier` scoring, personal SKU baseline projection from **Price Radar**, and loyalty card detection (`lidl_plus`, `kaufland_card`). Verify exact structural and numerical parity against `data/bridge_v1_budget_context.json`.

## Interfaces

- **Consumes:** `001` Gradle `:bridge-contract` module; `002` `:core-domain` (`CanonicalTaxonomy`, `PriceRadarQuery`, `SafeToSpendSummary`).
- **Produces:**
  - `BridgeConstants.SCHEMA_VERSION = "blagoslov333.bridge.v1"`, `BridgeConstants.EUR_TO_BGN = "1.95583"`, `BridgeConstants.OFFERS_CATEGORY_GROUPS` (exact 14 Bulgarian category strings)
  - `interface BudgetBridgeProvider { fun exportBudgetContext(yearMonth: YearMonth): BridgeV1Context }`
  - `BridgeV1Serializer.toJson(context: BridgeV1Context): String`

## Testing Decisions

- **Agreed Test Seam:** `BudgetBridgeProvider.exportBudgetContext` and `BridgeV1Serializer.toJson`.
- **Boundary Fakes:** Fixed `Clock` and in-memory snapshot inputs (zero Android/DB/network dependencies).
- **Worked-Literal Oracle & Edge Cases:**
  - `categoryBudgets.size == 14` (4 household-only categories excluded).
  - Burn rate `85.4%` (`Дом и хигиена`, `2563 / 3000` cents) -> `status = "tight"`, `budgetPressureMultiplier = 1.45`, appears in `prioritySavingsCategories`.
  - Burn rate `27.2%` (`Плодове и зеленчуци`, `1766 / 6500` cents) -> `status = "comfortable"`, `budgetPressureMultiplier = 0.85`.
  - Loyalty detection from receipt items/merchants emits `["kaufland_card", "lidl_plus"]` deterministically sorted.
  - Serialized JSON contains `schema_version = "blagoslov333.bridge.v1"`, `integration_status = "designed_not_merged"`, `eur_to_bgn = 1.95583`, and zero non-existent shorthand paths.

## Verification & SLO Gate

- `AFK`: `.\gradlew.bat :bridge-contract:test` passes `100%`; module dependency check confirms zero Android UI imports (`androidx.compose.*` absent).

## Acceptance criteria

- [x] `:bridge-contract` compiles as a pure-Kotlin library exposing `BudgetBridgeProvider` and `BridgeV1Context`.
- [x] All 14 shared retail category strings, `budget_pressure_multiplier` tiers, and loyalty detections match the `blagoslov333.bridge.v1` contract.
- [x] Beginner UI modules remain strictly decoupled from `:bridge-contract`.

## Out of Scope

- Live merging or reading from `blagoslov333-cloud/general-deals`, Android `ContentProvider` IPC (`ADR-0004`), exposing raw JSON on primary tabs.

## Blocked by

- Blocked by `issues/001-jdk17-and-gradle-multi-module-root.md`
- Blocked by `issues/002-core-domain-safe-to-spend-and-pvq.md`

## User stories addressed

- User story 20
