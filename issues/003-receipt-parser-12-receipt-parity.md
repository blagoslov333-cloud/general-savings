# 003: Port Pure-Kotlin Bulgarian Receipt & E-Receipt Parser with 12-Receipt Parity

## Parent PRD

`issues/prd.md` (grounded in `GLOSSARY.md` and proven 12-receipt / 92-item reference corpus)

## Metadata

- **Type:** AFK
- **Phase:** Phase 0
- **PVQ Required:** no

## What to build

Implement `:receipt-parser` in pure Kotlin (consuming `:core-domain` taxonomy & classifier) supporting:
1. **NRA Fiscal QR (`NraQrParser.parse`):** parses `FM*ReceiptNo*Date*Time*Total` with deterministic dual-currency resolution (`EUR` default for `date >= 2026-01-01`, reconciled deterministically against OCR/PDF text currency markers `EUR`/`€` vs. `BGN`/`ЛВ` within `±0.02`).
2. **Digital E-Receipts (`ReceiptParser.parseDigital`):** `Lidl Plus` JSON (`itemsLine` + `htmlPrintedReceipt`), `Lidl Plus` / `Kaufland Card` extracted PDF text, HTML, and CSV exports.
3. **OCR Row Stitching (`ReceiptParser.parseOcrRows`):** clusters `RawOcrRow` entries into receipt lines, extracts merchant, date/time, VAT breakdown (`А/Б/В/Г`), weighted/multi-quantity lines, loyalty discounts, negative refund/deposit rows, reconciles `sum(items) == total`, and inserts an explicit amber `"Неразчетена разлика"` adjustment row whenever `|sum - total| > 5` cents.
4. **AFK Benchmark Parity Suite:** replays the exact 12-receipt / 92-item reference corpus fixtures (`data/benchmark_results.json` + `data/samples/bg_ereceipts/*`) and enforces the PRD regression floor.

## Interfaces

- **Consumes:** `001` Gradle `:receipt-parser` module; `002` `:core-domain` (`CategoryClassifier`, `CurrencyConverter`, `CanonicalTaxonomy`).
- **Produces:**
  - `NraQrParser.parse(raw: String): NraQrData?`
  - `ReceiptParser.parseDigital(bytes: ByteArray, mimeType: String, fileName: String, learnedRules: Map<String, Category> = emptyMap()): ParsedReceipt`
  - `ReceiptParser.parseOcrRows(rows: List<RawOcrRow>, qrPayload: String? = null, learnedRules: Map<String, Category> = emptyMap()): ParsedReceipt`
  - `RawOcrRow`, `ParsedReceipt`, `ParsedLineItem`, `VatBreakdown`

## Testing Decisions

- **Agreed Test Seam:** `NraQrParser.parse`, `ReceiptParser.parseDigital`, `ReceiptParser.parseOcrRows`.
- **Boundary Fakes:** Fixture byte streams & extracted OCR row fixtures (zero live network, zero camera/ONNX runtime inside `:receipt-parser`).
- **Worked-Literal Oracle & Edge Cases:**
  - `NraQrParser.parse("50291482*0041928*2026-12-06*17:42:11*24.85")` -> `fm="50291482", receiptNo="0041928", date="2026-12-06", totalCents=2485`.
  - Legacy pre-2026 QR `"50291482*0011223*2025-11-10*14:05:00*39.12"` with `ОБЩА СУМА BGN 39.12` -> converts to `2000` EUR cents (`20.00 €`).
  - `lidl_plus_varna_ereceipt.json` -> merchant `Lidl`, total `1437` cents, `sumReconciled = true`, `>= 8` items; `lidl_plus_varna_ereceipt.pdf` -> `2732` cents; `kaufland_card_varna_ereceipt.pdf` -> `2988` cents.
  - Missing OCR line (`items sum = 2000`, `grand total = 2485`) -> inserts synthetic amber adjustment item `"Неразчетена разлика"` for `485` cents (`confidence = 0.0`) so line sum equals `2485`.
  - 12-receipt parity gate: `12/12` receipts parsed, `>= 90/92` (`>= 97.8%`) items/prices matched, `>= 88/92` (`>= 95.6%`) zero-shot categories, `12/12` sums reconciled, `7/7` NRA QR verified.

## Verification & SLO Gate

- `AFK`: `.\gradlew.bat :receipt-parser:test` passes `100%` including the 12-receipt / 92-item parity test; digital e-receipt parsing runs in `< 50 ms` per receipt on JVM.

## Acceptance criteria

- [x] `NraQrParser`, `ReceiptParser.parseDigital`, and `ReceiptParser.parseOcrRows` implemented in pure Kotlin with integer EUR cents.
- [x] Sum-mismatch `"Неразчетена разлика"` synthesis, negative refunds/discounts, and dual-currency QR resolution covered by worked-literal tests.
- [x] Full 12-receipt / 92-item parity regression suite passes (`12/12` receipts, `92/92` items, `92/92` categories, `12/12` sums, `7/7` QR).

## Out of Scope

- Live Android CameraX preview, ONNX inference (`006`), Room database persistence (`005`), automated Lidl Plus / Kaufland API login scraping.

## Blocked by

- Blocked by `issues/001-jdk17-and-gradle-multi-module-root.md`
- Blocked by `issues/002-core-domain-safe-to-spend-and-pvq.md`

## User stories addressed

- User story 1, User story 12, User story 13
