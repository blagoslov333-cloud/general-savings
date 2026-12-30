# PRD: Blagoslov333 Money — Native Android Personal Finance & Bulgarian Receipt App

- **Project:** `blagoslov333` (*Благослов 333*, Owner: blagoslov333-cloud)
- **Status:** Fully Locked & Ready for Build (`prd-to-issues` → Phase 0; grounded in `GLOSSARY.md`, `ADR-0001`–`ADR-0005`, and maintainer sign-off on **Zero-Custom-Theme System Android UI**)
- **Target Horizon:** First 6 months strictly for the user's Android phone (`$0.00` extra spend, zero cloud accounts, zero paid APIs)

---

## Problem Statement

Mainstream personal finance apps fail everyday shoppers in Bulgaria for three compounding reasons:

1. **The Data-Entry Tax & Siloed Receipts:** Global budgeting apps (`YNAB`, `Actual Budget`, `Copilot`, `Monarch`, `Wallet`, `Spendee`) stop at transaction-level lump sums (*"Lidl -24.85 €"*) or demand tedious item-by-item manual entry. Meanwhile, Bulgarian supermarket loyalty apps (`Lidl Plus`, `Kaufland Card`) trap itemized digital receipts inside store-specific silos, and Bulgarian PSD2 Open Banking aggregators (`GoCardless`, `Enable Banking`, `Salt Edge`, `Tink`) no longer offer free production tiers for personal apps.
2. **Cognitive Overload & Anxiety UI:** Engineering-heavy prototypes and accounting apps expose technical jargon (`JSON contract`, `benchmark`, `cohorts`, `OCR engine`), dump 18+ raw categories at once, or punish overspending with guilt-inducing red banners — driving ~80% abandonment within 30 days.
3. **Fragmented Reality Without Checkout Utility:** Tracking supermarket receipts alone hides the real financial picture (debit card balance, cash wallet, rent, utilities, irregular freelance/benefit income, and savings goals), while lacking SKU-level price memory leaves the shopper blind at the checkout to whether an item actually increased in price compared to what they normally pay.

---

## Solution

**Blagoslov333 Money** is a standalone, local-first **Native Android** personal finance app built with a **3-Layer Progressive Disclosure** experience: a calm, jargon-free 5-second daily surface backed by an accounting-grade Bulgarian SKU ledger and a dormant read-only **Budget Bridge** (`blagoslov333.bridge.v1`) ready to connect with the separate Blagoslov333 Offers Tracker whenever the user chooses to merge them.

### Key Settled Decisions (`[Human Decision]` vs. `[Agent Call]`)

- **Audience & 6-Month Scope `[Human Decision]`:** Strictly the user's Android phone first (`$0.00` extra spend, zero cloud servers, zero mandatory accounts); iOS and multi-user sync are deferred beyond the 6-month validation window.
- **Unified Native Android Stack (`ADR-0001`) `[Human Decision]`:** Kotlin + Jetpack Compose + Room (SQLite) + CameraX + on-device PaddleOCR (`PP-OCRv5` Cyrillic via ONNX Runtime) — aligned 100% with the sibling Offers Tracker mobile architecture and `ReMind Android` so both apps merge without a rewrite.
- **Real-Balance Safe-to-Spend (`ADR-0002`) `[Human Decision]`:** The hero metric **Safe-to-Spend** equals the sum of **Operational Accounts** (`Card + Cash`) minus unpaid **Scheduled Obligations** due in the current month minus allocated **Savings Goals**, fed by first-class **Income Entries** while excluding **Reserve Accounts** (emergency buffer) from spendable liquidity.
- **Canonical EUR-Only Display `[Human Decision]`:** **Canonical Currency** is `EUR` across every user-facing screen with zero dual-currency `BGN` subtitles under amounts; legacy `BGN` receipts are deterministically converted on ingestion at the statutory rate `1.95583`.
- **Fast Hybrid Capture & Offline Fallback `[Human Decision]`:** Android `ACTION_SEND` Share Sheet imports `Lidl Plus` / `Kaufland Card` digital files in `< 1 s`; paper receipt photos lock merchant/date/total via **NRA Fiscal QR** in `~1 s` while full on-device Cyrillic OCR finishes in the background (`~2–4 s`), surfacing an amber review badge only on **Line Items** with confidence `< 0.75`. Unreadable/torn receipts fall back to a 100% offline 3-tap manual entry flow with zero cloud or PC dependency.
- **Two-Step Deduplication & Atomic Receipt Upgrade (`ADR-0003`) `[Human Decision]`:** Deduplicates by exact **NRA Fiscal QR** or `(merchant, date, total ±0.02 €)`; importing a richer digital PDF/JSON for an already-photographed purchase executes an atomic **Receipt Upgrade** replacing OCR **Line Items** while preserving manual corrections and keeping the parent **Operational Account** debit idempotent (zero double-counting).
- **Phase 1 MVP Scope `[Human Decision]`:** All four core/deep capabilities ship in Phase 1 APK: (1) 4-tab + center `+` FAB UI (`Днес`, `Бюджет` with 4 **Super-Groups** expanding to 18 **Categories**, `Бележки`, `Още`), (2) **Price Radar** (personal SKU median comparison + fast checkout lookup), (3) full **Income Entries**, **Scheduled Obligations**, and upcoming bills calendar, (4) **Savings Goals** (sinking funds) + **Biometric Lock**, App Switcher privacy blur, and 1-tap full CSV/JSON/SQLite export.
- **Dormant Budget Bridge Seam (`ADR-0004`) `[Human Decision]`:** Isolated pure-Kotlin Gradle library module `:bridge-contract` exposing read-only `BudgetBridgeProvider` (`blagoslov333.bridge.v1`, 14 shared retail **Categories**, `EUR_TO_BGN = 1.95583`) plus a hidden manual export under `Още → Интеграции`; zero bridge jargon on beginner screens.
- **Zero-Custom-Theme System Android UI (`ADR-0005`) `[Human Decision]`:** Zero custom brand colors, zero custom hex palette, and zero custom design skin — the app uses purely stock Jetpack Compose Material 3 components + Android's native `dynamicLightColorScheme(context)` / `dynamicDarkColorScheme(context)` (Material You, API 31+; stock Material 3 defaults on API < 31) and system typography, inheriting the host phone's colors, light/dark mode, and font scaling just like Android Settings. Layout structure keeps the clean single-column hierarchy with three explicit refinements:
  1. **Minimal 3-Icon `+` FAB Action Dock (No Text Cards):** Tapping the center `+` FAB reveals **3 clean stock Material Icons without body text** — **Camera** (`PhotoCamera`, scan paper receipt), **Paperclip** (`AttachFile`, attach/share PDF or e-receipt file), and **Rocket** (`RocketLaunch`, 3-tap quick expense without receipt).
  2. **Flexible Multi-Account Creation (`+ Добави сметка`):** Inside `Още → Сметки`, users can add arbitrary accounts across **Debit Card**, **Credit Card** (unpaid current-cycle spend reduces **Safe-to-Spend**), **Cash**, **Reserve Buffer**, and **Custom Account** types.
  3. **Biometric Lock + Privacy Blur Enabled by Default:** Confirmed ON by default whenever device security is enrolled.
