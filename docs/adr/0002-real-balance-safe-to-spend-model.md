# ADR-0002: Real-Balance Safe-to-Spend Model with First-Class Income & Operational vs. Reserve Accounts

The home screen's primary metric (**Safe-to-Spend / Свободни за харчене**) will be computed from live **Operational Account** balances (`Карта + Кеш`) minus unpaid **Scheduled Obligations** due this month minus allocated **Savings Goals**, backed by a first-class `income_entries` table and an explicit `include_in_safe_to_spend` flag separating **Operational Accounts** from **Reserve Accounts**. This supersedes the fixed-budget-cap model in the Python prototype (`src/blagoslov333_money/ledger.py`, which had no income ledger and subtracted spending from a static `1,010 €` budget sum), because fixed caps and assumed fixed salaries break down under irregular/freelance/variable cashflows and fail to reflect true available cash.

## Considered Options
- **Fixed Monthly Budget Cap (`ledger.py` v1)** — Rejected: tracks category limits but hides real account balances, rent, and income, violating the core anti-goal of needing the full financial picture.
- **Fixed Expected Monthly Income Plan** — Rejected: assumes a steady monthly paycheck and becomes misleading whenever project/freelance income arrives irregularly.
- **Strict Zero-Based Envelopes (YNAB/Actual style)** — Deferred to optional Layer 3 rollover settings: too much upfront allocation friction for a 5-second beginner-friendly daily loop.

## Consequences
- Room SQLite schema v2 adds `income_entries`, `goals`, and `accounts.include_in_safe_to_spend` (default `1` for card/cash, `0` for reserve buffer).
- Category limits remain supported for gentle pace bars across the 4 **Super-Groups** / 18 **Categories** and for computing `budget_pressure_multiplier` in `blagoslov333.bridge.v1`, while the hero number always reflects real spendable liquidity.
