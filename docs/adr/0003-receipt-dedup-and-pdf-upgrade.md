# ADR-0003: Two-Step Receipt Deduplication with Atomic "PDF Upgrades Photo" Semantics

Receipts are deduplicated deterministically using a two-step identity key: exact **NRA Fiscal QR** match (`FM*ReceiptNo*Date*Time*Total`) when present, falling back to `(merchant_slug, receipt_date, abs(total_eur - existing_total_eur) <= 0.02)` for receipts without readable QR codes. When a second import for an existing purchase carries higher-fidelity structured data (e.g., a Lidl Plus or Kaufland Card PDF/JSON shared after a quick checkout photo), the ledger performs an atomic **Receipt Upgrade** — replacing OCR **Line Items** and preserving any user corrections while leaving the parent **Operational Account** debit untouched (zero double-counting).

## Considered Options
- **Interactive Duplicate Warning Banner** — Rejected: adds decision friction on every PDF import of an already-photographed receipt, violating the `<5–10 s` low-friction capture anti-goal.
- **QR-Only Blocking** — Rejected: fails to prevent accidental double-entry on torn, faded, or foreign receipts lacking a readable NRA H-18 QR code.

## Consequences
- Room schema enforces a unique index on `qr_payload` (nullable) plus a transactional lookup on `(merchant_slug, receipt_date, total_eur)` inside every ingestion write.
- Account balance mutations are strictly idempotent across photo -> PDF upgrades, making this transition a primary candidate for automated invariant testing.