- **Verification Discipline `[Human Decision]`:** Maximum rigor — formal PVQ Triad verification for stateful accounting invariants, AFK parity tests over the 12-receipt / 92-item benchmark corpus, Compose UI tests on the local Android emulator, and final HITL testing on the user's physical Android phone with real Varna receipts.
- **Operational Defaults `[Agent Call]`:**
  - *Pace status thresholds & clamping:* Per-category/Super-Group `spent_pct = spent_cents / limit_cents`; overall month pace bar = `total_discretionary_spent / (total_discretionary_spent + max(0, SafeToSpend))`. Status roles strictly use host `MaterialTheme.colorScheme` (zero custom hex): On-track (`spent_pct <= elapsed_month_pct + 5%`, `primary`), Approaching (`+5%` to `+15%`, `tertiary`), Over-pace (`> +15%` or `> 100%`, `errorContainer`/`onErrorContainer`). Daily pace = `max(0, SafeToSpend) / max(1, remaining_days_inclusive_of_today)` (shows `0.00 €/ден` plus a subtle `errorContainer` deficit label if `SafeToSpend <= 0`).
  - *Category confidence review cutoff:* `< 0.75` triggers a 1-tap review badge (`tertiaryContainer`); user corrections persist immediately into local learned rules at `0.99` confidence.
  - *3-Step Onboarding & Sample Seed Transition:* Step 1 enters initial **Operational Accounts** (`Card`, `Cash`) plus optional **Reserve Account** (`Buffer`); Step 2 enters monthly **Scheduled Obligations**; Step 3 triggers first receipt scan/share OR *"Разгледай с примерни данни"* (sample records carry `is_sample = true` and clear atomically via 1-tap *"Започни с моите реални данни"*).
  - *Canonical 18 Categories & 4-Super-Group Rollup (exact strings):*
    - **Храна и стоки за дома** (8 retail): `Плодове и зеленчуци`, `Месо и риба`, `Млечни и яйца`, `Хляб и печива`, `Основни храни`, `Сладки и закуски`, `Напитки и кафе`, `Дом и хигиена`.
    - **Лични, здраве и дом** (6 retail): `Козметика и дрогерия`, `Аптека и здраве`, `Бебе и деца`, `Електроника и уреди`, `Дом, ремонт и градина`, `Други`.
    - **Постоянни сметки и път** (3 household-only): `Сметки и наем`, `Транспорт и гориво`, `Абонаменти и услуги`.
    - **Хранене навън и свободно време** (1 household-only): `Хранене навън`.
    - The first 14 retail categories above are the exact 1:1 `OFFERS_CATEGORY_GROUPS` contract owned by `:bridge-contract` (the 4 household-only categories carry `offers_trackable = false`).
  - *Scheduled Obligation Settlement, Due-Day Clamping & Collision Rules:* `due_day` clamps to `min(due_day, daysInMonth)` (e.g., `31` -> `28`/`29` in February). Unpaid obligations past due from a prior month remain visible in a calm *"Просрочени"* group until paid or dismissed. Manual 1-tap *"Отбележи платено"* atomically marks the obligation settled **and** records an account-linked outflow debit on its assigned **Operational Account** (net **Safe-to-Spend** change = `0`). Auto-matching an incoming receipt/expense (same category, `±10%` amount, `±5` days of due day; tie-breaker: earliest unpaid `due_day`, then smallest amount delta, 1:1 lock) marks the obligation settled with **zero extra debit**.
  - *Savings Goals, Credit Cards & Account Transfers (No Double-Subtraction):* Explicit `AccountTransfer(from, to, amountCents, date)` moves funds between accounts (e.g., `Card <-> Cash`, `Operational <-> Reserve`, `Operational -> Credit Card` repayment). **Savings Goals** are virtual sinking-fund allocations carved strictly out of **Operational Accounts**; unpaid **Credit Card** balances count as immediate liabilities reducing **Safe-to-Spend** (`SafeToSpend = OperationalBalances - CreditCardUnpaidBalances - UnpaidObligations - OperationalGoalAllocations`); repaying a credit card from an Operational Account reduces both equally (net `0` Safe-to-Spend change), and transferring to a **Reserve Account** reduces `OperationalBalances` directly without double-subtracting via goal allocation.
  - *NRA Fiscal QR Dual-Currency Resolution:* `FM*ReceiptNo*Date*Time*Total` carries no currency flag; during the `~1 s` QR fast-lock before OCR finishes, receipts dated `>= 2026-01-01` assume `EUR` (`< 2026-01-01` assume `BGN -> EUR / 1.95583`). When background OCR finishes, text currency markers (`EUR`/`€` vs. `BGN`/`ЛВ`) matching the QR total within `±0.02` deterministically confirm or adjust the currency.
  - *Price Radar Normalization & Discount Attribution:* Normalize SKU prices to `€/кг` or `€/л` whenever pack weight/volume (`г`, `кг`, `мл`, `л`) parses cleanly, else `€/бр`; apply line-level or proportional receipt discounts for net unit price; match OCR and PDF items via shared 45+ BG POS abbreviation + Cyrillic/Latin homoglyph `normalized_name`; require `N >= 2` non-refund purchases before showing a `%` price-delta badge (`N = 1` displays neutral *"Първа покупка"*).
  - *Sum Mismatch, Refunds & 3-Tap Manual Entry:* When OCR line sum differs from receipt total by `> 0.05 €`, insert an explicit amber adjustment item *"Неразчетена разлика"* so items always reconcile to the total. Negative refund/deposit rows are supported in receipts and excluded from **Price Radar** medians. 3-tap manual entry flow is `1. Amount (€) -> 2. Category/Super-Group -> 3. Confirm` (defaulting to primary **Operational Account** with 1-tap switch). Users may add, rename, or archive multiple Operational/Reserve accounts post-onboarding.

