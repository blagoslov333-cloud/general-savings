# 006: Build On-Device Capture & OCR Pipeline (:capture-ocr — CameraX, QR, ONNX, Share Sheet)

## Parent PRD

`issues/prd.md` (grounded in `GLOSSARY.md`, `ADR-0001`, `ADR-0003`)

## Metadata

- **Type:** AFK
- **Phase:** Phase 1
- **PVQ Required:** no

## What to build

Implement `:capture-ocr` encapsulating CameraX capture + document edge-crop, bundled offline QR decoding (`ZXing-CPP` or bundled ML Kit Barcode — never unbundled Play Services and never ML Kit Text Recognition), background `WorkManager` / coroutine execution of quantized PaddleOCR (`PP-OCRv5` Cyrillic/Latin) via `onnxruntime-android` (reusing the validated ONNX models inside `assets/models/`), offline PDF text extraction (R8-shrunk `PDFBox-Android` or lean stream extractor), and Android `ACTION_SEND` Share Sheet ingestion for `Lidl Plus` / `Kaufland Card` PDF/JSON/HTML/CSV files. All hardware/OS/ONNX edges live behind slim injected boundary adapters (`OcrEngineAdapter`, `QrDecoderAdapter`, `PdfTextAdapter`, `UriReaderAdapter`) so `CaptureCoordinator` is 100% AFK-testable. Unreadable or failed photos cleanly emit `IngestOutcome.UnreadableFallbackRequired(imageUri)` (100% offline 3-tap manual fallback, zero cloud/PC calls).

## Interfaces

- **Consumes:** `003` `:receipt-parser`; `005` `:data-room` (`MoneyRepository`).
- **Produces:**
  - `CaptureCoordinator.capturePhoto(imageUri: Uri, accountId: String): Flow<CaptureProgress>` (emits `QrLocked(~1 s)` -> `BackgroundOcrRunning` -> `Completed(IngestOutcome)` or `ManualFallbackRequired(imageUri)`)
  - `CaptureCoordinator.importSharedUri(uri: Uri, mimeType: String, accountId: String): IngestOutcome`
  - Boundary interfaces: `OcrEngineAdapter`, `QrDecoderAdapter`, `PdfTextAdapter`, `UriReaderAdapter`

## Testing Decisions

- **Agreed Test Seam:** `CaptureCoordinator.capturePhoto` and `CaptureCoordinator.importSharedUri` with injected boundary fakes (`FakeOcrEngine`, `FakeQrDecoder`, `FakePdfTextAdapter`, `FakeUriReader`) wired to real `:receipt-parser` and in-memory `:data-room`.
- **Boundary Fakes:** Fakes strictly at OS/camera/ONNX/PDF-reader edges (zero live hardware in AFK tests).
- **Worked-Literal Oracle & Edge Cases:**
  - `importSharedUri` with `lidl_plus_varna_ereceipt.pdf` -> completes in `< 1 s`, returns `Created` (or `UpgradedFromPhoto` when matching prior QR photo, cancelling pending OCR work).
  - `capturePhoto` with valid NRA QR -> emits `QrLocked(totalCents = 2485)` immediately, then background OCR populates items and marks `< 0.75` items for review.
  - `capturePhoto` when `FakeOcrEngine` throws / returns empty rows and no QR -> returns `ManualFallbackRequired(imageUri)` with zero crash and saved image URI.
  - Unsupported MIME type (e.g., `video/mp4`) or `ACTION_SEND_MULTIPLE` -> rejected gracefully with non-crashing `UnsupportedShareInput` result.

## Verification & SLO Gate

- `AFK`: `.\gradlew.bat :capture-ocr:testDebugUnitTest` passes `100%`; APK size check verifies arm64-v8a split stays `<= 35 MB` with bundled quantized `PP-OCRv5` ONNX models; `INTERNET` permission absent from manifest.

## Acceptance criteria

- [x] Hybrid QR-first fast lock + background ONNX OCR + `ACTION_SEND` Share Sheet ingestion implemented behind narrow boundary adapters.
- [x] Digital PDF arrival cancels any in-flight OCR job for the same purchase before executing atomic **Receipt Upgrade**.
- [x] OCR/camera failure paths fall back cleanly to 100% offline manual entry without crashes or cloud dependencies.

## Out of Scope

- Cloud OCR/LLM APIs, PC LAN `server.py` fallback, automated Lidl/Kaufland login scraping, Compose UI screens (`007`–`008`).

## Blocked by

- Blocked by `issues/005-data-room-dedup-upgrade-and-pvq.md`

## User stories addressed

- User story 11, User story 12, User story 13, User story 17
