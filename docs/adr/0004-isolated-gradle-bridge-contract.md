# ADR-0004: Isolated Gradle `:bridge-contract` Module for Dormant `blagoslov333.bridge.v1`

The read-only budget bridge (`blagoslov333.bridge.v1`) will live inside a standalone Kotlin/Gradle library module (`:bridge-contract`) exposing a typed `BudgetBridgeProvider` interface and a hidden manual JSON export under `Още → Интеграции`, while keeping Blagoslov333 Money and Blagoslov333 Offers as separate APKs during the standalone phase. Because both apps now share Kotlin + Jetpack Compose + Room (`ADR-0001`), keeping the contract as a pure Gradle module guarantees zero UI pollution on beginner screens today and zero schema rewrite or IPC overhead when merging the Offers feature module onto the same Room database later.

## Considered Options
- **Android `ContentProvider` IPC Between Separate APKs** — Rejected for v1: enables live cross-APK reads before merging, but adds signing-key/permission security surface and binder serialization complexity before approving a merge of the two apps.
- **Manual JSON File Export Only** — Rejected: loses compile-time type safety on the 14 shared retail categories, `EUR_TO_BGN = 1.95583`, and `BudgetBridgeProvider` schema across the two repos.

## Consequences
- `:bridge-contract` depends only on pure Kotlin types (zero Android UI dependencies) and owns the canonical `14` shared `OFFERS_CATEGORY_GROUPS` and `EUR_TO_BGN` constant.
- Beginner screens (`Днес`, `Бюджет`, `Бележки`) never import or render raw bridge/JSON details.