---

## System Topology, Constraints & Performance Budgets

### System Boundaries & Invariants
- **Device-Only Trust Boundary:** 100% of financial data, receipt attachments, learned categorization rules, and OCR inference remain strictly on the Android device inside local Room SQLite storage and app-private encrypted files. Zero network permissions are required for core operation (`INTERNET` permission omitted or strictly disabled in MVP).
- **Standalone Isolation Wall:** Blagoslov333 Money runs as a completely independent APK and Room database, never touching or reading the separate Offers Tracker repository or database. Only the pure-Kotlin `:bridge-contract` module defines shared types (`14` retail **Categories**, `EUR_TO_BGN = 1.95583`, `blagoslov333.bridge.v1` schema).
- **Development vs. Runtime Boundary:** Development, Kotlin unit/Room tests, PVQ verification, and Compose UI tests run locally on the developer's workstation (requiring JDK 17 + Android SDK 36 + local AVD); runtime execution happens exclusively on the user's Android device via signed local APK installation (`adb install`).
- **Monetary Precision Invariant:** All monetary amounts inside the domain and Room database are stored in **integer EUR cents (`Long`, `amountCents`)** to eliminate floating-point rounding drift; conversion from legacy `BGN` uses exact `BigDecimal` division by `1.95583` with `HALF_UP` rounding to cents.

### Latency, Payload & Cost SLOs
- **Extra Monetary Spend:** `$0.00` (zero cloud APIs, zero OCR subscriptions, zero store fees for personal `adb` sideload).
- **Cold Start to Interactive `Днес` Screen:** `<= 400 ms` p95 on mid-range Android hardware (reads pre-indexed Room queries).
- **Share-Sheet Digital Receipt Ingestion (`Lidl Plus` / `Kaufland Card` PDF/JSON/HTML/CSV):** `<= 1,000 ms` end-to-end from OS `ACTION_SEND` intent to updated **Safe-to-Spend** balance.
- **Paper Receipt Hybrid Capture:** `<= 1,200 ms` for **NRA Fiscal QR** lock & instant ledger placeholder; `<= 4,000 ms` background on-device Cyrillic ONNX OCR + **Line Item** parsing and categorization.
- **Price Radar Search Latency:** `<= 50 ms` for live substring/normalized search across `5,000+` stored **Line Items** via SQLite indexed/FTS queries.
- **Extraction & Categorization Benchmark Floor (AFK Regression Gate):** Parity with the proven Python baseline over the 12-receipt / 92-item corpus — `12/12` receipts parsed, `>= 90/92` (`>= 97.8%`) item/price extraction, `>= 88/92` (`>= 95.6%`) zero-shot categorization, `12/12` sum reconciliation, `7/7` **NRA Fiscal QR** decoded.
- **APK Size Budget:** `<= 35 MB` arm64-v8a split APK (`<= 45 MB` universal) including bundled quantized `PP-OCRv5` Cyrillic ONNX weights, bundled offline QR scanner (`ZXing-CPP` or bundled ML Kit Barcode), and lean PDF text extraction.

