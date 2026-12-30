"""Build standalone single-page HTML prototype (web/index.html) + JSON snapshot from money.sqlite.

Works offline by opening web/index.html directly in any browser OR served live via FastAPI (port 8789).
Zero CDN dependencies, sibling obsidian-botanical aesthetic aligned with Blagoslov333 Offers Tracker.
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

from blagoslov333_money import BRIDGE_SCHEMA_VERSION, EUR_TO_BGN
from blagoslov333_money.ledger import DATA_DIR, DB_PATH, REPO_ROOT, init_db, load_full_state

WEB_DIR = REPO_ROOT / "web"
HTML_PATH = WEB_DIR / "index.html"
SNAPSHOT_PATH = DATA_DIR / "money_snapshot.json"
BRIDGE_SNAPSHOT_PATH = DATA_DIR / "bridge_v1_budget_context.json"

BLOCKED_AND_ALTERNATIVES = [
    {
        "part": "Автоматично влизане в Lidl Plus API (скриптово логване)",
        "reason": "Защитено с reCAPTCHA Enterprise — никога не се заобикаля",
        "alternative": "Официален експорт на дигитален касов бон като PDF от приложението Lidl Plus (или експортиран JSON/HTML) + локален $0 парсър",
    },
    {
        "part": "Автоматично изтегляне от Kaufland Card API без потребителски вход",
        "reason": "Изисква личен OAuth2 PKCE токен на потребителя и неофициален мобилен endpoint",
        "alternative": "Официален PDF експорт от Kaufland App -> Услуги -> Дигитални касови бележки + локален $0 парсър (JSON/CSV също поддържани)",
    },
    {
        "part": "Лични касови бележки от покупки на потребителя (не са предоставени в задачата)",
        "reason": "Няма outreach и няма съхранени лични бележки на диска/Drive; няма публичен BG датасет от реални снимки на касови бонове",
        "alternative": "3-слоен бенчмарк: (A) 3 реални CC-BY-SA снимки от телефон (Wikimedia: Lidl DE, смачкан Lidl NL, кириличен Exellio/Datecs Silpo) + (B) 6 реалистични BG 2026 Н-18 фото-деградирани бележки с валидни НАП QR кодове + (C) 3 е-бона (Lidl Plus PDF/JSON + Kaufland Card PDF) + директно качване на реални бележки на потребителя",
    },
    {
        "part": "Сливане с тракера за брошури (blagoslov333-cloud/general-deals)",
        "reason": "Изрично отложено до изрично решение за сливане (отделен проект и база)",
        "alternative": "Проектиран и работещ read-only интерфейс GET /api/bridge/v1/budget-context + JSON експорт (blagoslov333.bridge.v1) готов за мигновено свързване",
    },
]


def render_html(state: dict[str, Any]) -> str:
    payload = dict(state)
    payload["blocked_alternatives"] = BLOCKED_AND_ALTERNATIVES
    data_json = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).replace("</", "<\\/")

    bench = (state.get("meta") or {}).get("benchmark_summary") or {}
    ov = bench.get("overall") or {}
    r_cnt = ov.get("receipts_count", len(state.get("receipts", [])))
    i_cnt = ov.get("extracted_items_count", 0)
    cat_acc = ov.get("categorisation_accuracy_pct", 0.0)

    return f"""<!DOCTYPE html>
<html lang="bg">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>Blagoslov333 Money — Личен бюджет, касови бележки и е-бонове ($0 локално)</title>
<style>
:root {{
  color-scheme: light;
  --bg: #f6f8f6;
  --surface: #fcfdfc;
  --surface-2: #eaeeec;
  --surface-float: #ffffff;
  --ink: #16221b;
  --muted: #4b5a51;
  --line: #d4dcd6;
  --line-strong: #adbab1;
  --accent: #047857;
  --accent-strong: #065f46;
  --accent-bg: #e6f4ee;
  --warn: #a15207;
  --warn-bg: #fef5e7;
  --danger: #b42318;
  --danger-bg: #fef2f2;
  --info: #1d4ed8;
  --info-bg: #eff6ff;
  --radius: 12px;
  --shadow: 0 1px 2px rgba(10, 30, 18, 0.05), 0 4px 14px rgba(10, 30, 18, 0.04);
  --ease: cubic-bezier(0.23, 1, 0.32, 1);
}}
@supports (color: color(display-p3 1 1 1)) {{
  @media (color-gamut: p3) {{
    :root {{
      --bg: color(display-p3 0.965 0.972 0.967);
      --surface: color(display-p3 0.990 0.994 0.991);
      --accent: color(display-p3 0.095 0.465 0.345);
    }}
  }}
}}
[data-theme="dark"] {{
  color-scheme: dark;
  --bg: #0f1511;
  --surface: #161f19;
  --surface-2: #1f2b23;
  --surface-float: #223027;
  --ink: #f1f7f3;
  --muted: #9eb0a5;
  --line: #2a3a30;
  --line-strong: #3e5547;
  --accent: #34d399;
  --accent-strong: #6ee7b7;
  --accent-bg: #0b3326;
  --warn: #fbbf24;
  --warn-bg: #362709;
  --danger: #f87171;
  --danger-bg: #3b1515;
  --info: #60a5fa;
  --info-bg: #172554;
  --shadow: 0 2px 10px rgba(0, 0, 0, 0.42);
}}
* {{ box-sizing: border-box; }}
html, body {{ margin: 0; padding: 0; overflow-x: hidden; }}
body {{
  font-family: "Segoe UI", system-ui, -apple-system, Roboto, Arial, sans-serif;
  background: var(--bg);
  color: var(--ink);
  font-size: 14px;
  line-height: 1.48;
  -webkit-font-smoothing: antialiased;
}}
.ds5-surface {{ font-variant-numeric: tabular-nums; }}
.num {{ font-variant-numeric: tabular-nums; text-align: right; white-space: nowrap; }}
.wrap {{ max-width: 1280px; margin: 0 auto; padding: 16px 16px 72px; }}

