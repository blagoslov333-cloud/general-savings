r"""Local-first SQLite personal money manager ledger & Blagoslov333 Offers Bridge (`blagoslov333.bridge.v1`).

100% separate database (`data/money.sqlite`) from the Offers Tracker (`general-deals/data/offers.sqlite`).
Designed from day one so the Offers Tracker can consume `export_bridge_v1_context()` read-only
when combining the two systems.
"""

from __future__ import annotations

import csv
import io
import json
import sqlite3
import statistics
from datetime import date, datetime
from pathlib import Path
from typing import Any

from blagoslov333_money import BRIDGE_SCHEMA_VERSION, EUR_TO_BGN
from blagoslov333_money.categories import (
    ALL_MONEY_CATEGORIES,
    DEFAULT_MONTHLY_BUDGETS_EUR,
    OFFERS_CATEGORY_GROUPS,
    is_offers_trackable_category,
)
from blagoslov333_money.receipt_parser import ParsedReceipt

REPO_ROOT = Path(__file__).resolve().parents[2]
DATA_DIR = REPO_ROOT / "data"
DB_PATH = DATA_DIR / "money.sqlite"


def init_db(db_path: Path = DB_PATH) -> sqlite3.Connection:
    db_path.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(db_path)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys = ON;")

    conn.executescript(
        """
        CREATE TABLE IF NOT EXISTS accounts (
            id TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            account_type TEXT NOT NULL,
            currency TEXT NOT NULL DEFAULT 'EUR',
            opening_balance_eur REAL NOT NULL DEFAULT 0.0
        );

        CREATE TABLE IF NOT EXISTS monthly_budgets (
            month TEXT NOT NULL,
            category_group TEXT NOT NULL,
            limit_eur REAL NOT NULL,
            rollover_enabled INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY (month, category_group)
        );

        CREATE TABLE IF NOT EXISTS receipts (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            source_type TEXT NOT NULL,
            sample_cohort TEXT NOT NULL DEFAULT 'user_upload',
            filename TEXT NOT NULL,
            merchant_name TEXT NOT NULL,
            merchant_slug TEXT NOT NULL,
            eik TEXT NOT NULL DEFAULT '',
            store_address TEXT NOT NULL DEFAULT '',
            receipt_date TEXT NOT NULL,
            receipt_time TEXT NOT NULL DEFAULT '12:00:00',
            currency_detected TEXT NOT NULL DEFAULT 'EUR',
            total_eur REAL NOT NULL,
            total_bgn REAL NOT NULL,
            items_sum_eur REAL NOT NULL,
            sum_delta_eur REAL NOT NULL,
            sum_reconciled INTEGER NOT NULL DEFAULT 0,
            qr_verified INTEGER NOT NULL DEFAULT 0,
            qr_payload TEXT,
            ocr_engine TEXT NOT NULL,
            ocr_confidence REAL NOT NULL DEFAULT 1.0,
            elapsed_ms INTEGER NOT NULL DEFAULT 0,
            account_id TEXT NOT NULL DEFAULT 'card_main',
            vat_json TEXT NOT NULL DEFAULT '[]',
            warnings_json TEXT NOT NULL DEFAULT '[]',
            raw_text TEXT NOT NULL DEFAULT '',
            created_at TEXT NOT NULL
        );

        CREATE TABLE IF NOT EXISTS receipt_items (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            receipt_id INTEGER NOT NULL REFERENCES receipts(id) ON DELETE CASCADE,
            raw_name TEXT NOT NULL,
            normalized_name TEXT NOT NULL,
            qty REAL NOT NULL DEFAULT 1.0,
            unit_price_eur REAL NOT NULL,
            line_total_eur REAL NOT NULL,
            vat_group TEXT NOT NULL DEFAULT 'Б',
            category_group TEXT NOT NULL,
            category_detail TEXT NOT NULL DEFAULT '',
            confidence REAL NOT NULL DEFAULT 1.0,
            is_discount INTEGER NOT NULL DEFAULT 0,
            manually_corrected INTEGER NOT NULL DEFAULT 0,
            matched_rule TEXT NOT NULL DEFAULT ''
        );

        CREATE TABLE IF NOT EXISTS recurring_rules (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT NOT NULL,
            category_group TEXT NOT NULL,
            amount_eur REAL NOT NULL,
            day_of_month INTEGER NOT NULL DEFAULT 1,
            account_id TEXT NOT NULL DEFAULT 'card_main',
            active INTEGER NOT NULL DEFAULT 1
        );

        CREATE TABLE IF NOT EXISTS manual_transactions (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            tx_date TEXT NOT NULL,
            title TEXT NOT NULL,
            category_group TEXT NOT NULL,
            amount_eur REAL NOT NULL,
            account_id TEXT NOT NULL DEFAULT 'card_main',
            note TEXT NOT NULL DEFAULT '',
            created_at TEXT NOT NULL
        );

        CREATE TABLE IF NOT EXISTS category_corrections (
            pattern TEXT PRIMARY KEY,
            category_group TEXT NOT NULL,
            hits INTEGER NOT NULL DEFAULT 1,
            updated_at TEXT NOT NULL
        );

        CREATE TABLE IF NOT EXISTS meta_kv (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        );
        """
    )

    # Seed starter accounts once
    if conn.execute("SELECT COUNT(*) FROM accounts").fetchone()[0] == 0:
        conn.executemany(
            "INSERT INTO accounts (id, name, account_type, currency, opening_balance_eur) VALUES (?, ?, ?, ?, ?)",
            [
                ("card_main", "Основна дебитна карта (EUR)", "checking", "EUR", 1450.00),
                ("cash_wallet", "В брой (EUR / BGN)", "cash", "EUR", 180.00),
                ("savings_buf", "Резервен буфер", "savings", "EUR", 2500.00),
            ],
        )

    # Seed starter recurring expenses (non-receipt fixed bills — transparent editable baseline)
    if conn.execute("SELECT COUNT(*) FROM recurring_rules").fetchone()[0] == 0:
        conn.executemany(
            "INSERT INTO recurring_rules (title, category_group, amount_eur, day_of_month, account_id, active) VALUES (?, ?, ?, ?, ?, 1)",
            [
                ("Ток / Енерго-Про Варна", "Сметки и наем", 78.00, 15, "card_main"),
                ("Интернет и мобилен план", "Сметки и наем", 26.50, 10, "card_main"),
                ("Вода / ВиК Варна", "Сметки и наем", 19.50, 20, "card_main"),
                ("Облачни и AI абонаменти", "Абонаменти и услуги", 24.00, 16, "card_main"),
            ],
        )

    # Ensure current month budgets exist
    ensure_month_budgets(conn, "2026-12")
    conn.commit()
    return conn