---

## User Stories

### Phase 0: Core Kotlin Domain, Parser Parity & Formal Invariants
1. As a user, I want the Bulgarian receipt parser, 45+ POS abbreviation normalizer, Cyrillic/Latin homoglyph cleaner, VAT parser, and category classifier ported into a pure Kotlin domain engine meeting the AFK benchmark parity gate (`12/12` receipts, `>= 90/92` items/prices, `>= 88/92` categories, `12/12` sums, `7/7` QR against the bundled 12-receipt fixture corpus), so that the mobile app matches the proven prototype accuracy without a Python runtime.
2. As a user, I want every monetary calculation stored in exact integer EUR cents and legacy BGN totals converted automatically at `1.95583`, so that balances, sums, and reports never drift by rounding errors.
3. As a user, I want formal PVQ verification proving that **Safe-to-Spend** accounting and **Receipt Upgrade** deduplication can never double-debit an **Operational Account** or leak **Reserve Account** funds into spendable cash, so that I can trust the numbers unconditionally.

### Phase 1: Standalone Android MVP — Onboarding, Cashflow & 4-Tab Surface
4. As a user, I want a 3-step onboarding flow under 45 seconds where I enter my initial accounts (and can later add arbitrary **Debit Card**, **Credit Card**, **Cash**, **Reserve Account**, or **Custom** accounts via `+ Добави сметка` in `Още`) without bank logins or cloud registration, so that I see my live **Safe-to-Spend** figure immediately.
5. As a user, I want the `Днес` (Home) screen to show one dominant **Safe-to-Spend** EUR amount (`+ €/ден` remaining pace), a calm month-pace bar, a conditional 1-tap review card only when low-confidence items exist, top 3 spending groups, and my last 3 **Receipts**, so that I know where I stand in under 5 seconds.
6. As a user, I want the `Бюджет` screen to group spending into 4 clean **Super-Groups** by default and smoothly expand each group on tap into the underlying 18 **Categories** with editable monthly pace limits, so that the UI stays beginner-friendly without losing granularity.
7. As a user, I want to record **Income Entries** (such as social/irregular benefit, freelance payments, or project payouts) credited to a chosen **Account**, so that irregular cashflow updates my real balances and **Safe-to-Spend** immediately.
8. As a user, I want to manage **Scheduled Obligations** (rent, electricity, internet, water, subscriptions) with due days, a monthly upcoming-bills calendar view, and 1-tap "Отбележи платено" settlement, so that unpaid bills are always reserved out of **Safe-to-Spend**.
9. As a user, I want to create and fund **Savings Goals** (sinking funds such as emergency top-up, vacation, or annual insurance) whose allocated amounts automatically subtract from **Safe-to-Spend** without disappearing from my total net worth, so that savings stay protected.
10. As a user, I want every number across the entire app rendered cleanly in **Canonical Currency** (`EUR` only, right-aligned `tabular-nums`, zero `BGN` second line) and zero engineering jargon (`JSON`, `benchmark`, `cohorts`, `OCR`), so that the interface feels calm and effortless.

### Phase 1: Fast Hybrid Receipt Capture, Deduplication & Price Radar
11. As a user, I want tapping the central thumb-zone `+` button to reveal 3 clean, icon-only actions with zero explanatory paragraphs — **Camera** (scan receipt), **Paperclip** (attach/share Lidl Plus / Kaufland PDF or file), and **Rocket** (3-tap quick expense without receipt) — so that every expense enters effortlessly in under 10 seconds.
12. As a user, I want to tap "Сподели" (Share PDF/JSON/HTML/CSV) directly inside the `Lidl Plus` or `Kaufland Card` Android apps and select **Blagoslov333 Money** from the Android Share Sheet, so that every line item, discount, and total lands categorized in under 1 second without opening a file picker.
13. As a user, I want paper receipt capture to lock the **NRA Fiscal QR** (merchant, date, total) in `~1 second` with a gentle haptic tick and run on-device Cyrillic PaddleOCR in the background (`~2–4 s`), so that I can put my phone away immediately at the checkout.
14. As a user, I want automatic 2-step deduplication (exact **NRA Fiscal QR** or `(merchant, date, total ±0.02 €)`) where sharing a digital Lidl/Kaufland PDF later atomically executes a **Receipt Upgrade** replacing OCR **Line Items** without double-debiting my account, so that I never worry about scanning twice.
15. As a user, I want low-confidence **Line Items** (`< 0.75`) highlighted with a subtle amber tag on `Бележки` so I can fix the category in 1 tap and automatically save a permanent local learned rule (`0.99` confidence) for future receipts.
16. As a user, I want an instant **Price Radar** (accessible from `Още` and via quick checkout search) showing my historical median unit price, last paid price, price delta (`%`), and stores for any product I buy, so that I immediately spot fake promotions or price hikes at the shelf.
17. As a user, I want an offline 3-tap manual fallback whenever a thermal receipt is torn or completely unreadable (still saving the optional photo attachment), so that capture never blocks or requires internet.