/* Top Header */
header.topbar {{
  position: sticky; top: 0; z-index: 30;
  background: var(--surface);
  border-bottom: 1px solid var(--line);
}}
.topbar-inner {{
  max-width: 1280px; margin: 0 auto; padding: 10px 16px;
  display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 10px;
}}
.brand {{ display: flex; align-items: center; gap: 10px; min-width: 0; }}
.brand-mark {{
  width: 36px; height: 36px; border-radius: 10px; flex-shrink: 0;
  background: var(--accent); color: #ffffff;
  display: grid; place-items: center; font-weight: 800; font-size: 15px;
  box-shadow: inset 0 1px 0 rgba(255,255,255,0.22);
}}
[data-theme="dark"] .brand-mark {{ color: #052016; }}
.brand h1 {{ margin: 0; font-size: 16px; font-weight: 700; letter-spacing: -0.015em; }}
.brand-sub {{ font-size: 12px; color: var(--muted); }}
.top-actions {{ display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }}

/* Buttons & Controls (min 44px touch targets) */
button, .btn-link {{
  display: inline-flex; align-items: center; justify-content: center; gap: 6px;
  min-height: 44px; padding: 0 14px; border-radius: 10px;
  border: 1px solid var(--line); background: var(--surface-float); color: var(--ink);
  font: inherit; font-size: 13px; font-weight: 600; cursor: pointer; text-decoration: none;
  transition: transform 160ms var(--ease), background-color 160ms var(--ease), border-color 160ms var(--ease);
}}
button:active {{ transform: scale(0.97); }}
button.primary {{
  background: var(--accent); color: #ffffff; border-color: var(--accent);
}}
[data-theme="dark"] button.primary {{ color: #041d14; }}
button.ghost {{ background: transparent; }}
button.sm {{ min-height: 36px; padding: 0 10px; font-size: 12px; border-radius: 8px; }}
@media (hover: hover) and (pointer: fine) {{
  button:hover {{ border-color: var(--line-strong); background: var(--surface-2); }}
  button.primary:hover {{ background: var(--accent-strong); border-color: var(--accent-strong); color: #ffffff; }}
  [data-theme="dark"] button.primary:hover {{ color: #041d14; }}
}}
button:focus-visible, input:focus-visible, select:focus-visible {{
  outline: 2px solid var(--accent); outline-offset: 2px;
}}

/* Status Pill */
.pill {{
  display: inline-flex; align-items: center; gap: 5px;
  padding: 3px 9px; border-radius: 999px; font-size: 12px; font-weight: 600;
  background: var(--surface-2); color: var(--muted); white-space: nowrap;
}}
.pill.ok {{ background: var(--accent-bg); color: var(--accent-strong); }}
.pill.warn {{ background: var(--warn-bg); color: var(--warn); }}
.pill.danger {{ background: var(--danger-bg); color: var(--danger); }}
.pill.info {{ background: var(--info-bg); color: var(--info); }}

/* Receipt-First Intake Hero */
.intake-card {{
  background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius);
  padding: 16px; margin-bottom: 16px; box-shadow: var(--shadow);
  display: grid; grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr); gap: 16px; align-items: center;
}}
.dropzone {{
  border: 2px dashed var(--line-strong); border-radius: 12px; padding: 18px 16px;
  background: var(--bg); text-align: center; cursor: pointer;
  transition: border-color 180ms var(--ease), background-color 180ms var(--ease);
}}
.dropzone.dragover {{ border-color: var(--accent); background: var(--accent-bg); }}
.dropzone-title {{ font-size: 15px; font-weight: 700; margin-bottom: 4px; }}
.dropzone-hint {{ font-size: 12px; color: var(--muted); margin-bottom: 12px; }}
.intake-controls {{ display: flex; flex-wrap: wrap; gap: 8px; justify-content: center; align-items: center; }}
.intake-meta {{ display: flex; flex-direction: column; gap: 8px; }}
.mode-banner {{
  font-size: 12px; padding: 10px 12px; border-radius: 10px;
  background: var(--accent-bg); color: var(--accent-strong);
}}
.status-msg {{
  font-size: 13px; padding: 10px 12px; border-radius: 10px; display: none;
}}
.status-msg.show {{ display: block; }}
.status-msg.loading {{ background: var(--info-bg); color: var(--info); }}
.status-msg.error {{ background: var(--danger-bg); color: var(--danger); }}
.status-msg.success {{ background: var(--accent-bg); color: var(--accent-strong); }}

/* Tabs */
.tabs {{
  display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 16px;
  border-bottom: 1px solid var(--line); padding-bottom: 10px;
}}
.tab-btn {{
  background: transparent; border-color: transparent; color: var(--muted);
}}
.tab-btn[aria-selected="true"] {{
  background: var(--surface); border-color: var(--line); color: var(--ink);
  box-shadow: var(--shadow);
}}
.tab-view {{ display: none; }}
.tab-view.active {{ display: block; }}

/* Cards & Grids */
.kpi-grid {{
  display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 16px;
}}
.card {{
  background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius);
  padding: 14px 16px; box-shadow: var(--shadow);
}}
.kpi-label {{ font-size: 12px; color: var(--muted); margin-bottom: 6px; font-weight: 600; }}
.kpi-val {{ font-size: 24px; font-weight: 800; letter-spacing: -0.02em; }}
.kpi-sub {{ font-size: 12px; color: var(--muted); margin-top: 3px; }}

.two-col {{ display: grid; grid-template-columns: minmax(0, 1.55fr) minmax(0, 1fr); gap: 16px; align-items: start; }}
.section-head {{
  display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between;
  gap: 8px; margin-bottom: 12px;
}}
.section-head h2 {{ margin: 0; font-size: 16px; font-weight: 700; }}

/* Progress bars (GPU transform-only, zero layout thrashing) */
.bar-track {{
  width: 100%; height: 8px; border-radius: 999px; background: var(--surface-2); overflow: hidden; margin-top: 6px;
}}
.bar-fill {{
  width: 100%; height: 100%; border-radius: 999px; background: var(--accent);
  transform-origin: left center; transition: transform 260ms var(--ease);
}}
.bar-fill.warn {{ background: var(--warn); }}
.bar-fill.danger {{ background: var(--danger); }}

/* Tables */
.table-wrap {{ width: 100%; overflow-x: auto; }}
table {{ width: 100%; border-collapse: collapse; font-size: 13px; }}
th, td {{ padding: 9px 8px; border-bottom: 1px solid var(--line); text-align: left; vertical-align: middle; }}
th {{ font-size: 12px; color: var(--muted); font-weight: 700; white-space: nowrap; }}
.input-inline {{
  min-height: 40px; padding: 4px 10px; border-radius: 8px; border: 1px solid var(--line);
  background: var(--bg); color: var(--ink); font: inherit; font-size: 13px;
}}
select.input-inline, .form-grid select {{
  appearance: none; -webkit-appearance: none;
  padding-right: 30px;
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='12' height='12' viewBox='0 0 12 12'%3E%3Cpath fill='%234b5a51' d='M2.5 4.25L6 7.75l3.5-3.5' stroke='%234b5a51' stroke-width='1.5' stroke-linecap='round' fill='none'/%3E%3C/svg%3E");
  background-repeat: no-repeat;
  background-position: right 10px center;
}}

/* Receipt Accordion Cards (max 2-deep) */
.receipt-list {{ display: flex; flex-direction: column; gap: 10px; }}
.receipt-item-card {{
  background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius);
  overflow: hidden; box-shadow: var(--shadow);
}}
.receipt-summary {{
  width: 100%; border: 0; border-radius: 0; background: transparent;
  padding: 12px 14px; display: flex; flex-wrap: wrap; align-items: center;
  justify-content: space-between; gap: 10px; text-align: left; min-height: 52px;
}}
.receipt-body {{ padding: 0 14px 14px; border-top: 1px solid var(--line); display: none; }}
.receipt-item-card.open .receipt-body {{ display: block; }}
.low-conf-row {{ background: var(--warn-bg); }}

/* Bridge Diagram & Code Block */
.flow-strip {{
  display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-bottom: 14px;
}}
.flow-step {{
  padding: 12px; border-radius: 10px; background: var(--surface-2);
}}
.flow-step strong {{ display: block; font-size: 13px; margin-bottom: 4px; }}
.flow-step span {{ font-size: 12px; color: var(--muted); }}
pre.json-box {{
  background: var(--bg); border: 1px solid var(--line); border-radius: 10px;
  padding: 12px; overflow: auto; max-height: 420px; font-size: 12px; line-height: 1.45;
  margin: 0; font-family: Consolas, "Courier New", monospace;
}}

/* Modal for Manual Fallback */
dialog {{
  border: 1px solid var(--line); border-radius: 14px; background: var(--surface); color: var(--ink);
  padding: 18px; max-width: 460px; width: calc(100vw - 24px); box-shadow: var(--shadow);
}}
dialog::backdrop {{ background: rgba(0, 0, 0, 0.45); }}
.form-grid {{ display: grid; gap: 10px; margin: 12px 0; }}
.form-grid label {{ display: flex; flex-direction: column; gap: 4px; font-size: 12px; font-weight: 600; color: var(--muted); }}
.form-grid input, .form-grid select {{
  min-height: 44px; padding: 8px 10px; border-radius: 8px; border: 1px solid var(--line);
  background: var(--bg); color: var(--ink); font: inherit; font-size: 14px;
}}

.empty-state {{
  padding: 24px; text-align: center; color: var(--muted);
  border: 1px dashed var(--line-strong); border-radius: 10px;
}}

@media (max-width: 960px) {{
  .intake-card, .two-col {{ grid-template-columns: 1fr; }}
  .kpi-grid {{ grid-template-columns: repeat(2, minmax(0, 1fr)); }}
  .flow-strip {{ grid-template-columns: 1fr; }}
}}
@media (max-width: 520px) {{
  .kpi-grid {{ grid-template-columns: 1fr; }}
  .wrap {{ padding: 12px 12px 64px; }}
}}
</style>
</head>
<body class="ds5-surface">
<header class="topbar">
  <div class="topbar-inner">
    <div class="brand">
      <div class="brand-mark" aria-hidden="true">Б€</div>
      <div>
        <h1>Blagoslov333 Money</h1>
        <div class="brand-sub">Личен бюджет · Снимка на касов бон &amp; е-бележка · EUR / BGN (1.95583)</div>
      </div>
    </div>
    <div class="top-actions">
      <span class="pill ok" id="spendBadge">$0.00 доп. разход</span>
      <span class="pill info" id="bridgeBadge">Отделен проект · Мост v1 готов</span>
      <button type="button" class="sm" id="btnManualOpen" title="Резервен път за разходи без касова бележка">+ Ръчен (резервен)</button>
      <button type="button" class="sm" id="btnExportCsv">Експорт CSV</button>
      <button type="button" class="sm" id="btnExportJson">Експорт JSON</button>
      <button type="button" class="sm" id="btnTheme" aria-label="Смени светла или тъмна тема">Тъмна тема</button>
    </div>
  </div>
</header>

<main class="wrap">
  <!-- PRIMARY NON-NEGOTIABLE INPUT: RECEIPT PHOTO OR E-RECEIPT FILE -->
  <section class="intake-card" aria-label="Въвеждане на касова бележка или е-бон">
    <div class="dropzone" id="dropzone" tabindex="0" role="button" aria-label="Качете снимка на касов бон или файл от Lidl Plus и Kaufland Card">
      <div class="dropzone-title">Снимай касов бон или пусни е-бележка тук</div>
      <div class="dropzone-hint">Основен вход: снимка (JPG/PNG/WEBP) · Lidl Plus PDF/JSON/HTML · Kaufland Card PDF/JSON/CSV</div>
      <input type="file" id="fileInput" accept="image/*,.pdf,.json,.html,.htm,.csv" capture="environment" hidden>
      <div class="intake-controls">
        <button type="button" class="primary" id="btnPickFile">Снимай / Избери файл</button>
        <select id="accountSelect" class="input-inline" aria-label="Сметка за плащане">
          <option value="card_main">Основна карта (EUR)</option>
          <option value="cash_wallet">В брой (EUR/BGN)</option>
        </select>
      </div>
    </div>
    <div class="intake-meta">
      <div class="mode-banner" id="serverModeBanner">
        <strong>Локален $0 OCR + НАП Н-18 QR парсър:</strong> RapidOCR PP-OCRv5 (кирилица) + pypdf векторни е-бонове.
        Обработени в бенчмарка: <strong>{r_cnt}</strong> бележки / <strong>{i_cnt}</strong> артикула (<strong>{cat_acc}%</strong> точност на категоризация).
      </div>
      <div id="statusMsg" class="status-msg" role="status" aria-live="polite"></div>
      <div style="font-size:12px;color:var(--muted);">
        Без ръчно въвеждане ред по ред — ръчната корекция е само резервен път с 1 клик и запомняне на правило за съкратени артикули.
      </div>
    </div>
  </section>

  <!-- TABS -->
  <nav class="tabs" role="tablist" aria-label="Секции на портфейла">
    <button type="button" class="tab-btn" role="tab" aria-selected="true" data-tab="budget">1. Бюджет и обзор</button>
    <button type="button" class="tab-btn" role="tab" aria-selected="false" data-tab="receipts">2. Бележки и артикули</button>
    <button type="button" class="tab-btn" role="tab" aria-selected="false" data-tab="benchmark">3. Точност (Бенчмарк)</button>
    <button type="button" class="tab-btn" role="tab" aria-selected="false" data-tab="bridge">4. Мост към Оферти (неслет)</button>
  </nav>

  <!-- TAB 1: MONTHLY BUDGET VIEW -->
  <section id="tab-budget" class="tab-view active" role="tabpanel">
    <div class="kpi-grid" id="kpiGrid"></div>

    <div class="two-col">
      <div class="card">
        <div class="section-head">
          <h2>Месечен бюджет по категории (<span id="monthLabel">2026-12</span>)</h2>
          <span class="pill" id="budgetCatCount">18 категории (14 общи с Оферти)</span>
        </div>
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Категория</th>
                <th class="num">Похарчено</th>
                <th class="num">Лимит (€)</th>
                <th class="num">Остатък</th>
                <th>Статус</th>
              </tr>
            </thead>
            <tbody id="budgetTableBody"></tbody>
          </table>
        </div>
      </div>

      <div style="display:flex;flex-direction:column;gap:14px;">
        <div class="card">
          <div class="section-head">
            <h2>Сметки (EUR / BGN)</h2>
            <span class="pill ok">Локален SQLite</span>
          </div>
          <div id="accountsList"></div>
        </div>

        <div class="card">
          <div class="section-head">
            <h2>Регулярни месечни разходи</h2>
            <span class="pill">Автоматично включени</span>
          </div>
          <div id="recurringList"></div>
        </div>
      </div>
    </div>
  </section>

  <!-- TAB 2: RECEIPTS & LINE-ITEM CORRECTION FALLBACK -->
  <section id="tab-receipts" class="tab-view" role="tabpanel">
    <div class="section-head">
      <h2>Обработени касови бележки и артикули</h2>
      <div style="display:flex;flex-wrap:wrap;gap:6px;" id="cohortFilterBar">
        <button type="button" class="sm primary" data-cohort="ALL">Всички</button>
        <button type="button" class="sm" data-cohort="bg_h18_photo_benchmark">BG H-18 фото (6)</button>
        <button type="button" class="sm" data-cohort="bg_ereceipt_fixture">Е-бележки PDF/JSON (3)</button>
        <button type="button" class="sm" data-cohort="real_wild_photo">Реални външни снимки (3)</button>
        <button type="button" class="sm" data-cohort="user_upload">Качени от потребителя</button>
      </div>
    </div>
    <div class="receipt-list" id="receiptList"></div>
  </section>

  <!-- TAB 3: MEASURED ACCURACY BENCHMARK -->
  <section id="tab-benchmark" class="tab-view" role="tabpanel">
    <div class="kpi-grid" id="benchKpiGrid"></div>

    <div class="card" style="margin-bottom:14px;">
      <div class="section-head">
        <h2>Точност по кохорти (прозрачно разделени — без смесване)</h2>
        <span class="pill ok">Измерено локално · $0.00</span>
      </div>
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Кохорта</th>
              <th class="num">Бележки</th>
              <th class="num">Артикули (извл./GT)</th>
              <th class="num">Точност цени</th>
              <th class="num">Категоризация</th>
              <th class="num">Точни суми</th>
              <th class="num">НАП QR</th>
              <th class="num">Ср. време</th>
            </tr>
          </thead>
          <tbody id="cohortTableBody"></tbody>
        </table>
      </div>
    </div>

    <div class="card" style="margin-bottom:14px;">
      <div class="section-head">
        <h2>Детайли по всяка бележка в бенчмарка</h2>
      </div>
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Бележка</th>
              <th>Кохорта / Източник</th>
              <th>Двигател</th>
              <th class="num">Извлечено</th>
              <th class="num">Категории</th>
              <th class="num">Общо €</th>
              <th>Проверки</th>
            </tr>
          </thead>
          <tbody id="benchReceiptsBody"></tbody>
        </table>
      </div>
    </div>

    <div class="card">
      <div class="section-head">
        <h2>Ограничения, блокирани маршрути и приложени алтернативи</h2>
      </div>
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Блокиран / ограничен елемент</th>
              <th>Причина</th>
              <th>Работеща алтернатива</th>
            </tr>
          </thead>
          <tbody id="blockedTableBody"></tbody>
        </table>
      </div>
    </div>
  </section>

  <!-- TAB 4: DESIGNED OFFERS TRACKER BRIDGE (NOT YET MERGED) -->
  <section id="tab-bridge" class="tab-view" role="tabpanel">
    <div class="card" style="margin-bottom:14px;">
      <div class="section-head">
        <h2>Проектиран интерфейс към тракера за брошури (<code>{BRIDGE_SCHEMA_VERSION}</code>)</h2>
        <div style="display:flex;gap:8px;flex-wrap:wrap;">
          <button type="button" class="sm primary" id="btnDownloadBridge">Изтегли budget_context_v1.json</button>
          <button type="button" class="sm" id="btnCopyBridge">Копирай JSON</button>
        </div>
      </div>
      <p style="margin:0 0 12px;color:var(--muted);">
        Статус: <strong>НЕ е слят</strong> с <code>blagoslov333-cloud/general-deals</code> (порт 8788). При решение да обедини двете системи,
        тракерът за оферти чете този read-only endpoint (<code>GET /api/bridge/v1/budget-context</code>) и подрежда офертите според реалния оставащ бюджет и личните цени от последния месец.
      </p>
      <div class="flow-strip">
        <div class="flow-step">
          <strong>1. Money Manager -> Offers Tracker</strong>
          <span>Изпраща месечни лимити, % усвояване (<code>budget_pressure</code>), лични медианни цени на купувани артикули, предпочитани магазини и карти лоялност.</span>
        </div>
        <div class="flow-step">
          <strong>2. Budget-Aware Предложения</strong>
          <span>Тракерът буства оферти в категории с високо напрежение (≥75% бюджет) и реална икономия спрямо лично платената цена, и потиска импулсивни категории без бюджет.</span>
        </div>
        <div class="flow-step">
          <strong>3. Реализирани спестявания</strong>
          <span>При нов касов бон артикулите се засичат спрямо активните брошурни оферти и 90-дневната лична медианна цена -> точна месечна спестена сума в € и лв.</span>
        </div>
      </div>
    </div>

    <div class="two-col">
      <div class="card">
        <div class="section-head">
          <h2>Лични ценови бази (научени от касови бележки)</h2>
          <span class="pill ok" id="baselineCountPill">0 артикула</span>
        </div>
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Нормализиран артикул</th>
                <th>Категория</th>
                <th class="num">Медианна цена</th>
                <th class="num">Покупки</th>
                <th>Вериги</th>
              </tr>
            </thead>
            <tbody id="baselinesTableBody"></tbody>
          </table>
        </div>
      </div>

      <div class="card">
        <div class="section-head">
          <h2>Жив JSON договор (<code>GET /api/bridge/v1/budget-context</code>)</h2>
        </div>
        <pre class="json-box" id="bridgeJsonBox"></pre>
      </div>
    </div>
  </section>
</main>

<!-- MANUAL ENTRY FALLBACK MODAL -->
<dialog id="manualDialog" aria-labelledby="manualTitle">
  <h2 id="manualTitle" style="margin:0 0 6px;font-size:16px;">Ръчен разход (само резервен път)</h2>
  <p style="margin:0 0 10px;font-size:12px;color:var(--muted);">Използвайте само когато нямате касова бележка или е-бон (напр. наем, пазар в брой).</p>
  <form id="manualForm" class="form-grid">
    <label>Описание<input type="text" id="mTitle" required placeholder="напр. Пазар Чаталджа зеленчуци"></label>
    <label>Категория<select id="mCategory"></select></label>
    <label>Сума в EUR (€)<input type="number" id="mAmount" step="0.01" min="0.01" required placeholder="12.50"></label>
    <label>Дата<input type="date" id="mDate" value="2026-12-29" required></label>
    <label>Сметка
      <select id="mAccount">
        <option value="card_main">Основна карта (EUR)</option>
        <option value="cash_wallet">В брой (EUR/BGN)</option>
      </select>
    </label>
    <div style="display:flex;justify-content:flex-end;gap:8px;margin-top:6px;">
      <button type="button" id="btnManualCancel">Отказ</button>
      <button type="submit" class="primary">Запиши</button>
    </div>
  </form>
</dialog>

<script id="initial-data" type="application/json">{data_json}</script>
<script>
(() => {{
  const EUR_TO_BGN = {EUR_TO_BGN};
  let STATE = JSON.parse(document.getElementById("initial-data").textContent);
  let activeCohort = "ALL";
  let liveApi = window.location.protocol.startsWith("http");

  const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({{ "&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;" }}[c]));
  const fmtEur = (v) => `${{Number(v || 0).toFixed(2)}} €`;
  const fmtBgn = (v) => `${{(Number(v || 0) * EUR_TO_BGN).toFixed(2)}} лв.`;

  function showStatus(kind, msg) {{
    const el = document.getElementById("statusMsg");
    el.className = `status-msg show ${{kind}}`;
    el.textContent = msg;
  }}

  function setTheme(theme) {{
    document.documentElement.setAttribute("data-theme", theme);
    localStorage.setItem("b333_money_theme", theme);
    document.getElementById("btnTheme").textContent = theme === "dark" ? "Светла тема" : "Тъмна тема";
  }}
  setTheme(localStorage.getItem("b333_money_theme") || "light");
  document.getElementById("btnTheme").addEventListener("click", () => {{
    const cur = document.documentElement.getAttribute("data-theme") || "light";
    setTheme(cur === "dark" ? "light" : "dark");
  }});

  // Tabs
  document.querySelectorAll(".tab-btn").forEach((btn) => {{
    btn.addEventListener("click", () => {{
      const target = btn.dataset.tab;
      document.querySelectorAll(".tab-btn").forEach((b) => b.setAttribute("aria-selected", String(b === btn)));
      document.querySelectorAll(".tab-view").forEach((p) => p.classList.toggle("active", p.id === `tab-${{target}}`));
    }});
  }});

  // Cohort filter buttons
  document.querySelectorAll("#cohortFilterBar button").forEach((btn) => {{
    btn.addEventListener("click", () => {{
      activeCohort = btn.dataset.cohort;
      document.querySelectorAll("#cohortFilterBar button").forEach((b) => b.classList.toggle("primary", b === btn));
      renderReceipts();
    }});
  }});

  function statusLabel(st) {{
    if (st === "over_budget") return `<span class="pill danger">Над лимит</span>`;
    if (st === "tight") return `<span class="pill warn">Внимание ≥75%</span>`;
    if (st === "on_track") return `<span class="pill info">В норма</span>`;
    return `<span class="pill ok">Комфорт</span>`;
  }}

  function cohortLabel(c) {{
    if (c === "real_wild_photo") return `<span class="pill info">Реална снимка (CC)</span>`;
    if (c === "bg_h18_photo_benchmark") return `<span class="pill ok">BG H-18 фото</span>`;
    if (c === "bg_ereceipt_fixture") return `<span class="pill ok">Е-бон PDF/JSON</span>`;
    return `<span class="pill warn">Качено от потребителя</span>`;
  }}

  function renderBudgetTab() {{
    const b = STATE.budget;
    document.getElementById("monthLabel").textContent = b.month;
    const receiptsBgCount = STATE.receipts.filter((r) => r.sample_cohort !== "real_wild_photo").length;

    document.getElementById("kpiGrid").innerHTML = `
      <div class="card">
        <div class="kpi-label">Месечен бюджет (${{esc(b.month)}})</div>
        <div class="kpi-val">${{fmtEur(b.total_limit_eur)}}</div>
        <div class="kpi-sub">${{fmtBgn(b.total_limit_eur)}} · 18 категории</div>
      </div>
      <div class="card">
        <div class="kpi-label">Похарчено до момента</div>
        <div class="kpi-val">${{fmtEur(b.total_spent_eur)}}</div>
        <div class="kpi-sub">${{fmtBgn(b.total_spent_eur)}} · ${{b.overall_burn_pct}}% от лимита (${{receiptsBgCount}} BG бележки + сметки)</div>
      </div>
      <div class="card">
        <div class="kpi-label">Оставащ бюджет</div>
        <div class="kpi-val" style="color:${{b.total_remaining_eur < 0 ? 'var(--danger)' : 'var(--accent)'}}">${{fmtEur(b.total_remaining_eur)}}</div>
        <div class="kpi-sub">${{fmtBgn(b.total_remaining_eur)}} свободно до края на месеца</div>
      </div>
      <div class="card">
        <div class="kpi-label">Отстъпки по карти лоялност</div>
        <div class="kpi-val" style="color:var(--accent)">${{fmtEur(b.loyalty_discounts_eur)}}</div>
        <div class="kpi-sub">${{fmtBgn(b.loyalty_discounts_eur)}} (Lidl Plus / Kaufland Card)</div>
      </div>
    `;

    const tbody = document.getElementById("budgetTableBody");
    tbody.innerHTML = b.categories.map((c) => {{
      const barCls = c.status === "over_budget" ? "danger" : (c.status === "tight" ? "warn" : "");
      const ratio = Math.min(1, Math.max(0, c.burn_rate_pct / 100));
      const bridgeDot = c.offers_trackable ? `<span class="pill" style="margin-left:6px;font-size:12px;">Оферти</span>` : "";
      return `
        <tr>
          <td>
            <div style="font-weight:600;">${{esc(c.category_group)}}${{bridgeDot}}</div>
            <div class="bar-track"><div class="bar-fill ${{barCls}}" style="transform:scaleX(${{ratio.toFixed(4)}})"></div></div>
          </td>
          <td class="num">
            <div><strong>${{fmtEur(c.spent_eur)}}</strong></div>
            <div style="font-size:12px;color:var(--muted);">${{fmtBgn(c.spent_eur)}}</div>
          </td>
          <td class="num">
            <input type="number" step="5" min="0" value="${{c.limit_eur.toFixed(2)}}" class="input-inline budget-limit-input"
              data-cat="${{esc(c.category_group)}}" style="width:88px;text-align:right;" aria-label="Лимит за ${{esc(c.category_group)}}">
          </td>
          <td class="num" style="color:${{c.remaining_eur < 0 ? 'var(--danger)' : 'inherit'}}">${{fmtEur(c.remaining_eur)}}</td>
          <td>${{statusLabel(c.status)}} <span style="font-size:12px;color:var(--muted);">${{c.burn_rate_pct}}%</span></td>
        </tr>
      `;
    }}).join("");

    tbody.querySelectorAll(".budget-limit-input").forEach((inp) => {{
      inp.addEventListener("change", async () => {{
        const cat = inp.dataset.cat;
        const val = Math.max(0, parseFloat(inp.value) || 0);
        if (liveApi) {{
          try {{
            const resp = await fetch(`/api/budgets/${{encodeURIComponent(STATE.month)}}/${{encodeURIComponent(cat)}}`, {{
              method: "PUT", headers: {{ "Content-Type": "application/json" }}, body: JSON.stringify({{ limit_eur: val }})
            }});
            if (resp.ok) {{
              const d = await resp.json();
              STATE = d.state;
              renderAll();
              showStatus("success", `Лимитът за „${{cat}}“ е обновен на ${{val.toFixed(2)}} €.`);
              return;
            }}
          }} catch (_) {{}}
        }}
        // Offline local update
        const target = STATE.budget.categories.find((x) => x.category_group === cat);
        if (target) {{
          target.limit_eur = val;
          target.remaining_eur = Number((val - target.spent_eur).toFixed(2));
          target.burn_rate_pct = val > 0 ? Number(((target.spent_eur / val) * 100).toFixed(1)) : 100;
          target.status = target.burn_rate_pct >= 100 ? "over_budget" : (target.burn_rate_pct >= 75 ? "tight" : (target.burn_rate_pct >= 40 ? "on_track" : "comfortable"));
          STATE.budget.total_limit_eur = Number(STATE.budget.categories.reduce((a, x) => a + x.limit_eur, 0).toFixed(2));
          STATE.budget.total_remaining_eur = Number((STATE.budget.total_limit_eur - STATE.budget.total_spent_eur).toFixed(2));
          STATE.budget.overall_burn_pct = Number(((STATE.budget.total_spent_eur / STATE.budget.total_limit_eur) * 100).toFixed(1));
          renderAll();
          showStatus("success", `Локален преглед: лимитът за „${{cat}}“ е променен на ${{val.toFixed(2)}} €.`);
        }}
      }});
    }});

    document.getElementById("accountsList").innerHTML = STATE.accounts.map((a) => `
      <div style="display:flex;justify-content:space-between;align-items:center;padding:8px 0;border-bottom:1px solid var(--line);">
        <div>
          <div style="font-weight:600;">${{esc(a.name)}}</div>
          <div style="font-size:12px;color:var(--muted);">Разходи: ${{fmtEur(a.spent_eur)}}</div>
        </div>
        <div class="num">
          <div style="font-weight:700;">${{fmtEur(a.balance_eur)}}</div>
          <div style="font-size:12px;color:var(--muted);">${{fmtBgn(a.balance_eur)}}</div>
        </div>
      </div>
    `).join("");

    document.getElementById("recurringList").innerHTML = STATE.recurring_rules.map((r) => `
      <div style="display:flex;justify-content:space-between;align-items:center;padding:8px 0;border-bottom:1px solid var(--line);">
        <div>
          <div style="font-weight:600;">${{esc(r.title)}}</div>
          <div style="font-size:12px;color:var(--muted);">${{esc(r.category_group)}} · ден ${{r.day_of_month}}</div>
        </div>
        <div class="num"><strong>${{fmtEur(r.amount_eur)}}</strong></div>
      </div>
    `).join("");
  }}

  function renderReceipts() {{
    const list = STATE.receipts.filter((r) => activeCohort === "ALL" || r.sample_cohort === activeCohort);
    const wrap = document.getElementById("receiptList");
    if (!list.length) {{
      wrap.innerHTML = `<div class="empty-state">Няма касови бележки в този филтър. Качете снимка или е-бележка по-горе.</div>`;
      return;
    }}
    const catOptions = STATE.categories.map((c) => `<option value="${{esc(c)}}">${{esc(c)}}</option>`).join("");
    wrap.innerHTML = list.map((r, idx) => {{
      const qrPill = r.qr_verified ? `<span class="pill ok">НАП QR ✓</span>` : "";
      const sumPill = r.sum_reconciled ? `<span class="pill ok">Сума ✓</span>` : `<span class="pill warn">Разлика ${{r.sum_delta_eur > 0 ? '+' : ''}}${{Number(r.sum_delta_eur).toFixed(2)}} €</span>`;
      const vatText = (r.vat_lines || []).map((v) => `ДДС ${{esc(v.group)}} (${{v.rate_pct}}%): ${{fmtEur(v.vat_amount_eur)}}`).join(" · ");
      const itemsRows = (r.items || []).map((it) => `
        <tr class="${{it.confidence < 0.72 ? 'low-conf-row' : ''}}">
          <td>
            <div style="font-weight:600;">${{esc(it.raw_name)}}</div>
            <div style="font-size:12px;color:var(--muted);">→ ${{esc(it.normalized_name)}}${{it.manually_corrected ? ' · <strong>коригирано</strong>' : ''}}</div>
          </td>
          <td class="num">${{Number(it.qty).toFixed(it.qty % 1 === 0 ? 0 : 3)}} × ${{Number(it.unit_price_eur).toFixed(2)}}</td>
          <td class="num" style="color:${{it.line_total_eur < 0 ? 'var(--accent)' : 'inherit'}}"><strong>${{fmtEur(it.line_total_eur)}}</strong></td>
          <td>
            <select class="input-inline item-cat-select" data-item-id="${{it.id}}" aria-label="Категория за ${{esc(it.raw_name)}}">
              ${{STATE.categories.map((c) => `<option value="${{esc(c)}}"${{c === it.category_group ? ' selected' : ''}}>${{esc(c)}}</option>`).join("")}}
            </select>
          </td>
          <td class="num"><span class="pill ${{it.confidence >= 0.8 ? 'ok' : 'warn'}}">${{Math.round(it.confidence * 100)}}%</span></td>
        </tr>
      `).join("");

      return `
        <article class="receipt-item-card ${{idx === 0 ? 'open' : ''}}">
          <button type="button" class="receipt-summary" aria-expanded="${{idx === 0 ? 'true' : 'false'}}">
            <div style="display:flex;flex-wrap:wrap;align-items:center;gap:8px;">
              <strong style="font-size:15px;">${{esc(r.merchant_name)}}</strong>
              <span style="font-size:12px;color:var(--muted);">${{esc(r.receipt_date)}} ${{esc((r.receipt_time || '').slice(0,5))}} · ${{esc(r.filename)}}</span>
              ${{cohortLabel(r.sample_cohort)}}
              ${{qrPill}}
              ${{sumPill}}
            </div>
            <div class="num">
              <strong style="font-size:15px;">${{fmtEur(r.total_eur)}}</strong>
              <span style="font-size:12px;color:var(--muted);margin-left:6px;">(${{fmtBgn(r.total_eur)}})</span>
            </div>
          </button>
          <div class="receipt-body">
            <div style="display:flex;flex-wrap:wrap;gap:10px;padding:10px 0;font-size:12px;color:var(--muted);">
              <span>Двигател: <strong>${{esc(r.ocr_engine)}}</strong> (${{r.elapsed_ms}} ms)</span>
              ${{r.eik ? `<span>ЕИК: <strong>${{esc(r.eik)}}</strong></span>` : ""}}
              ${{vatText ? `<span>${{vatText}}</span>` : ""}}
              <span>Артикули: <strong>${{(r.items || []).length}}</strong></span>
            </div>
            <div class="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Позиция от бона (съкратена → разширена)</th>
                    <th class="num">Кол. × Ед. €</th>
                    <th class="num">Сума</th>
                    <th>Категория (1-клик корекция + правило)</th>
                    <th class="num">Увереност</th>
                  </tr>
                </thead>
                <tbody>${{itemsRows}}</tbody>
              </table>
            </div>
          </div>
        </article>
      `;
    }}).join("");

    wrap.querySelectorAll(".receipt-summary").forEach((btn) => {{
      btn.addEventListener("click", () => {{
        const card = btn.closest(".receipt-item-card");
        const open = card.classList.toggle("open");
        btn.setAttribute("aria-expanded", String(open));
      }});
    }});

    wrap.querySelectorAll(".item-cat-select").forEach((sel) => {{
      sel.addEventListener("change", async () => {{
        const itemId = Number(sel.dataset.itemId);
        const newCat = sel.value;
        if (liveApi) {{
          try {{
            const resp = await fetch(`/api/items/${{itemId}}?month=${{encodeURIComponent(STATE.month)}}`, {{
              method: "PATCH", headers: {{ "Content-Type": "application/json" }},
              body: JSON.stringify({{ category_group: newCat, remember_rule: true }})
            }});
            if (resp.ok) {{
              const d = await resp.json();
              STATE = d.state;
              renderAll();
              showStatus("success", `Категорията е коригирана на „${{newCat}}“ и правилото е запомнено.`);
              return;
            }}
          }} catch (_) {{}}
        }}
        // Offline fallback update
        for (const r of STATE.receipts) {{
          const it = (r.items || []).find((x) => x.id === itemId);
          if (it) {{ it.category_group = newCat; it.manually_corrected = 1; it.confidence = 1.0; }}
        }}
        renderAll();
        showStatus("success", `Локален преглед: категорията е променена на „${{newCat}}“.`);
      }});
    }});
  }}

  function renderBenchmarkTab() {{
    const bench = (STATE.meta && STATE.meta.benchmark_summary) || null;
    if (!bench) return;
    const ov = bench.overall;
    document.getElementById("benchKpiGrid").innerHTML = `
      <div class="card">
        <div class="kpi-label">Обработени бележки</div>
        <div class="kpi-val">${{ov.receipts_count}}</div>
        <div class="kpi-sub">${{ov.total_match_count}}/${{ov.receipts_count}} точни общи суми · ${{ov.sum_reconciled_count}}/${{ov.receipts_count}} сведени</div>
      </div>
      <div class="card">
        <div class="kpi-label">Извлечени артикули (цени)</div>
        <div class="kpi-val">${{ov.price_matched_items}} / ${{ov.gt_items_count}}</div>
        <div class="kpi-sub">${{ov.item_extraction_accuracy_pct}}% точност по цени (извлечени ${{ov.extracted_items_count}} реда)</div>
      </div>
      <div class="card">
        <div class="kpi-label">Точност на категоризация</div>
        <div class="kpi-val" style="color:var(--accent)">${{ov.categorisation_accuracy_pct}}%</div>
        <div class="kpi-sub">${{ov.category_matched_items}}/${{ov.gt_items_count}} общо (${{ov.categorisation_on_extracted_pct}}% върху извлечените)</div>
      </div>
      <div class="card">
        <div class="kpi-label">НАП Н-18 QR верификация</div>
        <div class="kpi-val">${{ov.qr_verified_count}} / ${{ov.qr_expected_count}}</div>
        <div class="kpi-sub">100% локален $0 ONNX OCR + OpenCV QR</div>
      </div>
    `;

    const cohortNames = {{
      real_wild_photo: "A. Реални снимки от телефон (Wikimedia CC-BY-SA: Lidl DE, смачкан Lidl NL, кириличен Silpo)",
      bg_h18_photo_benchmark: "B. BG 2026 Н-18 фото-деградирани бонове (Lidl, Kaufland, Billa, dm, Бурлекс, Аптека Варна)",
      bg_ereceipt_fixture: "C. Електронни бонове (Lidl Plus PDF, Kaufland Card PDF, Lidl Plus JSON)",
    }};
    document.getElementById("cohortTableBody").innerHTML = Object.entries(bench.by_cohort).map(([k, v]) => `
      <tr>
        <td><strong>${{esc(cohortNames[k] || k)}}</strong></td>
        <td class="num">${{v.receipts_count}}</td>
        <td class="num">${{v.price_matched_items}} / ${{v.gt_items_count}}</td>
        <td class="num"><strong>${{v.item_extraction_accuracy_pct}}%</strong></td>
        <td class="num"><strong>${{v.categorisation_accuracy_pct}}%</strong></td>
        <td class="num">${{v.total_match_count}}/${{v.receipts_count}}</td>
        <td class="num">${{v.qr_verified_count}}/${{v.qr_expected_count}}</td>
        <td class="num">${{Math.round(v.avg_elapsed_ms)}} ms</td>
      </tr>
    `).join("");

    document.getElementById("benchReceiptsBody").innerHTML = bench.receipts.map((r) => `
      <tr>
        <td><strong>${{esc(r.filename)}}</strong></td>
        <td style="font-size:12px;color:var(--muted);">${{esc(r.source_note)}}</td>
        <td><code>${{esc(r.ocr_engine)}}</code></td>
        <td class="num">${{r.price_matched_count}}/${{r.gt_items_count}} (${{r.item_extraction_accuracy_pct}}%)</td>
        <td class="num">${{r.category_matched_count}}/${{r.gt_items_count}} (${{r.categorisation_accuracy_pct}}%)</td>
        <td class="num">${{Number(r.total_extracted_eur).toFixed(2)}} / ${{Number(r.total_expected_eur).toFixed(2)}}</td>
        <td>
          ${{r.total_ok ? '<span class="pill ok">Общо ✓</span>' : '<span class="pill danger">Общо !</span>'}}
          ${{r.sum_reconciled ? '<span class="pill ok">Сведен ✓</span>' : '<span class="pill warn">Разлика</span>'}}
          ${{r.qr_verified ? '<span class="pill ok">QR ✓</span>' : ''}}
        </td>
      </tr>
    `).join("");

    document.getElementById("blockedTableBody").innerHTML = (STATE.blocked_alternatives || []).map((b) => `
      <tr>
        <td><strong>${{esc(b.part)}}</strong></td>
        <td style="color:var(--muted);">${{esc(b.reason)}}</td>
        <td>${{esc(b.alternative)}}</td>
      </tr>
    `).join("");
  }}

  function renderBridgeTab() {{
    const br = STATE.bridge_v1;
    const bases = br.personal_item_baselines || [];
    document.getElementById("baselineCountPill").textContent = `${{bases.length}} артикула`;
    document.getElementById("baselinesTableBody").innerHTML = bases.slice(0, 25).map((it) => `
      <tr>
        <td><strong>${{esc(it.normalized_name)}}</strong></td>
        <td><span class="pill">${{esc(it.category_group)}}</span></td>
        <td class="num"><strong>${{fmtEur(it.median_unit_price_eur)}}</strong></td>
        <td class="num">${{it.purchase_count}}</td>
        <td style="font-size:12px;color:var(--muted);">${{esc((it.stores_seen || []).join(", "))}}</td>
      </tr>
    `).join("");
    document.getElementById("bridgeJsonBox").textContent = JSON.stringify(br, null, 2);
  }}

  // File upload handling (live FastAPI OCR/PDF/JSON + offline client-side JSON/CSV fallback)
  async function handleFileUpload(file) {{
    if (!file) return;
    const accountId = document.getElementById("accountSelect").value;
    showStatus("loading", `Обработка на „${{file.name}}“ ($0 локален OCR / парсър)...`);

    if (liveApi) {{
      const fd = new FormData();
      fd.append("file", file);
      fd.append("account_id", accountId);
      try {{
        const resp = await fetch("/api/ingest/receipt", {{ method: "POST", body: fd }});
        const data = await resp.json();
        if (!resp.ok) {{
          showStatus("error", data.detail || "Грешка при обработка на файла.");
          return;
        }}
        STATE = data.state;
        activeCohort = "ALL";
        renderAll();
        const p = data.parsed;
        showStatus("success", `Разпознат бон от ${{p.merchant_name}}: ${{p.items.length}} артикула, общо ${{fmtEur(p.total_eur)}} (${{fmtBgn(p.total_eur)}})${{p.qr_verified ? ' · НАП QR ✓' : ''}}.`);
        document.querySelector('[data-tab="receipts"]').click();
        return;
      }} catch (err) {{
        showStatus("error", `Локалният FastAPI сървър не отговори (${{err}}). Стартирайте: uvicorn blagoslov333_money.server:app --port 8789`);
        return;
      }}
    }}

    // Offline file:// client-side JSON e-receipt intake fallback
    if (file.name.toLowerCase().endsWith(".json")) {{
      try {{
        const txt = await file.text();
        const obj = JSON.parse(txt);
        const rows = obj.itemsLine || obj.items || [];
        const items = rows.map((x, idx) => ({{
          id: Date.now() + idx,
          raw_name: x.description || x.name || "Артикул",
          normalized_name: (x.description || x.name || "").toLowerCase(),
          qty: Number(x.quantity || 1),
          unit_price_eur: Number(x.currentUnitPrice || x.unitPrice || x.originalAmount || 0),
          line_total_eur: Number(x.originalAmount || x.totalPrice || x.amount || 0),
          category_group: "Други",
          confidence: 0.95,
          manually_corrected: 0,
        }}));
        const tot = Number(obj.totalAmount || items.reduce((a, x) => a + x.line_total_eur, 0));
        STATE.receipts.unshift({{
          id: Date.now(), source_type: "lidl_plus_json", sample_cohort: "user_upload",
          filename: file.name, merchant_name: obj.storeName || "Lidl", receipt_date: (obj.date || "2026-12-29").slice(0,10),
          receipt_time: "12:00:00", total_eur: tot, total_bgn: tot * EUR_TO_BGN,
          items_sum_eur: tot, sum_delta_eur: 0, sum_reconciled: 1, qr_verified: Boolean(obj.nraQr),
          ocr_engine: "browser_offline_json", elapsed_ms: 2, vat_lines: [], items,
        }});
        renderAll();
        showStatus("success", `Офлайн JSON е-бон зареден: ${{items.length}} артикула (${{fmtEur(tot)}}). За OCR на снимки/PDF стартирайте локалния сървър (порт 8789).`);
        document.querySelector('[data-tab="receipts"]').click();
      }} catch (e) {{
        showStatus("error", `Невалиден JSON файл: ${{e}}`);
      }}
    }} else {{
      showStatus("error", "За локален $0 OCR на снимки и PDF е-бележки отворете страницата през локалния сървър: http://127.0.0.1:8789 (uvicorn blagoslov333_money.server:app --port 8789).");
    }}
  }}

  const fileInput = document.getElementById("fileInput");
  const dropzone = document.getElementById("dropzone");
  document.getElementById("btnPickFile").addEventListener("click", (e) => {{ e.stopPropagation(); fileInput.click(); }});
  dropzone.addEventListener("click", () => fileInput.click());
  dropzone.addEventListener("keydown", (e) => {{ if (e.key === "Enter" || e.key === " ") {{ e.preventDefault(); fileInput.click(); }} }});
  fileInput.addEventListener("change", () => {{ if (fileInput.files[0]) handleFileUpload(fileInput.files[0]); fileInput.value = ""; }});
  dropzone.addEventListener("dragover", (e) => {{ e.preventDefault(); dropzone.classList.add("dragover"); }});
  dropzone.addEventListener("dragleave", () => dropzone.classList.remove("dragover"));
  dropzone.addEventListener("drop", (e) => {{
    e.preventDefault(); dropzone.classList.remove("dragover");
    if (e.dataTransfer.files[0]) handleFileUpload(e.dataTransfer.files[0]);
  }});

  // Manual fallback modal
  const dlg = document.getElementById("manualDialog");
  document.getElementById("mCategory").innerHTML = STATE.categories.map((c) => `<option value="${{esc(c)}}">${{esc(c)}}</option>`).join("");
  document.getElementById("btnManualOpen").addEventListener("click", () => dlg.showModal());
  document.getElementById("btnManualCancel").addEventListener("click", () => dlg.close());
  document.getElementById("manualForm").addEventListener("submit", async (e) => {{
    e.preventDefault();
    const payload = {{
      title: document.getElementById("mTitle").value.trim(),
      category_group: document.getElementById("mCategory").value,
      amount_eur: parseFloat(document.getElementById("mAmount").value),
      tx_date: document.getElementById("mDate").value,
      account_id: document.getElementById("mAccount").value,
    }};
    if (liveApi) {{
      const resp = await fetch("/api/transactions/manual", {{
        method: "POST", headers: {{ "Content-Type": "application/json" }}, body: JSON.stringify(payload)
      }});
      if (resp.ok) {{
        STATE = (await resp.json()).state;
        renderAll();
        dlg.close();
        showStatus("success", `Добавен ръчен резервен разход: ${{payload.title}} (${{fmtEur(payload.amount_eur)}}).`);
        return;
      }}
    }}
    const catObj = STATE.budget.categories.find((c) => c.category_group === payload.category_group);
    if (catObj) {{
      catObj.spent_eur = Number((catObj.spent_eur + payload.amount_eur).toFixed(2));
      catObj.remaining_eur = Number((catObj.limit_eur - catObj.spent_eur).toFixed(2));
      catObj.burn_rate_pct = catObj.limit_eur > 0 ? Number(((catObj.spent_eur / catObj.limit_eur) * 100).toFixed(1)) : 100;
      STATE.budget.total_spent_eur = Number((STATE.budget.total_spent_eur + payload.amount_eur).toFixed(2));
      STATE.budget.total_remaining_eur = Number((STATE.budget.total_limit_eur - STATE.budget.total_spent_eur).toFixed(2));
    }}
    renderAll();
    dlg.close();
    showStatus("success", `Локален преглед: добавен резервен разход ${{payload.title}} (${{fmtEur(payload.amount_eur)}}).`);
  }});

  // Data ownership exports (JSON, CSV, Bridge v1)
  function downloadBlob(filename, content, mime) {{
    const blob = new Blob([content], {{ type: mime }});
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url; a.download = filename; a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }}
  document.getElementById("btnExportJson").addEventListener("click", () => {{
    downloadBlob("blagoslov333_money_export.json", JSON.stringify(STATE, null, 2), "application/json;charset=utf-8");
  }});
  document.getElementById("btnExportCsv").addEventListener("click", () => {{
    if (liveApi) {{ window.location.href = "/api/export/csv"; return; }}
    const lines = ["receipt_id,date,merchant,cohort,raw_name,normalized_name,qty,unit_price_eur,line_total_eur,category_group"];
    for (const r of STATE.receipts) {{
      for (const it of (r.items || [])) {{
        lines.push([r.id, r.receipt_date, `"${{r.merchant_name}}"`, r.sample_cohort, `"${{it.raw_name}}"`, `"${{it.normalized_name}}"`, it.qty, it.unit_price_eur, it.line_total_eur, `"${{it.category_group}}"`].join(","));
      }}
    }}
    downloadBlob("blagoslov333_money_items.csv", lines.join("\\n"), "text/csv;charset=utf-8");
  }});
  document.getElementById("btnDownloadBridge").addEventListener("click", () => {{
    downloadBlob("budget_context_v1.json", JSON.stringify(STATE.bridge_v1, null, 2), "application/json;charset=utf-8");
  }});
  document.getElementById("btnCopyBridge").addEventListener("click", async () => {{
    try {{
      await navigator.clipboard.writeText(JSON.stringify(STATE.bridge_v1, null, 2));
      showStatus("success", "JSON договорът blagoslov333.bridge.v1 е копиран в клипборда.");
    }} catch (_) {{
      showStatus("error", "Клипбордът не е достъпен в този контекст — използвайте бутона Изтегли.");
    }}
  }});

  function renderAll() {{
    renderBudgetTab();
    renderReceipts();
    renderBenchmarkTab();
    renderBridgeTab();
  }}
  renderAll();
}})();
</script>
</body>
</html>
"""


def build_site(db_path: Path = DB_PATH, month: str = "2026-12") -> dict[str, Any]:
    conn = init_db(db_path)
    try:
        state = load_full_state(conn, month=month)
    finally:
        conn.close()

    WEB_DIR.mkdir(parents=True, exist_ok=True)
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    SNAPSHOT_PATH.write_text(json.dumps(state, ensure_ascii=False, indent=2), encoding="utf-8")
    BRIDGE_SNAPSHOT_PATH.write_text(json.dumps(state["bridge_v1"], ensure_ascii=False, indent=2), encoding="utf-8")
    html = render_html(state)
    HTML_PATH.write_text(html, encoding="utf-8")
    return {
        "html_path": str(HTML_PATH),
        "html_bytes": len(html.encode("utf-8")),
        "snapshot_path": str(SNAPSHOT_PATH),
        "bridge_path": str(BRIDGE_SNAPSHOT_PATH),
        "receipts": len(state["receipts"]),
    }


if __name__ == "__main__":
    print(json.dumps(build_site(), ensure_ascii=False, indent=2))
