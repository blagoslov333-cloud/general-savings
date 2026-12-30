# General Savings (`com.blagoslov333.money`)

**100% offline-first native Android personal finance application (Kotlin + Jetpack Compose + Room + on-device PaddleOCR ONNX) and `$0.00` marginal-cost Python receipt-parsing & benchmark prototype**, purpose-built for **real-balance Safe-to-Spend cashflow**, **Bulgarian Ordinance H-18 fiscal receipt & digital e-receipt capture**, **SKU-level Price Radar**, and a **dormant typed read-only bridge** toward the sibling weekly-offers tracker ([`blagoslov333-cloud/general-deals`](https://github.com/blagoslov333-cloud/general-deals)).

- **Operating cost:** **`$0.00`/month** (100% on-device OCR/QR/PDF/SQLite, zero cloud APIs, zero backend servers, zero accounts, zero telemetry).
- **Privacy boundary:** Declares **zero `INTERNET` permission** in `AndroidManifest.xml`, disables Android cloud backup (`android:allowBackup="false"`), protects Recents with `FLAG_SECURE`, and gates access with `BiometricPrompt`.
- **Canonical currency:** Official **EUR (`€`)** integer cents (`Long`) across the entire domain and ledger, with deterministic legacy **BGN (`лв.`)** ingestion conversion at the statutory peg `1 EUR = 1.95583 BGN` (`RoundingMode.HALF_UP`).
- **Formal verification:** Critical accounting (`SafeToSpendCalculator.compute`) and deduplication (`MoneyRepository.ingestReceipt`) invariants are formally checked with PVQ Triad specs (`.formal/invariants.lock`, `specs/formal/`, `SPEC_AUDIT.md`).

---

## Table of Contents

1. [System Architecture Overview](#1-system-architecture-overview)
2. [Repository & Module Structure](#2-repository--module-structure)
3. [Data Sources & Sync Strategy (Offline MVP + Bridge / Future Daily Sync)](#3-data-sources--sync-strategy-offline-mvp--bridge--future-daily-sync)
4. [Database Architecture (Room SQLite v4 & Prototype Schema)](#4-database-architecture-room-sqlite-v4--prototype-schema)
5. [Receipt Capture, OCR & Deduplication Pipeline](#5-receipt-capture-ocr--deduplication-pipeline)
6. [Categorisation, Price Radar & Accounts / Safe-to-Spend Logic](#6-categorisation-price-radar--accounts--safe-to-spend-logic)
7. [Build, Test & Run Instructions](#7-build-test--run-instructions)
8. [Security, Privacy & Additional Architecture Docs](#8-security-privacy--additional-architecture-docs)

---

## 1. System Architecture Overview

General Savings follows a **clean multi-module Android architecture** backed by pure-JVM domain and parser libraries, an isolated Room persistence layer, an on-device capture/OCR pipeline, and a zero-custom-theme Material 3 Dynamic Color UI (`ADR-0001`–`ADR-0005`). A reference Python package (`src/blagoslov333_money/`) provides the original 12-receipt / 92-item accuracy benchmark harness and optional local FastAPI web prototype.

```mermaid
flowchart LR
    subgraph INPUTS["On-Device Data Sources ($0, Zero Network)"]
        I1["CameraX Paper Receipts\nNRA H-18 Fiscal QR + Photo"]
        I2["Android Share Sheet (ACTION_SEND)\nLidl Plus / Kaufland Card\nPDF · JSON · HTML · CSV · Image"]
        I3["Quick Manual Entry\nExpenses · Incomes · Transfers\nObligations · Goals"]
        I4["Local Backup Files\nCSV · JSON v2 · SQLite"]
    end

    subgraph CAPTURE["Capture & Parsing Modules"]
        C1[":capture-ocr\nCaptureCoordinator\nZXing QR (~1s) + PDFBox-Android\nOnnxPaddleOcrAdapter (PP-OCRv6/v5)"]
        C2[":receipt-parser (Pure JVM)\nNraQrParser + ReceiptParser\nDual EUR/BGN (1.95583) · VAT · Discounts"]
    end

    subgraph DOMAIN["Core Logic & Persistence"]
        D1[":core-domain (Pure JVM)\nSafeToSpendCalculator · LedgerTransitions\nObligationMatcher · CategoryClassifier\nPriceRadarQuery · CanonicalTaxonomy (18)"]
        D2[":data-room (Room SQLite v4)\n13 Entities · 2-Step Dedup & PDF Upgrade\nLearned Rules · BackupManager"]
        D3["PVQ Formal Specs\nsafe_to_spend_balance (38 states)\nreceipt_dedup_upgrade (29 states)"]
    end

    subgraph UI["Native Android UI (:app)"]
        U1["MainActivity\nBiometricPrompt + FLAG_SECURE\nACTION_SEND Intent Queue"]
        U2["Stock Material You Compose UI\n4 Tabs: Днес · Бюджет · Бележки · Още\n+ Stats · Price Radar · Reinforced Filter"]
    end

    subgraph BRIDGE["Dormant Integration Seam (ADR-0004)"]
        B1[":bridge-contract (Pure JVM)\nblagoslov333.bridge.v1\n14 Shared Retail Categories + Baselines"]
        B2["Sibling App: General Deals\n(blagoslov333-cloud/general-deals)\nDaily 05:30 UTC Brochure Catalog"]
    end

    I1 & I2 --> C1 --> C2 --> D2
    I3 --> D2
    I4 <--> D2
    D1 <--> C2
    D1 <--> D2
    D3 -. "proves invariants" .-> D1 & D2
    D2 --> U2
    U1 --> U2
    D2 --> B1
    B1 -. "dormant / opt-in JSON export" .-> B2
```

---

## 2. Repository & Module Structure

The Android app is structured into **6 Gradle modules** enforcing strict dependency boundaries (pure-JVM logic has zero Android framework dependencies):

```text
general-savings/
├── android/                                            # Multi-module Gradle project (AGP 9.0.1, Kotlin 2.2.10, SDK 36, minSdk 26)
│   ├── settings.gradle.kts                             # Declares 6 modules: :core-domain, :receipt-parser, :bridge-contract, :data-room, :capture-ocr, :app
│   ├── gradle/libs.versions.toml                       # Version catalog (Compose BOM 2026.03.01, Room 2.7.2, CameraX 1.4.2, ONNX Runtime 1.20.0, ZXing 3.5.3, PDFBox 2.0.27)
│   │
│   ├── core-domain/                                    # [Pure JVM] Accounting, taxonomy, classifier & Price Radar (zero Android deps)
│   │   └── .../money/domain/
│   │       ├── CanonicalTaxonomy.kt                    # 4 Super-Groups -> 18 Canonical Categories (14 shared with General Deals + 4 household)
│   │       ├── CategoryClassifier.kt                   # Cyrillic<->Latin homoglyph canonicalizer, 45+ BG POS abbreviations, keyword & learned-rule matcher
│   │       ├── CurrencyConverter.kt                    # Exact BigDecimal EUR_TO_BGN = 1.95583 -> integer EUR cents (Long)
│   │       ├── LedgerModels.kt                         # AccountKind (OPERATIONAL, CREDIT_CARD, RESERVE), ScheduledObligation, SavingsGoal, IncomeEntry, AccountTransfer
│   │       ├── SafeToSpendCalculator.kt                # Real-balance SafeToSpendCalculator, LedgerTransitions, ObligationMatcher [PVQ-LOCKED]
│   │       └── PriceRadarQuery.kt                      # Multipack/single-pack unit-price normalizer (€/кг, €/л, €/бр) & personal SKU median engine
│   │
│   ├── receipt-parser/                                 # [Pure JVM] Bulgarian Ordinance H-18 fiscal & digital e-receipt parser
│   │   └── .../money/parser/
│   │       ├── NraQrParser.kt                          # Parses FM*ReceiptNo*YYYY-MM-DD*HH:MM:SS*Total & reconciles EUR vs pre-2026 BGN
│   │       ├── ReceiptModels.kt                        # RawOcrRow, ParsedLineItem, VatBreakdown, ParsedReceipt
│   │       └── ReceiptParser.kt                        # 16 canonical BG/EU chains, OCR noise repair, weighted qty*unit, discounts, VAT breakdown, PDF/JSON/HTML/CSV parsing
│   │
│   ├── bridge-contract/                                # [Pure JVM] Isolated read-only Offers Bridge (ADR-0004)
│   │   └── .../money/bridge/
│   │       └── BridgeContract.kt                       # blagoslov333.bridge.v1 DTOs, BudgetBridgeProvider, pressure tiers, loyalty card detection, Gson serializer
│   │
│   ├── data-room/                                      # [Android Library] Room SQLite v4 persistence, dedup & backup/restore
│   │   └── .../money/data/
│   │       ├── MoneyEntities.kt                        # 13 Room @Entity tables with FKs, unique QR index & query indexes
│   │       ├── MoneyDatabase.kt                        # MoneyDao, MoneyDatabase (v4), MIGRATION_2_3, MIGRATION_3_4
│   │       ├── MoneyDataModels.kt                      # IngestOutcome, DuplicateResolution, UnifiedHistoryEntry, BudgetState, PeriodStatsState, ExportFormat
│   │       ├── MoneyRepository.kt                      # Transactional CRUD, 2-step dedup & atomic "PDF Upgrades Photo" [PVQ-LOCKED], reactive Flows, sample-data isolation
│   │       ├── BackupManager.kt                        # CSV / JSON v2 / WAL-checkpointed SQLite export + staging-validated atomic restore with rollback
│   │       └── RoomBudgetBridgeProvider.kt             # Dormant bridge exporter reading Room state into blagoslov333.bridge.v1 JSON
│   │
│   ├── capture-ocr/                                    # [Android Library] 100% on-device QR, PDF & quantized PaddleOCR pipeline
│   │   └── src/main/
│   │       ├── assets/models/
│   │       │   ├── PP-OCRv6_det_small.onnx             # Bundled text-detection ONNX model (~9.9 MB)
│   │       │   ├── eslav_PP-OCRv5_rec_mobile.onnx      # Bundled Cyrillic+Latin recognition ONNX model (~7.9 MB)
│   │       │   └── eslav_dict.txt                      # Cyrillic/Latin character dictionary for CTC decoding
│   │       └── kotlin/.../money/capture/
│   │           ├── CaptureAdapters.kt                  # QrDecoderAdapter, OcrEngineAdapter, PdfTextAdapter, UriReaderAdapter, CaptureProgress
│   │           ├── CaptureCoordinator.kt               # Hybrid photo flow (~1s QR lock -> background OCR -> atomic ingest) & ACTION_SEND Share Sheet router
│   │           └── AndroidCaptureAdapters.kt           # ZxingQrDecoderAdapter, PdfBoxTextAdapter, AndroidUriReaderAdapter, OnnxPaddleOcrAdapter, ReceiptEdgeCropper
│   │
│   └── app/                                            # [Android Application] Stock Android Material You Compose UI (33 unit tests total across workspace)
│       └── src/main/
│           ├── AndroidManifest.xml                     # Zero INTERNET permission, CAMERA, allowBackup=false, ACTION_SEND / ACTION_SEND_MULTIPLE intent filters, FileProvider
│           └── kotlin/com/blagoslov333/money/
│               ├── MainActivity.kt                     # FLAG_SECURE, BiometricPrompt lock + Share Sheet intent queue, Camera/Document pickers
│               └── ui/
│                   ├── BlagoslovMoneyTheme.kt          # Zero-custom-theme Material 3 Dynamic Color (ADR-0005) + EurFormatter (tabular-nums)
│                   ├── AppViewModels.kt                # TodayViewModel, BudgetViewModel, OnboardingViewModel, CaptureViewModel, ReceiptsViewModel, RadarViewModel, AnalyticsViewModel, MoreViewModel
│                   ├── MoneyAppScreens.kt              # 3-step Onboarding, 4-tab Scaffold (Днес, Бюджет, Бележки, Още), 3-action FAB (Camera/File/Quick), Price Radar, hidden Bridge screen
│                   ├── HistoryLedgerScreens.kt         # Daily / Calendar / Weekly / Monthly / Total ledger views + Reinforced Filter screen + receipt item correction sheet
│                   ├── StatsScreen.kt                  # Period selector (Weekly/Monthly/Annual/Custom), Income/Expense charts & 6-month Asset trends
│                   ├── MoneyCharts.kt                  # Pure Compose Canvas pie chart, donut ring, 6-month asset line chart & cashflow bar chart
│                   └── MoneyDialogs.kt                 # Full-screen forms for Accounts, Transfers, Incomes, Obligations, Obligation Settlement, Goals & Quick Expenses
│
├── src/blagoslov333_money/                             # Reference Python 3.11+ prototype, OCR engine & 12-receipt accuracy benchmark
│   ├── __init__.py                                     # EUR_TO_BGN = 1.95583, BRIDGE_SCHEMA_VERSION = "blagoslov333.bridge.v1"
│   ├── categories.py                                   # Canonical 18 categories, BG POS abbreviations & keyword rules (mirrored in Kotlin)
│   ├── ocr_engine.py                                   # OpenCV preprocessing + QRCodeDetector + RapidOCR ONNX (PP-OCRv5 eslav / PP-OCRv6 en)
│   ├── receipt_parser.py                               # Reference parser for OCR, Lidl Plus / Kaufland Card PDF/JSON/HTML/CSV
│   ├── ledger.py                                       # Reference SQLite schema + blagoslov333.bridge.v1 context exporter
│   ├── samples.py                                      # Generates/runs 12-receipt / 92-item accuracy benchmark across 3 cohorts
│   ├── build_site.py                                   # Builds optional zero-CDN standalone offline HTML prototype
│   └── server.py                                       # Optional local FastAPI prototype (127.0.0.1:8789)
│
├── data/
│   ├── samples/                                        # 12 non-personal benchmark fixtures (3 CC-BY-SA wild photos, 6 synthetic BG H-18 photos, 3 synthetic e-receipts)
│   └── benchmark_results.json                          # Verified 12-receipt / 92-item benchmark report (100% item extraction, 97.8% categorisation, 7/7 QR)
├── tests/test_money_manager.py                         # 7 Python pytest verification tests
├── specs/formal/                                       # PVQ Triad formal state-machine specs (safe_to_spend_balance, receipt_dedup_upgrade)
├── .formal/invariants.lock                             # SHA-256 sealed formal invariant lockfile (14 invariants)
├── SPEC_AUDIT.md                                       # 3-line human-auditable PVQ verification contract cards
├── GLOSSARY.md                                         # Canonical Ubiquitous Language (EN + BG)
├── docs/
│   ├── adr/0001..0005-*.md                             # 5 Architecture Decision Records
│   ├── MOBILE_APP_BLUEPRINT_REPORT.md                  # Full mobile UX, progressive disclosure & architecture blueprint
│   └── RESEARCH_AND_ARCHITECTURE_REPORT.md             # Competitive audit of 14 open-source money managers & Bulgarian receipt ingestion research
└── issues/                                             # Locked PRD (`issues/prd.md`) and 10 tracer-bullet vertical-slice implementation tickets
```

### Android UI & Navigation Highlights (Stock Material You, ADR-0005)
- **Zero custom palette:** Uses strictly `dynamicLightColorScheme` / `dynamicDarkColorScheme` on Android 12+ (`API 31+`) and stock Material 3 roles + system typography (`tnum` tabular numerals on all currency values).
- **3-Step Onboarding (`< 45 s`):** Enter initial Operational accounts (Debit Card, Cash), optional Credit Card (limit + current owed) and Reserve buffer, add recurring Scheduled Obligations, or explore with isolated one-tap Sample Mode (`isSample = true`, wiped cleanly without touching real records).
- **4 Primary Tabs (`AppTab`):**
  - **`Днес` (Today):** Dominant **Safe-to-Spend** hero (`€` + daily pace `€/ден` or deficit warning), month pace bar, conditional pending-review banner (`confidence < 0.75`), top Super-Groups, upcoming obligations with 1-tap `Плати` settlement, and recent activity feed.
  - **`Бюджет` (Budget):** 4 collapsible beginner **Super-Groups** expanding smoothly into 18 **Categories**, inline budget limit editing, `Синхронизирай сметки с постоянни` helper, and month switcher.
  - **`Бележки` (Ledger & Receipts):** 5 ledger views (`Дневно`, `Календар`, `Седмично`, `Месечно`, `Общо`), unified stream of receipts/manual expenses/incomes/transfers, live search, **Reinforced Filter** screen (date range, accounts, categories, amount bounds, text), receipt detail expansion with 1-tap item recategorisation + permanent rule learning, and link to **Статистика** (Canvas pie/donut charts + 6-month asset line/bar graphs).
  - **`Още` (More):** Multi-account manager (`+ Добави сметка`, edit/archive, transfers), Incomes, Scheduled Obligations, Savings Goals, **Price Radar** (`Ценови радар`), Security (`BiometricPrompt` + `FLAG_SECURE`), Local Backup/Restore (`CSV` / `JSON v2` / `SQLite`), and tucked-away **`Интеграции`** (manual dormant `blagoslov333.bridge.v1` JSON export).
- **Thumb-Zone 3-Action `+` FAB:** Expands to 3 icon-only triggers — **Camera** (paper receipt QR + OCR), **Paperclip** (PDF/JSON/HTML/CSV/image import), and **Rocket** (5-second quick expense / income / transfer).

---

## 3. Data Sources & Sync Strategy (Offline MVP + Bridge / Future Daily Sync)

### 3.1 Active On-Device Data Sources (`$0.00`, Zero Cloud Dependency)

| Data Source | Formats & Origin | Ingestion Module | Fidelity & Verification |
| :--- | :--- | :--- | :--- |
| **Paper Fiscal Receipts** | CameraX JPEG / gallery images of Bulgarian NRA Ordinance H-18 receipts | `:capture-ocr` (`ZxingQrDecoderAdapter` + `OnnxPaddleOcrAdapter`) → `:receipt-parser` | `~1 s` NRA QR lock (`FM*ReceiptNo*Date*Time*Total`) + background on-device Cyrillic/Latin PaddleOCR + line-sum reconciliation (`±0.02 €`) |
| **Retailer Digital E-Receipts** | **Lidl Plus** & **Kaufland Card** exported files shared via Android `ACTION_SEND` or file picker (`PDF`, `JSON`, `HTML`, `CSV`, `TXT`) | `MainActivity` → `CaptureCoordinator.importSharedUri` → `PdfBoxTextAdapter` / `ReceiptParser.parseDigital` | `< 1 s` lossless vector text / JSON parsing; `100%` item & price extraction; automatically upgrades an earlier photo of the same purchase |
| **Manual Ledger Entries** | Quick Expense (with optional photo attachments), Income Entry, Account Transfer, Scheduled Obligation, Savings Goal | `MoneyRepository` (`:data-room`) | Instant Room `@Transaction`; manual expenses auto-match unpaid obligations (`±15%` or `±5 €`, `±10` days) with `0` extra debit |
| **Benchmark Fixture Corpus** | `12` non-personal receipts (`92` items): `3` CC-BY-SA Wikimedia wild receipt photos (DE/NL/UA) + `6` synthetic BG H-18 receipt photos + `3` synthetic BG e-receipts | `data/samples/` + `src/blagoslov333_money/samples.py` + `ReceiptParserSeamTest` | Verified `100.0%` item extraction (`92/92`), `97.8%` categorisation (`90/92`), `12/12` totals & sum reconciliation, `7/7` NRA QR verification |
| **Local Backups** | User-initiated `CSV`, `JSON v2` (`blagoslov333.money.backup.v2`), or raw `SQLite` exports | `BackupManager` (`:data-room`) | Staging-validated restore (`PRAGMA integrity_check` + FK validation + rollback backup before touching live DB) |

### 3.2 Sync Strategy: Why Phase 1 Has Zero Network Sync — and How Daily Sync Fits In

Unlike a brochure catalog aggregator, personal financial balances and itemized grocery receipts are highly sensitive personal data. Therefore, General Savings makes three deliberate architectural choices:

1. **Strictly Offline Phase 1 Runtime (Zero `INTERNET` Permission):**
   - `android/app/src/main/AndroidManifest.xml` declares **no `INTERNET` permission** and sets `android:allowBackup="false"`. Nothing ever leaves the phone automatically — no bank-scraping credentials, no cloud accounts, no third-party servers, and zero recurring sync fees.
   - Open Banking / PSD2 bank sync (`GoCardless` / `Salt Edge`) and unofficial retailer mobile OAuth endpoints (Lidl Plus / Kaufland Card private APIs) were audited in `docs/RESEARCH_AND_ARCHITECTURE_REPORT.md` and explicitly rejected for v1 due to bank-level-only totals (zero grocery line items), recurring API costs, and OAuth/ToS fragility. Instead, **Android Share Sheet (`ACTION_SEND`)** provides 1-tap lossless digital receipt import directly from official retailer apps.
2. **Dormant Ecosystem Bridge Toward Daily Offers Sync (`:bridge-contract` / `blagoslov333.bridge.v1`):**
   - The sibling app [**General Deals**](https://github.com/blagoslov333-cloud/general-deals) runs an automated **`$0` daily sync** (`05:30 UTC` GitHub Actions → GitHub Pages `manifest.json` + SHA-256 verified `varna_mobile.sqlite.gz` → Android `WorkManager` 24h sync).
   - General Savings remains decoupled in Phase 1 (`ADR-0004`), exposing an isolated pure-JVM `:bridge-contract` module (`RoomBudgetBridgeProvider`, manually exportable via `Още → Интеграции`, `integration_status = "designed_not_merged"`). It exports:
     - All `14` shared canonical retail categories with live `burn_rate_pct` and `budget_pressure_multiplier` (`0.85` comfortable → `1.85` over budget),
     - Personal SKU `median_unit_price_eur` baselines from **Price Radar** (top 40),
     - Detected loyalty cards (`lidl_plus`, `kaufland_card`, `billa_card`) and preferred shops,
     - The joint ranking formula: `(personal_baseline_savings_pct * 0.45 + promo_discount_pct * 0.15) * budget_pressure_multiplier * restock_urgency * store_affinity`.
   - Because both apps share Kotlin + Jetpack Compose + SQLite on Android (`ADR-0001`), merging them later requires zero schema rewrite: the daily catalog sync stays strictly read-only while personal financial data stays local on-device.
3. **Future Multi-Device Sync Seam (Phase 2/3 Architecture Options):**
   - Documented in `docs/RESEARCH_AND_ARCHITECTURE_REPORT.md` and `docs/MOBILE_APP_BLUEPRINT_REPORT.md`: every core Room entity already carries a stable `uuid` and timestamp (`updatedAtEpochMs` / `createdAtEpochMs`) to support future opt-in **E2EE self-hosted sync** (e.g., syncing category-level transactions/budgets with **`Actual Budget` (MIT)** via `@actual-app/api`, or encrypted local-file sync via Syncthing / WebDAV).

---

## 4. Database Architecture (Room SQLite v4 & Prototype Schema)

### 4.1 Native Android Database (`blagoslov333_money.sqlite`, Room Schema `v4`)

Managed by `MoneyDatabase` (`android/data-room/.../MoneyDatabase.kt`) with deterministic migrations (`MIGRATION_2_3` adding `accounts.creditLimitCents`; `MIGRATION_3_4` adding `manual_transactions.photoUrisJson`) and `isSample` boolean tagging on every table so Sample Mode data can be wiped atomically without ever affecting real user records.

| Table (`@Entity`) | Primary Key & Key Indexes | Foreign Keys / Relationships | Purpose |
| :--- | :--- | :--- | :--- |
| `accounts` | `id: String` | — | Live accounts (`OPERATIONAL`, `CREDIT_CARD`, `RESERVE`), integer `balanceCents`, `creditLimitCents`, `archived`, `uuid` |
| `income_entries` | `id` (auto); idx `(dateIso)`, `(accountId)` | — | First-class inflows (salary, freelance, benefits) with soft-delete (`deleted`) & automatic balance reversal on edit/delete |
| `account_transfers` | `id` (auto); idx `(dateIso)` | — | Inter-account transfers (e.g., Operational → Credit Card repayment or Operational → Reserve buffer) |
| `monthly_budgets` | Composite `(month, categoryCode)` | — | Optional per-month category limits (`limitCents`, `rolloverEnabled`); real accounts never receive unsolicited fake limits |
| `receipts` | `id` (auto); **UNIQUE `(qrPayload)`**, idx `(merchantSlug, receiptDateIso)`, `(receiptMonth)`, `(accountId)` | — | Parent fiscal/digital receipt headers (`sourceType`, `merchantName`, `eik`, `totalCents`, `itemsSumCents`, `sumDeltaCents`, `sumReconciled`, `qrVerified`, `vatJson`, `warningsJson`, `rawText`) |
| `receipt_items` | `id` (auto); idx `(receiptId)`, `(normalizedName)`, `(categoryCode)`, `(manuallyCorrected, confidence)` | `FK(receiptId) -> receipts.id ON DELETE CASCADE` | Individual SKU & discount rows (`rawName`, `normalizedName`, `qty`, `unitPriceCents`, `lineTotalCents`, `vatGroup`, `categoryCode`, `confidence`, `isDiscount`, `isSyntheticAdjustment`, `manuallyCorrected`, `matchedRule`) |
| `recurring_rules` | `id` (auto); idx `(accountId)` | — | **Scheduled Obligations** (rent, utilities, subscriptions) with `dueDay`, `amountCents`, `settledMonth` (`YYYY-MM`), `active` |
| `manual_transactions` | `id` (auto); idx `(txMonth)`, `(accountId)` | — | Non-receipt/quick manual expenses with `note`, `photoUrisJson`, and soft-delete (`deleted`) |
| `goals` | `id` (auto) | — | Named **Savings Goals** (sinking funds) with `allocatedCents` and `targetCents` |
| `category_corrections` | `pattern: String` | — | Learned user correction rules (`pattern -> categoryCode`, `hits` count) applied with highest priority on future receipts |
| `receipt_attachments` | `id` (auto); idx `(receiptId)` | `FK(receiptId) -> receipts.id ON DELETE CASCADE` | Local file/URI references (`uriString`, `mimeType`) to original receipt photos or shared PDFs |
| `merchant_aliases` | `rawPattern: String` | — | Canonical merchant normalization overrides (`rawPattern -> canonicalName / canonicalSlug`) |
| `meta_kv` | `key: String` | — | App flags (`onboarding_done`, `biometric_enabled`, `expert_mode`) |

### 4.2 Staging-Validated Backup & Restore (`BackupManager.kt`)
- **Export:** Supports `CSV` (flat itemized ledger), `JSON` (`blagoslov333.money.backup.v2`, full 13-table snapshot), and `SQLITE` (flushes `PRAGMA wal_checkpoint(FULL)` before copying the live DB).
- **Restore:** Validates backups **completely in staging before touching live state**:
  - For `JSON v2`: verifies schema format/version and checks referential integrity of every `receipt_item.receiptId` before executing a single atomic `db.withTransaction` swap.
  - For raw `SQLite`: copies to a temp staging file, verifies `SQLite format 3` header, `PRAGMA integrity_check == "ok"`, and required tables (`accounts`, `receipts`, `receipt_items`), then swaps with an automatic rollback copy on any I/O failure.

### 4.3 Python Reference Prototype Database (`data/money.sqlite`)
`src/blagoslov333_money/ledger.py` maintains an 8-table local SQLite prototype (`accounts`, `monthly_budgets`, `receipts`, `receipt_items`, `recurring_rules`, `manual_transactions`, `category_corrections`, `meta_kv`) used exclusively by the Python benchmark suite and optional FastAPI server (`127.0.0.1:8789`).

---

## 5. Receipt Capture, OCR & Deduplication Pipeline

### 5.1 Hybrid Paper Receipt Capture (`CaptureCoordinator.capturePhoto`)
1. **Stage 1 — `~1 s` NRA Fiscal QR Lock (`ZxingQrDecoderAdapter` + `NraQrParser`):**
   - Crops the bottom `50%` of the frame first (where Bulgarian Ordinance H-18 fiscal QR codes print), falling back to the full bitmap, using bundled pure-Java **ZXing** (zero Play Services ML Kit download).
   - Parses `FM*ReceiptNo*YYYY-MM-DD*HH:MM:SS*Total` (`NRA_QR_RE`) and immediately emits `CaptureProgress.QrLocked` with the exact fiscal date and total so the user gets immediate confirmation.
   - Resolves QR currency deterministically against receipt text markers (`EUR`/`€` vs `BGN`/`лв.`) within `±0.02`, defaulting to `EUR` for dates `>= 2026-01-01` and `BGN` (converted via `1.95583`) for pre-2026 legacy receipts.
2. **Stage 2 — On-Device Cyrillic + Latin PaddleOCR (`OnnxPaddleOcrAdapter`):**
   - Runs `ReceiptEdgeCropper.cropReceiptStrip` (lightweight bright-paper bounding-box cropper with zero OpenCV native binary bloat).
   - Runs bundled quantized **ONNX Runtime** models directly from `assets/models/`:
     - Text detection: `PP-OCRv6_det_small.onnx` (`960 px` max side, connected-component box extraction, `prob >= 0.30`).
     - Text recognition: `eslav_PP-OCRv5_rec_mobile.onnx` + `eslav_dict.txt` (`48 px` height, CTC greedy decoding with per-character confidence).
   - Clusters detected word boxes into horizontal receipt rows (`yTol = max(8, median_height * 0.48)`) sorted top-to-bottom, left-to-right.
3. **Stage 3 — Receipt Parsing & Reconciliation (`ReceiptParser`):**
   - Detects merchant across `16` canonical BG/EU chains (`Lidl`, `Kaufland`, `Billa`, `Fantastico`, `Бурлекс / CBA`, `BulMag`, `T Market`, `Metro`, `dm`, `Lilly`, `Technopolis`, `Praktiker`, `Technomarket`, `Zora`, `Аптека`, `Silpo`).
   - Repairs common thermal-print OCR glitches (`О.99 -> 0.99`, spaced decimals `1, 49 -> 1,49`, Cyrillic/Latin homoglyphs).
   - Parses single items, weighted/multi-quantity lines (`0.850 x 7.20`), negative loyalty discount lines (attaching discounts to the parent product's category), and VAT group summaries (`А`/`Б`/`В`/`Г`).
   - Verifies `abs(itemsSumCents - totalCents) <= 2` (`sumReconciled`); if OCR fails completely without a QR, emits `CaptureProgress.ManualFallbackRequired` to open the 5-second manual entry sheet cleanly.

### 5.2 Android Share Sheet E-Receipt Intake (`CaptureCoordinator.importSharedUri`)
- `MainActivity` registers `ACTION_SEND` for `application/pdf`, `application/json`, `text/html`, `text/csv`, `text/plain`, and `image/*`, plus a graceful `ACTION_SEND_MULTIPLE` rejection guard.
- If the app is biometric-locked when a file is shared, `BiometricLockController` queues the incoming URI and processes it immediately upon unlock.
- Digital **Lidl Plus** / **Kaufland Card** PDFs are extracted via bundled **PDFBox-Android** (`PdfBoxTextAdapter`, `sortByPosition = true`) and parsed directly without OCR; shared photos route seamlessly into `capturePhoto`.

### 5.3 PVQ-Proven 2-Step Deduplication & Atomic "PDF Upgrades Photo" (`ADR-0003`)
Executed inside a single Room `@Transaction` in `MoneyRepository.ingestReceipt` (formally verified across `29` reachable states in `specs/formal/receipt_dedup_upgrade.triad.json`):

1. **Step 1 — Exact NRA Fiscal QR Match (scoped to `isSample` cohort):**
   - If an existing receipt has the same `qrPayload` and is `photo_ocr` while the incoming receipt is digital (`lidl_plus_pdf`, `kaufland_card_pdf`, `json`, etc.), performs an **atomic Receipt Upgrade**: replaces OCR line items with lossless digital line items, preserves any `manuallyCorrected` category edits by matching normalized item keys (`manual_edits_lost == 0`), attaches the digital file, cancels any in-flight OCR job, and leaves the Operational Account balance untouched (**zero double-debit**).
   - If both have equal/lower fidelity (e.g., re-importing the same PDF or photo), returns `IngestOutcome.DuplicateSkipped`.
2. **Step 2 — Non-QR Fallback on `(merchantSlug, receiptDate)`:**
   - Digital receipt matching a single prior `photo_ocr` within `±0.02 €` (or an unreconciled non-QR photo whose total was misread by OCR) triggers an atomic upgrade, adjusting the account balance strictly by `incoming.totalCents - existing.totalCents` (delta-only!).
   - Identical same-day non-QR purchases or multiple candidate matches return `IngestOutcome.AmbiguousMatchNeedsChoice`, prompting the user to choose **Merge** (`DuplicateResolution.MERGE_INTO`) or **Keep Separate** (`DuplicateResolution.KEEP_SEPARATE`).
3. **Step 3 — Fresh Insert:**
   - Inserts receipt + line items + attachment, debits the selected account once, and checks `ObligationMatcher` for automatic obligation settlement.

---

## 6. Categorisation, Price Radar & Accounts / Safe-to-Spend Logic

### 6.1 Categorisation & Self-Learning Rules (`CanonicalTaxonomy.kt` + `CategoryClassifier.kt`)
- **Two-tier beginner-friendly hierarchy:**
  - **4 Super-Groups** shown on `Бюджет` by default: `Храна и дом`, `Лични, здраве и дом`, `Постоянни сметки`, `Хранене навън`.
  - **18 Canonical Categories** revealed on tap: **14 retail categories shared 1:1 with General Deals** (`Плодове и зеленчуци`, `Месо и риба`, `Млечни и яйца`, `Хляб и печива`, `Основни храни`, `Сладки и закуски`, `Напитки и кафе`, `Козметика и дрогерия`, `Дом и хигиена`, `Електроника и уреди`, `Дом, ремонт и градина`, `Бебе и деца`, `Аптека и здраве`, `Други`) + **4 household-only categories** (`Сметки и наем`, `Транспорт и гориво`, `Хранене навън`, `Абонаменти и услуги`).
- **4-stage deterministic classification pipeline:**
  1. **Homoglyph & OCR repair:** Converts Latin lookalikes inside Cyrillic tokens (`C→С`, `B→В`, `3→З`, `Ь→Ъ`, e.g., `СB.ПЛЕШ.` → `св.плеш.`, `ДОМ.РО3` → `дом.роз`), strips barcodes (`6–14` digits).
  2. **45+ Bulgarian POS abbreviation expansions:** Expands truncated supermarket register labels (`КИС.МЛ.` → `кисело мляко`, `ПИЛ.ФИЛ.` → `пилешко филе`, `СВ.ПЛЕШ.` → `свинска плешка`, `ХЛ.ДОБР.` → `хляб добруджа`, `ОЛ.СЛЬНЧ.` → `слънчогледово олио`, `П.ЗЪБИ` → `паста за зъби`, etc.).
  3. **User-learned rule lookup (highest priority, `confidence = 0.99`):** Checks `category_corrections` first so any 1-tap user correction permanently fixes all future receipts containing that normalized product pattern.
  4. **Domain keyword rules (`confidence = 0.92`) → fallback `OTHER` (`confidence = 0.45`):** Any item with `confidence < 0.75 && !manuallyCorrected` surfaces in the `Днес` review banner and `Бележки` amber tag for 1-tap correction.

### 6.2 Personal SKU Price Radar (`PriceRadarQuery.kt`)
- Derived strictly from the user's own non-discount, non-synthetic `receipt_items` rows.
- Parses single-pack (`400г`, `500мл`, `1.5кг`, `1л`) and multipack (`6 x 330мл`) patterns to normalize comparable unit prices into **`€/кг`**, **`€/л`**, or **`€/бр`**.
- Computes per-SKU **historical median unit price**, **last paid unit price**, **`%` delta vs. median**, purchase count, and list of stores seen — scanning `5,000+` rows in `< 5 ms` via a fast-path pre-filter.

### 6.3 Multi-Account & Real-Balance Safe-to-Spend Logic (`ADR-0002`, `SafeToSpendCalculator.kt`)
All monetary amounts are stored and computed in exact **integer EUR cents (`Long`)**. Accounts fall into three explicit kinds (`AccountKind`):
- **`OPERATIONAL`** (debit cards, cash wallets, checking accounts): directly fund **Safe-to-Spend** (`+balanceCents`). Expenses decrease balance; incomes increase balance.
- **`CREDIT_CARD`** (revolving credit lines with optional `creditLimitCents`): tracks `balanceCents` as **unpaid current-cycle owed amount** (`>= 0`). New credit-card expenses increase `balanceCents`, immediately reducing **Safe-to-Spend**.
- **`RESERVE`** (emergency buffer, protected savings): included in total net wealth / asset charts, but **strictly excluded from Safe-to-Spend** so reserve funds are never spent accidentally.

**Core Formula (PVQ-proven across `38` states in `specs/formal/safe_to_spend_balance.triad.json`):**
```text
SafeToSpend = sum(OPERATIONAL) - sum(CREDIT_CARD unpaid) - sum(Unpaid ScheduledObligations for month) - sum(SavingsGoals allocated)
DailyPace   = if (SafeToSpend > 0) SafeToSpend / remainingDaysInclusive else 0
Deficit     = if (SafeToSpend < 0) -SafeToSpend else 0
```

**Formally Verified Accounting Invariants (`SAFETY_1..8`):**
1. **Credit-Card Repayment Invariance (`cc_repay_delta == 0`):** Transferring `X` from an `OPERATIONAL` account to a `CREDIT_CARD` decreases `operational` by `X` and decreases `creditCardUnpaid` by `X` → net Safe-to-Spend change is strictly `0`.
2. **Manual Obligation Settlement Invariance (`manual_settle_delta == 0`):** Tapping `Плати` on an unpaid `ScheduledObligation` atomically debits the source account and marks `settledMonth = currentMonth` → net Safe-to-Spend change is strictly `0`.
3. **Auto-Match Obligation Settlement (`auto_match_extra_debit == false`):** When a receipt or quick expense matches an unpaid obligation in the same `Category` within `±max(15%, 5.00 €)` and `±10` days of `dueDay`, the obligation is marked settled with **zero second debit**.
4. **Reserve & Goal Isolation:** Transfers to `RESERVE` reduce `OPERATIONAL` without double-subtracting `SavingsGoals`; deficit states clamp `DailyPace` to `0` and expose exact `Deficit`.

---

## 7. Build, Test & Run Instructions

### Prerequisites
- **Android App:** **JDK 17** (`JAVA_HOME` set to JDK 17, or configured in your user-local `~/.gradle/gradle.properties`) and **Android SDK 36** (`ANDROID_HOME` configured or local `android/local.properties` — gitignored).
- **Python Reference Prototype & Benchmark:** **Python 3.11+**.

### 7.1 Native Android Build & Unit Tests (All 6 Modules — `33` Tests)

```powershell
# Ensure JDK 17 is active for Gradle (if default java on PATH is not JDK 17)
$env:JAVA_HOME = "<path-to-jdk-17>"

cd android

# Run all 33 unit & Robolectric seam tests across all 6 Gradle modules
.\gradlew.bat :core-domain:test :receipt-parser:test :bridge-contract:test :data-room:testDebugUnitTest :capture-ocr:testDebugUnitTest :app:testDebugUnitTest

# Build debug APK
.\gradlew.bat :app:assembleDebug

# Build R8-shrunk release APKs (arm64-v8a split + universal, including bundled ONNX OCR models)
.\gradlew.bat :app:assembleRelease
```

On Linux / macOS, use `./gradlew` instead of `.\gradlew.bat`.

#### Latest Verified Android Test Breakdown (`33/33` passed, `0` failures)
- `:core-domain:test` (`CoreDomainSeamTest`): `8/8`
- `:receipt-parser:test` (`ReceiptParserSeamTest` — 12-receipt parity): `4/4`
- `:bridge-contract:test` (`BridgeContractSeamTest`): `1/1`
- `:data-room:testDebugUnitTest` (`MoneyRepositorySeamTest`): `10/10`
- `:capture-ocr:testDebugUnitTest` (`CaptureCoordinatorSeamTest`): `3/3`
- `:app:testDebugUnitTest` (`AppSeamTest` `6/6` + `MoneyAppUiSeamTest` `1/1`): `7/7`

### 7.2 Python Prototype, 12-Receipt Benchmark & Tests (`7` Tests)

```powershell
# Install package & test runner
pip install -e .
pip install pytest

$env:PYTHONPATH = "src"

# 1. Populate local data/money.sqlite & run 12-receipt / 92-item benchmark (required once on a fresh clone)
python -m blagoslov333_money.samples

# 2. Run automated Python test suite (7 tests: QR roundtrip, BG abbreviations/homoglyphs, benchmark thresholds, PDF/JSON e-receipts, learned rules, bridge v1, FastAPI)
pytest -v tests/test_money_manager.py

# 3. Optional: build standalone zero-CDN HTML prototype and run local FastAPI server (port 8789)
python -m blagoslov333_money.build_site
uvicorn blagoslov333_money.server:app --host 127.0.0.1 --port 8789
```

---

## 8. Security, Privacy & Additional Architecture Docs

### Security & Privacy Posture
- **Zero `INTERNET` permission** in `AndroidManifest.xml` — enforced at the OS manifest level.
- **No cloud backup leakage:** `android:allowBackup="false"` prevents unencrypted cloud auto-backup of SQLite financial records.
- **On-device screen & access protection:** `WindowManager.LayoutParams.FLAG_SECURE` blurs the app in Android Recents by default; `BiometricPrompt` supports strong/weak biometrics + device credential fallback and safely queues incoming Share Sheet intents while locked.
- **Zero secrets & zero personal data in source control:** `.gitignore` excludes `android/local.properties`, keystores (`*.jks`, `*.keystore`, `*.p12`), `.env*`, generated local SQLite DBs (`data/money.sqlite*`), snapshots, and generated web bundles.

### Architecture, Formal & Product Documentation
- [GLOSSARY.md](GLOSSARY.md) — Canonical ubiquitous domain language (EN + BG).
- [SPEC_AUDIT.md](SPEC_AUDIT.md) — 3-line PVQ formal verification contract cards for `SafeToSpendCalculator.compute` and `MoneyRepository.ingestReceipt`.
- [specs/formal/safe_to_spend_balance.triad.json](specs/formal/safe_to_spend_balance.triad.json) & [specs/formal/receipt_dedup_upgrade.triad.json](specs/formal/receipt_dedup_upgrade.triad.json) — Machine-checkable Triad state machines sealed by [.formal/invariants.lock](.formal/invariants.lock).
- [docs/adr/0001-native-android-kotlin-compose-stack.md](docs/adr/0001-native-android-kotlin-compose-stack.md) — Unified Kotlin + Compose + Room + PaddleOCR ONNX stack decision.
- [docs/adr/0002-real-balance-safe-to-spend-model.md](docs/adr/0002-real-balance-safe-to-spend-model.md) — Real-balance Safe-to-Spend & Operational/Credit/Reserve separation.
- [docs/adr/0003-receipt-dedup-and-pdf-upgrade.md](docs/adr/0003-receipt-dedup-and-pdf-upgrade.md) — 2-step receipt deduplication & atomic PDF-upgrades-photo semantics.
- [docs/adr/0004-isolated-gradle-bridge-contract.md](docs/adr/0004-isolated-gradle-bridge-contract.md) — Isolated `:bridge-contract` module for `blagoslov333.bridge.v1`.
- [docs/adr/0005-zero-custom-theme-android-system-ui.md](docs/adr/0005-zero-custom-theme-android-system-ui.md) — Stock Android Material 3 Dynamic Color UI decision.
- [docs/MOBILE_APP_BLUEPRINT_REPORT.md](docs/MOBILE_APP_BLUEPRINT_REPORT.md) — Comprehensive mobile UX, progressive disclosure, and module blueprint.
- [docs/RESEARCH_AND_ARCHITECTURE_REPORT.md](docs/RESEARCH_AND_ARCHITECTURE_REPORT.md) — Evaluation of 14 open-source money managers and Bulgarian H-18 receipt ingestion research.
- [issues/prd.md](issues/prd.md) & [issues/](issues/) — Locked PRD and 10 vertical-slice engineering tickets (`001`–`010`).

### Suggested Topics for Architecture Review & Next Improvements
1. **SQLCipher / Encryption-at-Rest:** Evaluating `SQLCipher` + Android Keystore key wrapping for `blagoslov333_money.sqlite` (and encrypted export archives) without degrading the `< 50 ms` `Today` / `Price Radar` query budget.
2. **Release Signing & Play Store Hardening:** Replacing `signingConfig = signingConfigs.getByName("debug")` in `android/app/build.gradle.kts` `release` build type with environment-variable keystore injection (matching `general-deals`) before any public distribution.
3. **Live `General Deals` Bridge Integration:** Moving `:bridge-contract` from dormant manual JSON export to an opt-in local cross-module or signed `FileProvider` handoff so weekly brochure deals rank by live category budget pressure and personal SKU unit-price medians.
4. **On-Device OCR Throughput & Accuracy Tuning:** Profiling `OnnxPaddleOcrAdapter` latency and memory on crumpled real-world Bulgarian thermal receipts (`PP-OCRv6_det_small` + `eslav_PP-OCRv5_rec_mobile`) and expanding `BG_POS_ABBREVIATIONS` / `merchant_aliases` from field captures.
5. **Opt-In Multi-Device / Desktop Sync (Phase 2):** Evaluating E2EE sync (`Actual Budget` CRDT sync or encrypted Syncthing/WebDAV journal) while preserving the offline-first, zero-cloud-account privacy invariant.
6. **App-Layer Screen Modularization & Compose UI Tests:** Breaking `MoneyAppScreens.kt` (`2,138` lines) and `MoneyRepository.kt` (`1,681` lines) into focused feature subpackages (`today/`, `budget/`, `ledger/`, `accounts/`, `radar/`) and expanding Compose UI & Room migration (`v2→v3→v4`) test coverage.