### Phase 1: Security, Sovereignty & Dormant Bridge Contract
18. As a user, I want biometric app lock (`BiometricPrompt`) plus automatic privacy blur (`FLAG_SECURE`) in the Android app switcher enabled by default (when device lock is enrolled), so that nobody glancing over my shoulder sees my balances.
19. As a user, I want 1-tap full data export (CSV items, full JSON ledger, raw SQLite database backup) and 1-tap restore/wipe inside `Още → Сигурност и данни`, so that I own 100% of my financial records permanently.
20. As a user, I want the dormant **Budget Bridge** (`blagoslov333.bridge.v1`) isolated in `:bridge-contract` and reachable only via `Още → Интеграции` (hidden from beginner tabs), exposing live `BudgetBridgeProvider` projections (14 shared categories, **Price Radar** medians, detected loyalty cards) ready for future merging with the separate Offers Tracker.

### Phase 2: Polish, Expert Mode & Post-MVP Depth (Deferred After Phase 1 APK Validation)
21. As a user, I want an optional **Разширен режим (Експерт)** toggle in `Още` unlocking the full VAT (`А/Б/В/Г`) & **NRA Fiscal QR** fiscal vault, custom categorization rule editor, per-category rollover envelopes, and a 15-second *Swipe Catch-up* batch triage view after skipped days.
22. As a user, I want live HITL verification on my physical Android phone using real Varna paper receipts and exported Lidl Plus / Kaufland Card PDFs once the stock system-themed Compose MVP APK builds cleanly, keeping zero custom design skin until after real personal usage.

---

## Safety, Guardrails & Resilience

- **Accounting & Dedup Idempotency Invariant (PVQ-Verified):** Across any sequence of photo captures, QR locks, background OCR completions, **Receipt Upgrades**, **Income Entries**, **Account Transfers**, **Scheduled Obligation** settlements, and **Savings Goal** allocations:
  1. An **Operational Account** balance is debited **at most once** per unique purchase identity. Exact **NRA Fiscal QR** match always deduplicates/upgrades deterministically; non-QR `(merchant_slug, receipt_date, total_cents ±2)` auto-upgrades strictly when matching a single prior `photo_ocr` receipt with an incoming digital e-receipt, prompting a 1-tap *"Слей / Запази отделно"* banner on ambiguous multi-matches (e.g., two identical same-day coffees).
  2. A **Receipt Upgrade** cancels any in-flight background OCR job for that receipt, re-applies user `manually_corrected` category assignments (by `normalized_name` or `line_total_cents`) plus learned rules (`0.99`), updates `source_type` to digital, and leaves the parent account debit delta equal to `0` (adjusting strictly by `new_total_cents - old_total_cents` only if the earlier photo lacked a verified QR total).
  3. **Safe-to-Spend** never includes any **Account** where `include_in_safe_to_spend = false` (**Reserve Account**) and never double-subtracts **Savings Goals** against **Reserve Account** transfers or settled **Scheduled Obligations**.
- **Zero-Cloud & Zero-Secret Containment:** The MVP APK declares zero outbound cloud analytics, zero external LLM/OCR API keys, and zero network scraping. Receipt images and SQLite backups stay inside app-private storage (`Context.filesDir`) until the user explicitly triggers a user-initiated share/export.
- **Biometric & Recents Privacy Guardrail:** When biometric lock is enabled (`BIOMETRIC_STRONG | BIOMETRIC_WEAK | DEVICE_CREDENTIAL`; disabled gracefully if no screen lock is enrolled), app resume requires authentication, sets `WindowManager.LayoutParams.FLAG_SECURE` so Android Recents never caches screenshots, and gates incoming `ACTION_SEND` Share-Sheet UI behind unlock (gracefully rejecting unsupported MIME types or multi-file batches with a calm toast).
- **Offline Failure Recovery:** If CameraX, QR decoding, or ONNX OCR fails (blurry photo, low light, torn paper, OOM on low-end device), the capture pipeline catches the failure cleanly, preserves the partial entry or image, displays a non-technical message (*"Не успях да прочета бележката — въведи сумата за 5 сек."*), and drops directly into the 3-tap manual fallback without crashing or losing state.
- **Zero-Regression on Sibling Offers Repo:** Zero files in the separate Blagoslov333 Offers Tracker repo are modified or read during Phase 0–2.

---

## Implementation Decisions

