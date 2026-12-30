# Blagoslov333 Money

Local-first personal finance domain for Android covering operational cashflow, Bulgarian fiscal and digital receipt ingestion, personal SKU price memory, and the dormant read-only budget bridge toward the separate offers tracker.

## Language

**Safe-to-Spend (Свободни за харчене)**:
The primary discretionary amount available until the end of the current month, computed as the sum of **Operational Accounts** minus unpaid **Credit Card Account** balances minus unpaid **Scheduled Obligations** due this month minus allocated **Savings Goals**.
_Avoid_: Remaining budget, free cash, net worth, monthly cap

**Operational Account (Оперативна сметка)**:
A liquid **Account** (such as debit card, cash wallet, or custom checking account) whose live balance feeds **Safe-to-Spend** directly.
_Avoid_: Checking, wallet, active balance

**Credit Card Account (Кредитна карта)**:
A revolving credit **Account** tracked separately from liquid cash whose unpaid current-cycle spend reduces **Safe-to-Spend** immediately, while repaying it via an **Account Transfer** from an **Operational Account** leaves **Safe-to-Spend** unchanged.
_Avoid_: Debt account, negative checking, credit line

**Reserve Account (Резервна сметка)**:
A protected **Account** (such as emergency buffer or savings) tracked in total wealth but excluded from **Safe-to-Spend** so reserve funds are never spent accidentally.
_Avoid_: Buffer, savings pot, locked account

**Scheduled Obligation (Постоянна сметка)**:
A recurring expected outflow (such as rent, utilities, or subscriptions) with a due day and amount that reduces **Safe-to-Spend** until paid or settled.
_Avoid_: Recurring rule, bill, fixed expense

**Savings Goal (Цел / Спестовен плик)**:
A named sinking fund (such as vacation or annual insurance) whose allocated amount is subtracted from **Safe-to-Spend** without leaving total **Account** balances.
_Avoid_: Jar, bucket, reserve, piggy bank

**Receipt Upgrade (Надграждане на бележка)**:
An atomic ledger operation where a higher-fidelity digital **Receipt** (such as a Lidl Plus or Kaufland Card PDF) matches an existing photographed **Receipt** by **NRA Fiscal QR** or `(merchant, date, total ±0.02 €)` and replaces its OCR **Line Items** without double-debiting the **Operational Account**.
_Avoid_: Duplicate merge, overwrite, re-import

**Income Entry (Приход)**:
A recorded inflow (such as salary, social benefit, or freelance payout) credited to an **Account**, updating live balances and **Safe-to-Spend** without requiring a fixed monthly income schedule.
_Avoid_: Deposit, credit, paycheck

**Receipt (Касова бележка / Е-бон)**:
A single retail purchase captured either as a paper receipt photo (with optional **NRA Fiscal QR**) or an imported digital receipt file (Lidl Plus / Kaufland Card), reconciling to a parent total and broken down into **Line Items**.
_Avoid_: Slip, invoice, transaction, file upload

**NRA Fiscal QR (НАП Н-18 QR)**:
The structured fiscal code (`FM*ReceiptNo*Date*Time*Total`) printed on Bulgarian Ordinance H-18 receipts, used for fast ~1-second total/date lock, reconciliation, and receipt deduplication.
_Avoid_: Barcode, QR string, tax code

**Line Item (Артикул)**:
An individual product or discount row extracted from a **Receipt**, normalized from abbreviated Bulgarian POS text into a canonical product name, unit price, VAT group, and **Category**.
_Avoid_: Row, product entry, split

**Super-Group (Супер-група)**:
One of four beginner-facing top-level spending buckets shown by default on the **Budget** screen, expanding on tap into the underlying 18 **Categories**.
_Avoid_: Top category, parent bucket, section

**Category (Категория)**:
One of 18 canonical spending classifications — 14 retail categories shared 1:1 with the separate offers tracker plus 4 household-only categories.
_Avoid_: Tag, group, label, subcategory

**Price Radar (Ценови радар)**:
A personal SKU unit-price history derived solely from the user's own **Line Items**, comparing current purchase prices against the user's historical median unit price across stores.
_Avoid_: Price index, inflation tracker, SKU baselines

**Budget Bridge (Мост към Оферти)**:
The dormant, read-only `blagoslov333.bridge.v1` contract exposing category burn rates, **Price Radar** medians, and detected loyalty cards for future integration with the separate offers tracker without coupling the standalone money manager UI.
_Avoid_: Live JSON contract, API sync, merged tracker

**Canonical Currency (Канонична валута)**:
Euro (`EUR`), the sole currency rendered across all user-facing screens; legacy BGN receipts are converted deterministically at ingestion using the fixed rate `1.95583` without cluttering the UI with dual-currency lines.
_Avoid_: Dual display, BGN subtitle, secondary currency