def ensure_month_budgets(conn: sqlite3.Connection, month: str) -> None:
    for cat in ALL_MONEY_CATEGORIES:
        limit = DEFAULT_MONTHLY_BUDGETS_EUR.get(cat, 30.0)
        conn.execute(
            "INSERT OR IGNORE INTO monthly_budgets (month, category_group, limit_eur, rollover_enabled) VALUES (?, ?, ?, 0)",
            (month, cat, limit),
        )


def get_learned_rules(conn: sqlite3.Connection) -> dict[str, str]:
    return {
        row["pattern"]: row["category_group"]
        for row in conn.execute("SELECT pattern, category_group FROM category_corrections ORDER BY hits DESC")
    }


def save_parsed_receipt(
    conn: sqlite3.Connection,
    parsed: ParsedReceipt,
    *,
    account_id: str = "card_main",
    sample_cohort: str = "user_upload",
    override_month: str | None = None,
) -> int:
    """Persist a parsed receipt + every line item into SQLite and ensure its budget month exists."""
    r_date = parsed.receipt_date
    if override_month and not r_date.startswith(override_month):
        # Preserve original date in raw_text, place in budget month only if explicitly requested
        pass
    month = r_date[:7]
    ensure_month_budgets(conn, month)

    now_iso = datetime.now().isoformat(timespec="seconds")
    cur = conn.execute(
        """
        INSERT INTO receipts (
            source_type, sample_cohort, filename, merchant_name, merchant_slug, eik,
            store_address, receipt_date, receipt_time, currency_detected,
            total_eur, total_bgn, items_sum_eur, sum_delta_eur, sum_reconciled,
            qr_verified, qr_payload, ocr_engine, ocr_confidence, elapsed_ms,
            account_id, vat_json, warnings_json, raw_text, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (
            parsed.source_type,
            sample_cohort,
            parsed.filename,
            parsed.merchant_name,
            parsed.merchant_slug,
            parsed.eik,
            parsed.store_address,
            parsed.receipt_date,
            parsed.receipt_time,
            parsed.currency_detected,
            parsed.total_eur,
            parsed.total_bgn,
            parsed.items_sum_eur,
            parsed.sum_delta_eur,
            1 if parsed.sum_reconciled else 0,
            1 if parsed.qr_verified else 0,
            parsed.qr_payload,
            parsed.ocr_engine,
            parsed.ocr_confidence,
            parsed.elapsed_ms,
            account_id,
            json.dumps([vars(v) for v in parsed.vat_lines], ensure_ascii=False),
            json.dumps(parsed.warnings, ensure_ascii=False),
            "\n".join(parsed.raw_lines),
            now_iso,
        ),
    )
    receipt_id = int(cur.lastrowid)

    conn.executemany(
        """
        INSERT INTO receipt_items (
            receipt_id, raw_name, normalized_name, qty, unit_price_eur, line_total_eur,
            vat_group, category_group, category_detail, confidence, is_discount,
            manually_corrected, matched_rule
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)
        """,
        [
            (
                receipt_id,
                it.raw_name,
                it.normalized_name,
                it.qty,
                it.unit_price_eur,
                it.line_total_eur,
                it.vat_group,
                it.category_group,
                it.category_detail,
                it.confidence,
                1 if it.is_discount else 0,
                it.matched_rule,
            )
            for it in parsed.items
        ],
    )
    conn.commit()
    return receipt_id


def update_receipt_item(
    conn: sqlite3.Connection,
    item_id: int,
    *,
    category_group: str | None = None,
    raw_name: str | None = None,
    line_total_eur: float | None = None,
    remember_rule: bool = True,
) -> dict[str, Any]:
    """Manual correction fallback: fix a single extracted item and optionally learn the rule."""
    row = conn.execute("SELECT * FROM receipt_items WHERE id = ?", (item_id,)).fetchone()
    if row is None:
        raise KeyError(f"Item {item_id} not found")

    new_cat = category_group or row["category_group"]
    new_name = raw_name.strip() if raw_name is not None else row["raw_name"]
    new_total = round(float(line_total_eur), 2) if line_total_eur is not None else row["line_total_eur"]

    conn.execute(
        """
        UPDATE receipt_items
        SET category_group = ?, raw_name = ?, line_total_eur = ?, manually_corrected = 1, confidence = 1.0
        WHERE id = ?
        """,
        (new_cat, new_name, new_total, item_id),
    )

    if remember_rule and category_group and row["normalized_name"]:
        pat = row["normalized_name"].strip().lower()[:48]
        if pat:
            conn.execute(
                """
                INSERT INTO category_corrections (pattern, category_group, hits, updated_at)
                VALUES (?, ?, 1, ?)
                ON CONFLICT(pattern) DO UPDATE SET
                    category_group = excluded.category_group,
                    hits = category_corrections.hits + 1,
                    updated_at = excluded.updated_at
                """,
                (pat, new_cat, datetime.now().isoformat(timespec="seconds")),
            )

    # Recompute receipt sum reconciliation
    rid = row["receipt_id"]
    rec = conn.execute("SELECT total_eur FROM receipts WHERE id = ?", (rid,)).fetchone()
    new_sum = conn.execute("SELECT COALESCE(SUM(line_total_eur), 0) FROM receipt_items WHERE receipt_id = ?", (rid,)).fetchone()[0]
    delta = round(float(new_sum) - float(rec["total_eur"]), 2)
    conn.execute(
        "UPDATE receipts SET items_sum_eur = ?, sum_delta_eur = ?, sum_reconciled = ? WHERE id = ?",
        (round(float(new_sum), 2), delta, 1 if abs(delta) <= 0.05 else 0, rid),
    )
    conn.commit()
    return dict(conn.execute("SELECT * FROM receipt_items WHERE id = ?", (item_id,)).fetchone())


def update_monthly_budget(conn: sqlite3.Connection, month: str, category_group: str, limit_eur: float) -> dict[str, Any]:
    ensure_month_budgets(conn, month)
    conn.execute(
        """
        INSERT INTO monthly_budgets (month, category_group, limit_eur, rollover_enabled)
        VALUES (?, ?, ?, 0)
        ON CONFLICT(month, category_group) DO UPDATE SET limit_eur = excluded.limit_eur
        """,
        (month, category_group, max(0.0, round(float(limit_eur), 2))),
    )
    conn.commit()
    return {"month": month, "category_group": category_group, "limit_eur": round(float(limit_eur), 2)}


def add_manual_transaction(
    conn: sqlite3.Connection,
    *,
    tx_date: str,
    title: str,
    category_group: str,
    amount_eur: float,
    account_id: str = "card_main",
    note: str = "",
) -> int:
    ensure_month_budgets(conn, tx_date[:7])
    cur = conn.execute(
        """
        INSERT INTO manual_transactions (tx_date, title, category_group, amount_eur, account_id, note, created_at)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """,
        (tx_date, title.strip(), category_group, round(float(amount_eur), 2), account_id, note.strip(), datetime.now().isoformat(timespec="seconds")),
    )
    conn.commit()
    return int(cur.lastrowid)


def compute_monthly_budget_view(conn: sqlite3.Connection, month: str = "2026-12", *, include_wild_historic: bool = False) -> dict[str, Any]:
    """Build complete monthly budget view combining receipt line items + manual fallback + recurring projections."""
    ensure_month_budgets(conn, month)
    budget_rows = {
        r["category_group"]: float(r["limit_eur"])
        for r in conn.execute("SELECT category_group, limit_eur FROM monthly_budgets WHERE month = ?", (month,))
    }

    # Receipt item spending by category for the selected month
    if include_wild_historic:
        item_rows = conn.execute(
            """
            SELECT ri.category_group, SUM(ri.line_total_eur) AS spent, COUNT(*) AS item_cnt,
                   SUM(CASE WHEN ri.is_discount = 1 THEN ABS(ri.line_total_eur) ELSE 0 END) AS disc_saved
            FROM receipt_items ri
            JOIN receipts r ON r.id = ri.receipt_id
            WHERE substr(r.receipt_date, 1, 7) = ?
            GROUP BY ri.category_group
            """,
            (month,),
        ).fetchall()
    else:
        item_rows = conn.execute(
            """
            SELECT ri.category_group, SUM(ri.line_total_eur) AS spent, COUNT(*) AS item_cnt,
                   SUM(CASE WHEN ri.is_discount = 1 THEN ABS(ri.line_total_eur) ELSE 0 END) AS disc_saved
            FROM receipt_items ri
            JOIN receipts r ON r.id = ri.receipt_id
            WHERE substr(r.receipt_date, 1, 7) = ? AND r.sample_cohort != 'real_wild_photo'
            GROUP BY ri.category_group
            """,
            (month,),
        ).fetchall()

    spent_by_cat: dict[str, float] = {}
    items_by_cat: dict[str, int] = {}
    discounts_by_cat: dict[str, float] = {}
    for r in item_rows:
        spent_by_cat[r["category_group"]] = round(float(r["spent"] or 0.0), 2)
        items_by_cat[r["category_group"]] = int(r["item_cnt"] or 0)
        discounts_by_cat[r["category_group"]] = round(float(r["disc_saved"] or 0.0), 2)

    # Manual fallback expenses
    for r in conn.execute(
        "SELECT category_group, SUM(amount_eur) AS spent FROM manual_transactions WHERE substr(tx_date, 1, 7) = ? GROUP BY category_group",
        (month,),
    ):
        spent_by_cat[r["category_group"]] = round(spent_by_cat.get(r["category_group"], 0.0) + float(r["spent"] or 0.0), 2)

    # Active recurring obligations (e.g., electricity/internet/water/subscriptions)
    recurring_by_cat: dict[str, float] = {}
    for r in conn.execute("SELECT category_group, SUM(amount_eur) AS amt FROM recurring_rules WHERE active = 1 GROUP BY category_group"):
        recurring_by_cat[r["category_group"]] = round(float(r["amt"] or 0.0), 2)
        spent_by_cat[r["category_group"]] = round(spent_by_cat.get(r["category_group"], 0.0) + float(r["amt"] or 0.0), 2)

    categories_out: list[dict[str, Any]] = []
    for cat in ALL_MONEY_CATEGORIES:
        limit_eur = round(budget_rows.get(cat, 30.0), 2)
        spent_eur = round(spent_by_cat.get(cat, 0.0), 2)
        remaining_eur = round(limit_eur - spent_eur, 2)
        pct = round((spent_eur / limit_eur) * 100.0, 1) if limit_eur > 0 else (100.0 if spent_eur > 0 else 0.0)
        if pct >= 100.0:
            status = "over_budget"
            pressure = 1.85
        elif pct >= 75.0:
            status = "tight"
            pressure = 1.45
        elif pct >= 40.0:
            status = "on_track"
            pressure = 1.10
        else:
            status = "comfortable"
            pressure = 0.85

        categories_out.append(
            {
                "category_group": cat,
                "offers_trackable": is_offers_trackable_category(cat),
                "limit_eur": limit_eur,
                "limit_bgn": round(limit_eur * EUR_TO_BGN, 2),
                "spent_eur": spent_eur,
                "spent_bgn": round(spent_eur * EUR_TO_BGN, 2),
                "remaining_eur": remaining_eur,
                "remaining_bgn": round(remaining_eur * EUR_TO_BGN, 2),
                "burn_rate_pct": pct,
                "status": status,
                "budget_pressure_multiplier": pressure,
                "items_count": items_by_cat.get(cat, 0),
                "loyalty_discounts_eur": discounts_by_cat.get(cat, 0.0),
                "recurring_eur": recurring_by_cat.get(cat, 0.0),
            }
        )

    total_limit = round(sum(c["limit_eur"] for c in categories_out), 2)
    total_spent = round(sum(c["spent_eur"] for c in categories_out), 2)
    total_remaining = round(total_limit - total_spent, 2)
    total_discounts = round(sum(c["loyalty_discounts_eur"] for c in categories_out), 2)

    return {
        "month": month,
        "total_limit_eur": total_limit,
        "total_limit_bgn": round(total_limit * EUR_TO_BGN, 2),
        "total_spent_eur": total_spent,
        "total_spent_bgn": round(total_spent * EUR_TO_BGN, 2),
        "total_remaining_eur": total_remaining,
        "total_remaining_bgn": round(total_remaining * EUR_TO_BGN, 2),
        "overall_burn_pct": round((total_spent / total_limit) * 100.0, 1) if total_limit > 0 else 0.0,
        "loyalty_discounts_eur": total_discounts,
        "categories": categories_out,
    }


def export_bridge_v1_context(conn: sqlite3.Connection, month: str = "2026-12") -> dict[str, Any]:
    """Generate the designed (NOT yet merged) `blagoslov333.bridge.v1` contract payload for the Offers Tracker.

    The Offers Tracker (`blagoslov333-cloud/general-deals`) will read this exact JSON payload to rank weekly brochure
    offers using the user's real budget pressure, personal price baselines, preferred Varna stores,
    and loyalty cards — without direct DB coupling until explicitly merged.
    """
    budget = compute_monthly_budget_view(conn, month)

    # Rolling personal SKU baselines from actual extracted receipts (excluding wild non-BG test photos)
    rows = conn.execute(
        """
        SELECT ri.normalized_name, ri.raw_name, ri.category_group, ri.unit_price_eur, ri.line_total_eur,
               ri.qty, r.merchant_slug, r.merchant_name, r.receipt_date
        FROM receipt_items ri
        JOIN receipts r ON r.id = ri.receipt_id
        WHERE ri.is_discount = 0 AND r.sample_cohort != 'real_wild_photo'
        ORDER BY r.receipt_date DESC
        """
    ).fetchall()

    sku_groups: dict[str, dict[str, Any]] = {}
    store_visits: dict[str, dict[str, Any]] = {}
    for r in rows:
        key = r["normalized_name"].strip().lower()
        if not key or len(key) < 3:
            continue
        g = sku_groups.setdefault(
            key,
            {
                "normalized_name": key,
                "display_name": r["raw_name"],
                "category_group": r["category_group"],
                "unit_prices_eur": [],
                "purchase_count": 0,
                "total_spent_eur": 0.0,
                "last_bought_date": r["receipt_date"],
                "stores_seen": set(),
            },
        )
        g["unit_prices_eur"].append(float(r["unit_price_eur"]))
        g["purchase_count"] += 1
        g["total_spent_eur"] = round(g["total_spent_eur"] + float(r["line_total_eur"]), 2)
        g["stores_seen"].add(r["merchant_slug"])

        sv = store_visits.setdefault(
            r["merchant_slug"],
            {"shop_slug": r["merchant_slug"], "shop_name": r["merchant_name"], "items_bought": 0, "spent_eur": 0.0},
        )
        sv["items_bought"] += 1
        sv["spent_eur"] = round(sv["spent_eur"] + float(r["line_total_eur"]), 2)

    personal_baselines = [
        {
            "normalized_name": v["normalized_name"],
            "display_name": v["display_name"],
            "category_group": v["category_group"],
            "median_unit_price_eur": round(statistics.median(v["unit_prices_eur"]), 2),
            "last_unit_price_eur": round(v["unit_prices_eur"][0], 2),
            "purchase_count": v["purchase_count"],
            "total_spent_eur": v["total_spent_eur"],
            "last_bought_date": v["last_bought_date"],
            "stores_seen": sorted(v["stores_seen"]),
        }
        for v in sorted(sku_groups.values(), key=lambda x: (-x["purchase_count"], -x["total_spent_eur"]))
    ]

    # Budget-aware routing directives for the Offers Tracker
    retail_cats = [c for c in budget["categories"] if c["category_group"] in OFFERS_CATEGORY_GROUPS]
    priority_save_cats = [c["category_group"] for c in retail_cats if c["burn_rate_pct"] >= 60.0]
    suppress_impulse_cats = [c["category_group"] for c in retail_cats if c["category_group"] in ("Електроника и уреди", "Сладки и закуски") and c["burn_rate_pct"] >= 85.0]
    if not priority_save_cats:
        priority_save_cats = [
            c["category_group"]
            for c in sorted(retail_cats, key=lambda x: -x["spent_eur"])[:4]
            if c["spent_eur"] > 0
        ]

    # Detect loyalty cards observed on receipts
    loyalty_cards: set[str] = set()
    for r in conn.execute("SELECT source_type, raw_text FROM receipts WHERE sample_cohort != 'real_wild_photo'"):
        low = (r["source_type"] + " " + r["raw_text"]).lower()
        if "lidl plus" in low or "lidl_plus" in low:
            loyalty_cards.add("lidl_plus")
        if "kaufland card" in low or "kaufland_card" in low or "k-card" in low:
            loyalty_cards.add("kaufland_card")
        if "billa card" in low:
            loyalty_cards.add("billa_card")

    return {
        "schema_version": BRIDGE_SCHEMA_VERSION,
        "integration_status": "designed_not_merged",
        "producer": "blagoslov333-money (local port 8789)",
        "intended_consumer": "blagoslov333 offers tracker (separate repo blagoslov333-cloud/general-deals, port 8788)",
        "generated_at": datetime.now().isoformat(timespec="seconds"),
        "month": month,
        "currency": "EUR",
        "eur_to_bgn": EUR_TO_BGN,
        "city": "Варна",
        "budget_summary": {
            "total_limit_eur": budget["total_limit_eur"],
            "total_spent_eur": budget["total_spent_eur"],
            "total_remaining_eur": budget["total_remaining_eur"],
            "overall_burn_pct": budget["overall_burn_pct"],
            "loyalty_discounts_realised_eur": budget["loyalty_discounts_eur"],
        },
        "category_budgets": [
            {
                "category_group": c["category_group"],
                "limit_eur": c["limit_eur"],
                "spent_eur": c["spent_eur"],
                "remaining_eur": c["remaining_eur"],
                "burn_rate_pct": c["burn_rate_pct"],
                "status": c["status"],
                "budget_pressure_multiplier": c["budget_pressure_multiplier"],
            }
            for c in retail_cats
        ],
        "offer_ranking_directives": {
            "priority_savings_categories": priority_save_cats,
            "suppress_impulse_categories": suppress_impulse_cats,
            "loyalty_cards_held": sorted(loyalty_cards),
            "preferred_shops": sorted(store_visits.values(), key=lambda x: -x["spent_eur"]),
            "scoring_formula": "(personal_baseline_savings_pct * 0.45 + promo_discount_pct * 0.15) * budget_pressure_multiplier * restock_urgency * store_affinity",
        },
        "personal_item_baselines": personal_baselines[:40],
        "realised_savings_contract": {
            "description": "When merged, newly scanned receipt items match active offers on receipt_date + personal 90-day median unit price to log verified realised_savings_eur.",
            "current_loyalty_receipt_savings_eur": budget["loyalty_discounts_eur"],
        },
    }


def load_full_state(conn: sqlite3.Connection, month: str = "2026-12") -> dict[str, Any]:
    """Load complete Money Manager dashboard state for web UI & REST API."""
    accounts = [dict(r) for r in conn.execute("SELECT * FROM accounts")]
    # Compute live account balances from opening_balance - receipts - manual_tx - recurring
    for acc in accounts:
        aid = acc["id"]
        r_sum = conn.execute(
            "SELECT COALESCE(SUM(total_eur), 0) FROM receipts WHERE account_id = ? AND sample_cohort != 'real_wild_photo'",
            (aid,),
        ).fetchone()[0]
        m_sum = conn.execute("SELECT COALESCE(SUM(amount_eur), 0) FROM manual_transactions WHERE account_id = ?", (aid,)).fetchone()[0]
        rec_sum = conn.execute("SELECT COALESCE(SUM(amount_eur), 0) FROM recurring_rules WHERE account_id = ? AND active = 1", (aid,)).fetchone()[0]
        acc["spent_eur"] = round(float(r_sum) + float(m_sum) + float(rec_sum), 2)
        acc["balance_eur"] = round(float(acc["opening_balance_eur"]) - acc["spent_eur"], 2)
        acc["balance_bgn"] = round(acc["balance_eur"] * EUR_TO_BGN, 2)

    receipts = []
    for r in conn.execute("SELECT * FROM receipts ORDER BY receipt_date DESC, id DESC"):
        rd = dict(r)
        rd["vat_lines"] = json.loads(rd.pop("vat_json") or "[]")
        rd["warnings"] = json.loads(rd.pop("warnings_json") or "[]")
        rd["items"] = [
            dict(it)
            for it in conn.execute("SELECT * FROM receipt_items WHERE receipt_id = ? ORDER BY id ASC", (rd["id"],))
        ]
        receipts.append(rd)

    recurring = [dict(r) for r in conn.execute("SELECT * FROM recurring_rules ORDER BY day_of_month ASC")]
    manual_tx = [dict(r) for r in conn.execute("SELECT * FROM manual_transactions ORDER BY tx_date DESC, id DESC")]
    learned_rules = [dict(r) for r in conn.execute("SELECT * FROM category_corrections ORDER BY hits DESC")]

    meta = {}
    for row in conn.execute("SELECT key, value FROM meta_kv"):
        try:
            meta[row["key"]] = json.loads(row["value"])
        except Exception:
            meta[row["key"]] = row["value"]

    budget = compute_monthly_budget_view(conn, month)
    bridge_v1 = export_bridge_v1_context(conn, month)

    return {
        "meta": meta,
        "eur_to_bgn": EUR_TO_BGN,
        "month": month,
        "categories": list(ALL_MONEY_CATEGORIES),
        "offers_categories": list(OFFERS_CATEGORY_GROUPS),
        "accounts": accounts,
        "budget": budget,
        "receipts": receipts,
        "recurring_rules": recurring,
        "manual_transactions": manual_tx,
        "learned_rules": learned_rules,
        "bridge_v1": bridge_v1,
    }


def export_items_csv(conn: sqlite3.Connection) -> str:
    """Export all receipt line items as UTF-8 CSV (full data ownership)."""
    buf = io.StringIO()
    writer = csv.writer(buf)
    writer.writerow(
        [
            "receipt_id", "date", "merchant", "source_type", "cohort",
            "raw_name", "normalized_name", "qty", "unit_price_eur",
            "line_total_eur", "line_total_bgn", "vat_group",
            "category_group", "confidence", "manually_corrected",
        ]
    )
    for row in conn.execute(
        """
        SELECT r.id AS receipt_id, r.receipt_date, r.merchant_name, r.source_type, r.sample_cohort,
               ri.raw_name, ri.normalized_name, ri.qty, ri.unit_price_eur, ri.line_total_eur,
               ri.vat_group, ri.category_group, ri.confidence, ri.manually_corrected
        FROM receipt_items ri
        JOIN receipts r ON r.id = ri.receipt_id
        ORDER BY r.receipt_date DESC, ri.id ASC
        """
    ):
        writer.writerow(
            [
                row["receipt_id"], row["receipt_date"], row["merchant_name"], row["source_type"], row["sample_cohort"],
                row["raw_name"], row["normalized_name"], row["qty"], row["unit_price_eur"],
                row["line_total_eur"], round(float(row["line_total_eur"]) * EUR_TO_BGN, 2),
                row["vat_group"], row["category_group"], row["confidence"], row["manually_corrected"],
            ]
        )
    return buf.getvalue()