### Resolved Architectural Decisions
- **Stack & Build Boundary:** Native Android multi-module Gradle project using Kotlin, Jetpack Compose (Material 3), Room SQLite, CameraX, bundled offline QR scanner (`ZXing-CPP` or bundled ML Kit Barcode — never unbundled Play-Services download and never ML Kit Text Recognition since ML Kit lacks offline Cyrillic!), lean offline PDF text extraction (R8-shrunk `PDFBox-Android` or native PDF stream parser), and `onnxruntime-android` running quantized PaddleOCR (`PP-OCRv5` Cyrillic/Latin) models bundled locally. Local Gradle builds require JDK 17 alongside Android SDK 36.
- **Canonical Currency & Precision:** Internal ledger stores integer EUR cents (`Long`). Legacy BGN inputs convert at `1.95583` (`BigDecimal`, `HALF_UP`). UI displays `EUR` only.
- **System-Native UI Locked (`ADR-0005`, `[Human Decision]`):** Zero custom color palette or design skin — pure stock Jetpack Compose Material 3 components + Android `dynamicLightColorScheme(context)` / `dynamicDarkColorScheme(context)` (Material You on API 31+, stock Material 3 defaults on API < 31) and system typography, inheriting the host phone's exact colors, light/dark mode, and fonts (like Android Settings). Layout preserves clean single-column rhythm, centered `EUR`-only Safe-to-Spend hero, 4 collapsible Super-Groups, icon-only 3-button `+` FAB popup (stock Material Icons: Camera / Paperclip / Rocket), flexible `+ Добави сметка` supporting Debit Card, Credit Card, Cash, Reserve, and Custom accounts, and biometrics + `FLAG_SECURE` ON by default.
- **Public Boundary DTO Contracts (`[Agent Call]`):**
  - `TodayState`: `safeToSpendCents`, `dailyPaceCents`, `operationalTotalCents`, `unpaidObligationsCents`, `goalsAllocatedCents`, `monthPaceRatio`, `pendingReviewCount`, `topSuperGroups[]`, `recentReceipts[]`.
  - `IngestOutcome`: sealed result (`Created(receiptId)`, `UpgradedFromPhoto(receiptId, deltaCents)`, `DuplicateSkipped(existingId)`, `AmbiguousMatchNeedsChoice(candidates[])`, `UnreadableFallbackRequired(imageUri)`).
  - `RawOcrRow`: `rowIndex`, `text`, `xLeft`, `xRight`, `yCenter`, `confidence`.
  - `BridgeV1Context`: `schemaVersion`, `integrationStatus`, `month`, `eurToBgn`, `budgetSummary`, `categoryBudgets[14]` (with `budgetPressureMultiplier`), `personalItemBaselines[]`, `loyaltyCardsHeld[]`.
  - `BackupManager.restore(uri)`: validates schema version, table checksums, and foreign-key integrity in a temporary staging DB before atomic swap (rolling back completely on any validation error).

### Deep Modules, Public Interfaces & Verification Modes

| Logical Deep Module | Responsibility & Encapsulated Complexity | Slim Public Interface / Contract | Phase | Verification Mode |
| :--- | :--- | :--- | :---: | :---: |
| **1. Core Domain & Ledger Engine (`:core-domain`)** | Integer-cent **Safe-to-Spend** calculator, **Operational** vs. **Reserve Account** accounting, **Income Entries**, **Scheduled Obligations** settlement, **Savings Goals** allocation, 4 **Super-Groups** ↔ 18 **Categories** rollup, 45+ Bulgarian POS abbreviation/homoglyph normalizer, and personal **Price Radar** median engine. | `SafeToSpendCalculator.compute(snapshot, month)`, `CategoryClassifier.classify(rawName, learnedRules)`, `PriceRadarQuery.lookup(query, items)` | Phase 0 | **`AFK + PVQ`** |
| **2. Receipt & E-Receipt Parser (`:receipt-parser`)** | Pure-Kotlin parser for vector PDFs (`Lidl Plus` / `Kaufland Card`), JSON/HTML (`itemsLine` / `htmlPrintedReceipt`), CSV, **NRA Fiscal QR** (`FM*ReceiptNo*Date*Time*Total`), OCR Y-row stitching, VAT (`А/Б/В/Г`) extraction, dual `EUR`/`BGN` normalization, and line-sum reconciliation. | `ReceiptParser.parseDigital(bytes, mimeType)`, `ReceiptParser.parseOcrRows(rows, qrPayload)`, `NraQrParser.parse(raw)` | Phase 0 | **`AFK`** |
| **3. Dormant Budget Bridge (`:bridge-contract`)** | Pure-Kotlin read-only contract (`blagoslov333.bridge.v1`) owning the 14 shared retail **Categories**, `EUR_TO_BGN = 1.95583`, category `budget_pressure_multiplier`, **Price Radar** baselines, and detected loyalty cards. Zero Android UI dependencies. | `BudgetBridgeProvider.exportBudgetContext(month): BridgeV1Context` | Phase 0 | **`AFK`** |
| **4. Offline Storage & Dedup Repository (`:data-room`)** | Room SQLite schema v2 (`accounts`, `income_entries`, `monthly_budgets`, `receipts`, `receipt_items`, `recurring_rules`, `manual_transactions`, `goals`, `category_corrections`, `receipt_attachments`, `merchant_aliases`, `meta_kv`), transactional 2-step deduplication, atomic **Receipt Upgrade**, and 1-tap CSV/JSON/SQLite export/restore. | `MoneyRepository.ingestReceipt(parsed, accountId): IngestOutcome`, `MoneyRepository.observeTodayState(month): Flow<TodayState>`, `BackupManager.exportAll(format)` | Phase 1 | **`AFK + PVQ`** |
| **5. On-Device Capture & OCR Pipeline (`:capture-ocr`)** | CameraX preview + auto-edge crop, live **NRA Fiscal QR** fast-lock (`~1 s`), background `WorkManager`/Coroutine queue invoking `onnxruntime-android` (`PP-OCRv5` Cyrillic) + PDF vector text extractor (`PDFBox-Android`), and Android `ACTION_SEND` Share Sheet intent intake. External OS/camera/ONNX calls hidden behind narrow boundary adapters. | `CaptureCoordinator.capturePhoto(imageUri, accountId)`, `CaptureCoordinator.importSharedUri(uri, mimeType)` | Phase 1 | **`AFK + HITL`** |
| **6. Mobile Compose UI & Security Shell (`:app`)** | 3-Layer Progressive Disclosure stock Jetpack Compose Material 3 UI (`Onboarding < 45 s`, 4 bottom tabs `Днес`/`Бюджет`/`Бележки`/`Още` + center 3-icon `+` FAB, **Price Radar** checkout lookup, 1-tap review correction, multi-account CRUD, hidden `Още → Интеграции` bridge viewer), `BiometricPrompt` lock, `FLAG_SECURE` privacy blur, and zero-custom-theme Android Dynamic Color (`dynamicColorScheme`) inheriting host system colors/fonts. | Unidirectional state-flow ViewModels (`OnboardingViewModel`, `TodayViewModel`, `BudgetViewModel`, `ReceiptsViewModel`, `RadarViewModel`, `CaptureViewModel`, `MoreViewModel`) with `Channel` one-off navigation events | Phase 1 | **`AFK + HITL`** |
| **7. Phase 2 Expert Modules (`:app` Layer 3)** | Opt-in **Разширен режим**: VAT & **NRA Fiscal QR** fiscal vault, learned-rules editor, per-category rollover envelopes, and 15-second *Swipe Catch-up* triage. | Feature-flagged screens reading existing `:data-room` DAOs | Phase 2 | **`AFK + HITL`** |

