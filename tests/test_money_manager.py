"""Automated verification suite for Blagoslov333 Money Manager ($0 local-first prototype)."""

from __future__ import annotations

import json
from pathlib import Path

from fastapi.testclient import TestClient

from blagoslov333_money import BRIDGE_SCHEMA_VERSION, EUR_TO_BGN
from blagoslov333_money.build_site import HTML_PATH, build_site
from blagoslov333_money.categories import OFFERS_CATEGORY_GROUPS, classify_receipt_item
from blagoslov333_money.ledger import (
    DB_PATH,
    export_bridge_v1_context,
    get_learned_rules,
    init_db,
    load_full_state,
    update_receipt_item,
)
from blagoslov333_money.ocr_engine import detect_qr_codes, parse_nra_qr_payload
from blagoslov333_money.receipt_parser import parse_any_receipt_upload
from blagoslov333_money.samples import (
    BENCHMARK_REPORT_PATH,
    BG_PHOTO_DIR,
    ERECEIPT_DIR,
    WILD_DIR,
    render_qr_pil,
)
from blagoslov333_money.server import app


def test_nra_h18_qr_roundtrip_and_parser() -> None:
    payload = "50291482*0041928*2026-12-06*17:42:11*24.85"
    qr_pil = render_qr_pil(payload, module_px=6, border=4)
    import cv2
    import numpy as np

    bgr = cv2.cvtColor(np.array(qr_pil), cv2.COLOR_RGB2BGR)
    raw, parsed = detect_qr_codes(bgr)
    assert raw == payload
    assert parsed is not None
    assert parsed.fiscal_memory_no == "50291482"
    assert parsed.receipt_no == "0041928"
    assert parsed.date_iso == "2026-12-06"
    assert parsed.total_amount == 24.85
    assert parse_nra_qr_payload("not-a-qr") is None


def test_bulgarian_abbreviations_and_homoglyph_resilience() -> None:
    cases = [
        ("КИС.МЛ. ВЕРЕЯ 3.6% 400Г", "Млечни и яйца"),
        ("СB.ПЛЕШ. ОХЛ", "Месо и риба"),  # Latin B homoglyph
        ("ДОМ.РО3", "Плодове и зеленчуци"),  # Digit 3 -> З
        ("ОЛ.СЛЬНЧ. 1Л", "Основни храни"),  # Ь -> Ъ
        ("РАRОDОNТАХ ПАСТА 3.ЗЪБИ 75MЛ", "Козметика и дрогерия"),  # mixed glyphs
        ("ШОК. МИLКА 10ОГ", "Сладки и закуски"),  # must NOT match "кола"
        ("НУРОФЕН ФОРТЕ 400МГ ТАБЛ.", "Аптека и здраве"),
    ]
    for raw, expected_cat in cases:
        res = classify_receipt_item(raw)
        assert res.category_group == expected_cat, f"{raw} -> {res.category_group} != {expected_cat}"


def test_benchmark_report_thresholds_met() -> None:
    assert BENCHMARK_REPORT_PATH.exists()
    report = json.loads(BENCHMARK_REPORT_PATH.read_text(encoding="utf-8"))
    assert report["extra_spend_usd"] == 0.0
    ov = report["overall"]
    assert ov["receipts_count"] == 12
    assert ov["gt_items_count"] == 92
    assert ov["price_matched_items"] >= 88
    assert ov["categorisation_accuracy_pct"] >= 95.0
    assert ov["total_match_count"] == 12
    assert ov["sum_reconciled_count"] == 12
    assert ov["qr_verified_count"] == ov["qr_expected_count"] == 7

    # All 3 cohorts present and non-empty
    for cohort in ("real_wild_photo", "bg_h18_photo_benchmark", "bg_ereceipt_fixture"):
        assert report["by_cohort"][cohort]["receipts_count"] >= 3


def test_ereceipt_pdf_and_json_direct_ingestion() -> None:
    lidl_pdf = ERECEIPT_DIR / "lidl_plus_varna_ereceipt.pdf"
    kaufland_pdf = ERECEIPT_DIR / "kaufland_card_varna_ereceipt.pdf"
    lidl_json = ERECEIPT_DIR / "lidl_plus_varna_ereceipt.json"
    for fp, expected_merchant, expected_total in [
        (lidl_pdf, "Lidl", 27.32),
        (kaufland_pdf, "Kaufland", 29.88),
        (lidl_json, "Lidl", 14.37),
    ]:
        parsed = parse_any_receipt_upload(fp.read_bytes(), fp.name)
        assert parsed.merchant_name == expected_merchant
        assert abs(parsed.total_eur - expected_total) <= 0.02
        assert parsed.sum_reconciled is True
        assert len(parsed.items) >= 8


def test_manual_correction_learns_rule_in_isolated_db(tmp_path: Path) -> None:
    db = tmp_path / "test_money.sqlite"
    conn = init_db(db)
    from blagoslov333_money.ledger import save_parsed_receipt

    lidl_json = ERECEIPT_DIR / "lidl_plus_varna_ereceipt.json"
    parsed = parse_any_receipt_upload(lidl_json.read_bytes(), lidl_json.name)
    save_parsed_receipt(conn, parsed, sample_cohort="user_upload")
    item_id = conn.execute("SELECT id FROM receipt_items LIMIT 1").fetchone()["id"]
    updated = update_receipt_item(conn, item_id, category_group="Основни храни", remember_rule=True)
    assert updated["category_group"] == "Основни храни"
    assert updated["manually_corrected"] == 1
    learned = get_learned_rules(conn)
    assert len(learned) >= 1
    conn.close()


def test_bridge_v1_contract_is_designed_not_merged() -> None:
    conn = init_db(DB_PATH)
    bridge = export_bridge_v1_context(conn, month="2026-12")
    conn.close()
    assert bridge["schema_version"] == BRIDGE_SCHEMA_VERSION
    assert bridge["integration_status"] == "designed_not_merged"
    assert bridge["eur_to_bgn"] == EUR_TO_BGN
    assert len(bridge["category_budgets"]) == len(OFFERS_CATEGORY_GROUPS)
    assert len(bridge["personal_item_baselines"]) >= 25
    assert "lidl_plus" in bridge["offer_ranking_directives"]["loyalty_cards_held"]
    assert "kaufland_card" in bridge["offer_ranking_directives"]["loyalty_cards_held"]


def test_fastapi_endpoints_and_standalone_html(tmp_path: Path) -> None:
    built = build_site(DB_PATH)
    assert Path(built["html_path"]).exists()
    assert built["html_bytes"] > 15_000
    html = HTML_PATH.read_text(encoding="utf-8")
    assert "Blagoslov333 Money" in html
    assert "blagoslov333.bridge.v1" in html
    assert "https://cdn." not in html  # zero CDN dependencies

    client = TestClient(app)
    r_index = client.get("/")
    assert r_index.status_code == 200
    assert "Blagoslov333 Money" in r_index.text

    r_state = client.get("/api/state?month=2026-12")
    assert r_state.status_code == 200
    st = r_state.json()
    assert len(st["receipts"]) >= 12
    assert st["budget"]["total_limit_eur"] > 0

    r_bridge = client.get("/api/bridge/v1/budget-context?month=2026-12")
    assert r_bridge.status_code == 200
    assert r_bridge.json()["schema_version"] == BRIDGE_SCHEMA_VERSION

    r_csv = client.get("/api/export/csv")
    assert r_csv.status_code == 200
    assert "receipt_id,date,merchant" in r_csv.text
