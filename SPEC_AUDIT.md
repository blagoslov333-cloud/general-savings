# SPEC_AUDIT

Standardized 3-line human verification contract cards.

### `com.blagoslov333.money.domain::SafeToSpendCalculator.compute`
1. **Proven Law & Triad:** Real-balance Safe-to-Spend strictly equals `Operational - CreditCardUnpaid - UnpaidObligations - Goals` (strictly excluding Reserve), preserves `delta == 0` on Credit Card repayment and Manual Obligation settlement, prevents Reserve/Goal double-subtraction and Auto-Match extra debit, and clamps deficit daily pace to `0` (SAFETY_1..8, 5 canaries). (Triad=PASS (safety=True, canary=True, liveness=True), status=provisional_pass, states_checked=38)
2. **Assumed Preconditions (Unchecked External SLAs):** All monetary inputs enter `:core-domain` as integer EUR cents (`Long`) via `CurrencyConverter` (`1.95583`, `HALF_UP`); Room `@Transaction` serializes multi-row balance and obligation commits in Phase 1 (`005`).
3. **Explicit Out-of-Scope & Receipt:** Android Room SQLite persistence concurrency and encrypted SQLCipher storage (verified separately in Phase 1 ticket `005`). | fn_ast_hash=87074bb6f1869121978f78d72060dba1 | lock=LOCKED (8 invariant(s) in .formal/invariants.lock, sha256:3020e5aa789c...) | solver=python_bfs | status=provisional_pass | receipt_sha256=3ed6f9f9b00410194e743a6517d2c0e41d8268d97c130099647e4fbda082ad7f

### `com.blagoslov333.money.data::MoneyRepository.ingestReceipt`
1. **Proven Law & Triad:** Transactional 2-step dedup (NRA Fiscal QR + `(merchant, date, total)` fallback) guarantees `receipt_rows <= 1`, strictly idempotent Operational Account debits (`account_debit_cents <= 2485`, delta-adjusted only on non-QR misread photo upgrade), zero loss of `manually_corrected` edits (`manual_edits_lost == 0`), and non-blocking `AmbiguousMatchNeedsChoice` on identical non-QR same-day purchases (SAFETY_1..6, 4 canaries). (Triad=PASS (safety=True, canary=True, liveness=True), status=provisional_pass, states_checked=29)
2. **Assumed Preconditions (Unchecked External SLAs):** Room `@Transaction` with SQLite UNIQUE index on nullable `qr_payload` serializes concurrent photo OCR and Android Share Sheet PDF imports (`ADR-0003`).
3. **Explicit Out-of-Scope & Receipt:** Distinct purchases at the same store on the same date explicitly confirmed by user via `DuplicateResolution.KEEP_SEPARATE`. | fn_ast_hash=bbfc3b1e22dd0f61e125f91f2aea6015 | lock=LOCKED (6 invariant(s) in .formal/invariants.lock, sha256:577d58b1ef31...) | solver=python_bfs | status=provisional_pass | receipt_sha256=1677df1bfa362bf052d846d5ce8cf3aa2a0b4428f51a1d8b5f12e78914ffa395