### Phased Dependency Order
1. **UI & System Theme Sign-Off (COMPLETE — `ADR-0005`):** the user locked Zero-Custom-Theme System Android UI (stock Material 3 + Android Dynamic Color, clean single-column layout) + 3-icon minimal `+` FAB + multi-account creation (including Credit Cards).
2. **Phase 0 (Pure Kotlin Core + PVQ):** Install JDK 17 -> scaffold Gradle multi-module Android project -> build & verify `:core-domain`, `:receipt-parser`, `:bridge-contract` + PVQ Triad specs (`SafeToSpendBalance`, `ReceiptDedupUpgrade`) -> pass 12-receipt / 92-item parity suite.
3. **Phase 1 (Working Android MVP APK):** Build `:data-room` (Room v2 + atomic dedup/upgrade + backup/export) -> `:capture-ocr` (CameraX + QR + ONNX `PP-OCRv5` + `ACTION_SEND` Share PDF) -> `:app` (stock Material 3 + Android Dynamic Color, zero custom colors, 4 tabs + 3-icon `+` FAB + Onboarding + Price Radar + Income/Bills/Goals + multi-account CRUD + default Biometrics) -> run Compose UI tests on `TestDevice.avd` -> install APK via `adb` on the user's physical phone for HITL validation.
4. **Phase 2 (Layer 3 Expert Modules):** Add opt-in Expert Mode screens without changing Phase 1 schema or Layer 1 simplicity.

---

## Testing Decisions

### Testing Philosophy
- Verify observable behavior exclusively through public module interfaces (`SafeToSpendCalculator`, `ReceiptParser`, `MoneyRepository`, `CaptureCoordinator`, ViewModel state flows).
- Inject fakes **only** at true external system boundaries: clock/date provider, ONNX OCR engine adapter, CameraX/QR frame provider, Android `ContentResolver`/file system, and `BiometricPrompt` gate. Never mock internal domain classes or Room DAOs (use real in-memory Room SQLite databases in unit/instrumentation tests).

### AFK Automated Verification Matrix

