"""Local FastAPI server for Blagoslov333 Money Manager prototype (port 8789, $0 local-first).

Strictly separate from the Blagoslov333 Offers Tracker (blagoslov333-cloud/general-deals, port 8788).
Exposes the designed (not yet merged) `GET /api/bridge/v1/budget-context` interface point.
"""

from __future__ import annotations

from typing import Any

from fastapi import FastAPI, File, Form, HTTPException, Query, UploadFile
from fastapi.responses import HTMLResponse, PlainTextResponse
from pydantic import BaseModel

from blagoslov333_money.build_site import HTML_PATH, build_site
from blagoslov333_money.ledger import (
    DB_PATH,
    add_manual_transaction,
    export_bridge_v1_context,
    export_items_csv,
    get_learned_rules,
    init_db,
    load_full_state,
    save_parsed_receipt,
    update_monthly_budget,
    update_receipt_item,
)
from blagoslov333_money.receipt_parser import parse_any_receipt_upload

app = FastAPI(
    title="Blagoslov333 Money Manager & Bulgarian Receipt Prototype API",
    version="0.1.0",
)


class ItemPatchRequest(BaseModel):
    category_group: str | None = None
    raw_name: str | None = None
    line_total_eur: float | None = None
    remember_rule: bool = True


class BudgetUpdateRequest(BaseModel):
    limit_eur: float


class ManualTransactionRequest(BaseModel):
    tx_date: str
    title: str
    category_group: str
    amount_eur: float
    account_id: str = "card_main"
    note: str = ""


@app.get("/", response_class=HTMLResponse)
def index() -> HTMLResponse:
    if not HTML_PATH.exists():
        build_site(DB_PATH)
    return HTMLResponse(HTML_PATH.read_text(encoding="utf-8"))


@app.get("/api/state")
def api_state(month: str = Query("2026-12")) -> dict[str, Any]:
    conn = init_db(DB_PATH)
    try:
        return load_full_state(conn, month=month)
    finally:
        conn.close()


@app.post("/api/ingest/receipt")
async def api_ingest_receipt(
    file: UploadFile = File(...),
    account_id: str = Form("card_main"),
) -> dict[str, Any]:
    raw = await file.read()
    if not raw:
        raise HTTPException(status_code=400, detail="Празен файл.")
    filename = file.filename or "receipt.jpg"
    conn = init_db(DB_PATH)
    try:
        learned = get_learned_rules(conn)
        try:
            parsed = parse_any_receipt_upload(raw, filename, learned_rules=learned)
        except Exception as exc:
            raise HTTPException(status_code=422, detail=f"Грешка при разпознаване: {exc}") from exc
        receipt_id = save_parsed_receipt(conn, parsed, account_id=account_id, sample_cohort="user_upload")
        state = load_full_state(conn, month=parsed.receipt_date[:7])
        build_site(DB_PATH)
        return {
            "receipt_id": receipt_id,
            "parsed": parsed.to_dict(),
            "state": state,
        }
    finally:
        conn.close()


@app.patch("/api/items/{item_id}")
def api_patch_item(item_id: int, req: ItemPatchRequest, month: str = Query("2026-12")) -> dict[str, Any]:
    conn = init_db(DB_PATH)
    try:
        try:
            updated = update_receipt_item(
                conn,
                item_id,
                category_group=req.category_group,
                raw_name=req.raw_name,
                line_total_eur=req.line_total_eur,
                remember_rule=req.remember_rule,
            )
        except KeyError as exc:
            raise HTTPException(status_code=404, detail=str(exc)) from exc
        state = load_full_state(conn, month=month)
        build_site(DB_PATH)
        return {"item": updated, "state": state}
    finally:
        conn.close()


@app.put("/api/budgets/{month}/{category_group}")
def api_put_budget(month: str, category_group: str, req: BudgetUpdateRequest) -> dict[str, Any]:
    conn = init_db(DB_PATH)
    try:
        res = update_monthly_budget(conn, month, category_group, req.limit_eur)
        state = load_full_state(conn, month=month)
        build_site(DB_PATH)
        return {"updated": res, "state": state}
    finally:
        conn.close()


@app.post("/api/transactions/manual")
def api_manual_tx(req: ManualTransactionRequest) -> dict[str, Any]:
    if req.amount_eur <= 0 or not req.title.strip():
        raise HTTPException(status_code=400, detail="Въведете валидно описание и положителна сума.")
    conn = init_db(DB_PATH)
    try:
        tx_id = add_manual_transaction(
            conn,
            tx_date=req.tx_date,
            title=req.title,
            category_group=req.category_group,
            amount_eur=req.amount_eur,
            account_id=req.account_id,
            note=req.note,
        )
        state = load_full_state(conn, month=req.tx_date[:7])
        build_site(DB_PATH)
        return {"transaction_id": tx_id, "state": state}
    finally:
        conn.close()


@app.get("/api/bridge/v1/budget-context")
def api_bridge_v1_budget_context(month: str = Query("2026-12")) -> dict[str, Any]:
    """Designed (not yet merged) read-only interface point for the Blagoslov333 Offers Tracker."""
    conn = init_db(DB_PATH)
    try:
        return export_bridge_v1_context(conn, month=month)
    finally:
        conn.close()


@app.get("/api/export/json")
def api_export_json(month: str = Query("2026-12")) -> dict[str, Any]:
    conn = init_db(DB_PATH)
    try:
        return load_full_state(conn, month=month)
    finally:
        conn.close()


@app.get("/api/export/csv", response_class=PlainTextResponse)
def api_export_csv() -> PlainTextResponse:
    conn = init_db(DB_PATH)
    try:
        csv_text = export_items_csv(conn)
        return PlainTextResponse(
            content=csv_text,
            media_type="text/csv; charset=utf-8",
            headers={"Content-Disposition": 'attachment; filename="blagoslov333_money_items.csv"'},
        )
    finally:
        conn.close()