| Module | Behaviors Verified | Injected Boundary Fakes |
| :--- | :--- | :--- |
| `:core-domain` | Integer-cent **Safe-to-Spend** math (`Operational − Unpaid Obligations − Goals`, excluding **Reserve Accounts**); `BGN -> EUR` conversion (`1.95583`); 4 **Super-Groups** rollup; 45+ Bulgarian POS abbreviations & Cyrillic/Latin homoglyphs; **Price Radar** median/delta calculation; learned-rule precedence (`0.99`). | Fixed `Clock` |
| `:receipt-parser` | Full regression parity against the existing 12-receipt / 92-item benchmark corpus (3 real Wikimedia photos' OCR rows, 6 BG H-18 receipts, 3 Lidl Plus / Kaufland Card PDF & JSON e-receipts); `12/12` totals/sums reconciled; `7/7` **NRA Fiscal QR** parsed; `>= 90/92` items & `>= 88/92` categories. | Fixture byte streams (zero live network) |
| `:bridge-contract` | Exact `blagoslov333.bridge.v1` JSON serialization parity (`14` shared categories, `budget_pressure_multiplier`, `personal_item_baselines`, detected `lidl_plus` & `kaufland_card`). | Fixed `Clock` |
| `:data-room` | Transactional 2-step dedup (exact QR match & `(merchant, date, total ±0.02 €)`); atomic **Receipt Upgrade** (photo -> PDF replaces OCR items, preserves manual edits, `0` double-debit); CSV/JSON/SQLite export & round-trip restore. | Real in-memory Room SQLite + temp directory |
| `:capture-ocr` | Hybrid QR-first fast lock -> background OCR completion -> amber badge `< 0.75`; graceful offline manual fallback on OCR failure/corrupt image; Android `ACTION_SEND` PDF/JSON routing. | `FakeOcrEngine`, `FakeQrDecoder`, `FakeUriReader` |
| `:app` (Compose UI) | Onboarding `< 45 s` flow; EUR-only display (zero `лв.` / `JSON` / `кохорти` strings on primary tabs); 4 **Super-Groups** expand/collapse to 18 **Categories**; 1-tap amber category fix; **Price Radar** search; biometric gate state; 0 crashes on `TestDevice.avd`. | Fake repositories / in-memory Room DB + `FakeBiometricGate` |

### PVQ Formal Verification Requirements (`AFK + PVQ`)
Author PVQ Triad specs (safety, reachability canary, weak-fairness liveness) with red-first mutation verification before sealing `.formal/invariants.lock` and emitting `SPEC_AUDIT.md` for two critical stateful machines:
1. **`ReceiptDedupUpgrade`:** Proves idempotent **Operational Account** debit across concurrent/sequential QR lock, background OCR finish, duplicate scan, and digital PDF **Receipt Upgrade**, plus preservation of manual corrections.
2. **`SafeToSpendBalance`:** Proves **Safe-to-Spend** conservation across **Income Entries**, **Operational** vs. **Reserve** transfers, **Scheduled Obligation** accrual/settlement, and **Savings Goal** allocations (no reserve leakage, no double-subtraction of settled obligations).

### HITL Verification Matrix (the user's Physical Android Phone)
1. Install signed local APK via `adb` onto the user's physical Android phone.
2. Scan 3 real Varna supermarket paper receipts (e.g., Lidl, Kaufland, Billa/pharmacy) under real store/home lighting — verify `~1 s` **NRA Fiscal QR** lock, background OCR accuracy, and `<= 5 s` perceived flow.
3. Share 1 real digital receipt PDF directly from `Lidl Plus` and 1 from `Kaufland Card` via Android Share Sheet (`ACTION_SEND`) — verify `< 1 s` ingestion and atomic **Receipt Upgrade** if the same receipt was photographed earlier.
4. Test biometric lock + Android Recents privacy blur (`FLAG_SECURE`) and 1-tap CSV/JSON/SQLite backup restore on real device.

### Prior Art & Workspace Tooling Baseline
- **Existing Proven Baseline:** Python prototype (`12/12` receipts, `92/92` items, `90/92` categorized, `7/7` NRA QR, `7 passed` pytest, `$0.00` spend) remains intact as the reference oracle during porting.
- **Verified Local Machine Tooling:** `Android SDK 36` (`build-tools 36.0.0`, `platform-tools/adb.exe`, `android` CLI, `TestDevice.avd`), `Python 3.12.10`, `Node v26.13.1`, `Git`. **Prerequisite for Phase 0:** Install/configure **JDK 17** (`JAVA_HOME`) since current `java` on PATH is JDK `1.8.0_511`.

---

## Out of Scope

- **Cloud Accounts, Multi-Device Sync & iOS App:** Explicitly deferred past the 6-month Android-only personal validation phase.
- **Live Merging with Blagoslov333 Offers Tracker:** The separate Offers Tracker stays completely untouched until the user explicitly approves merging via `:bridge-contract`.
- **PSD2 Open Banking Bank Sync:** Excluded from MVP (`$0.00` constraint; GoCardless free tier retired for new signups; Enable Banking / Salt Edge / Tink lack free production plans).
- **Automated Lidl Plus / Kaufland Card Credential Scraping:** Strictly excluded (reCAPTCHA Enterprise / private OAuth PKCE; never bypassed — official app Share PDF is the lawful primary path).
- **Public Play Store / App Store Publishing:** Deferred until after personal validation (avoids `$25`/`$99` store fees and legal/compliance overhead in MVP).

### Anti-Goals (Failure Conditions Even If Code Passes Tests)
1. **Capture Friction (`> 5–10 s`):** Any flow forcing multi-screen confirmations or fixing dozens of rows per shopping trip fails.
2. **Accounting / Engineering Noise:** Any appearance of technical jargon (`JSON`, `benchmark`, `cohorts`, `OCR`), dual BGN clutter, uncollapsed 18-row tables on the primary surface, or guilt-inducing neon red alerts fails.
3. **Incomplete Cashflow Picture:** Tracking only supermarket receipts while hiding real account balances, rent, bills, irregular income, or savings goals fails.
4. **Zero Checkout Utility:** Shipping an MVP where the user cannot immediately check on his phone at the shelf whether a product's price jumped compared to his own purchase history fails.

---

## Further Notes

- **JDK 17 Preflight:** First ticket in `prd-to-issues` must verify/install JDK 17 (`Eclipse Temurin 17` via `winget` or local portable JDK) and validate `./gradlew test` cleanly before feature slices start.
- **Bundled ONNX Weights Strategy:** Reuse the exact quantized `PP-OCRv5` Cyrillic/Latin ONNX models already validated in the Python `RapidOCR` baseline (`12/12` receipts, `92/92` items) inside Android `assets/models/` (arm64-v8a target keeps APK lean and 100% offline).
- **Handoff to `prd-to-issues` & `ralph`:** All decisions (including `ADR-0005` Zero-Custom-Theme System Android UI) and Blind Builder audit checks are complete. Slice this PRD into vertical tracer-bullet issues (`issues/001-*.md`..`issues/NNN-*.md`) starting with JDK 17 + Gradle multi-module root + `:core-domain` / PVQ Triad specs, then `:receipt-parser` 12-receipt parity, then `:data-room`, `:capture-ocr`, and `:app` stock Compose screens.
