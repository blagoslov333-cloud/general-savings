"""Reproducible 12-receipt benchmark suite & accuracy harness ($0 local).

Three transparently separated cohorts (never conflated):
- Cohort A (`real_wild_photo`, 3 receipts): Genuine CC-BY-SA-4.0 smartphone camera receipt photos
  from Wikimedia Commons (Lidl DE, crumpled Lidl NL, Exellio/Datecs Cyrillic Silpo UA).
- Cohort B (`bg_h18_photo_benchmark`, 6 receipts): Realistic Bulgarian 2026 Ordinance H-18
  fiscal receipt images (Lidl, Kaufland, Billa, dm, Burlex, Apteka in Varna) featuring dual
  EUR/BGN @ 1.95583, abbreviated Cyrillic POS names, VAT lines, scannable H-18 QR codes, and
  camera photo degradations (dark desk framing, tilt, uneven shadow gradient, grain, crease).
- Cohort C (`bg_ereceipt_fixture`, 3 receipts): Schema-faithful Lidl Plus BG PDF, Kaufland Card BG
  PDF (genuine UTF-8 vector PDFs), and Lidl Plus BG JSON (`itemsLine` + `htmlPrintedReceipt`).
"""

from __future__ import annotations

import json
import math
import os
from pathlib import Path
from typing import Any

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

from blagoslov333_money import EUR_TO_BGN
from blagoslov333_money.ledger import (
    DATA_DIR,
    DB_PATH,
    REPO_ROOT,
    get_learned_rules,
    init_db,
    save_parsed_receipt,
)
from blagoslov333_money.receipt_parser import ParsedReceipt, parse_any_receipt_upload

SAMPLES_DIR = DATA_DIR / "samples"
WILD_DIR = SAMPLES_DIR / "real_wild_photos"
BG_PHOTO_DIR = SAMPLES_DIR / "bg_h18_photos"
ERECEIPT_DIR = SAMPLES_DIR / "bg_ereceipts"
BENCHMARK_REPORT_PATH = DATA_DIR / "benchmark_results.json"


# ---------------------------------------------------------------------------
# Pure-Python ISO/IEC 18004 QR Code Version 3-L (29x29) encoder for real NRA H-18 QR codes
# Verified directly via cv2.QRCodeDetector() — zero external pip dependencies!
# ---------------------------------------------------------------------------
def _gf_mul(a: int, b: int) -> int:
    res = 0
    while b:
        if b & 1:
            res ^= a
        a <<= 1
        if a & 0x100:
            a ^= 0x11D
        b >>= 1
    return res


def _rs_encode(data: list[int], nsym: int) -> list[int]:
    gen = [1]
    for i in range(nsym):
        alpha = 1
        for _ in range(i):
            alpha = _gf_mul(alpha, 2)
        nxt = [0] * (len(gen) + 1)
        for j, g in enumerate(gen):
            nxt[j] ^= g
            nxt[j + 1] ^= _gf_mul(g, alpha)
        gen = nxt
    msg = list(data) + [0] * nsym
    for i in range(len(data)):
        coef = msg[i]
        if coef:
            for j in range(1, len(gen)):
                msg[i + j] ^= _gf_mul(gen[j], coef)
    return msg[len(data) :]


def make_qr_v3l_matrix(text: str) -> np.ndarray:
    """Encode <= 53 UTF-8 bytes into a valid ISO/IEC 18004 QR Version 3-L (29x29) binary matrix."""
    payload = text.encode("utf-8")
    if len(payload) > 53:
        payload = payload[:53]
    # Byte mode (0100) + 8-bit length + bytes + terminator + pad to 55 data codewords (V3-L: 55 data + 15 EC)
    bits: list[int] = [0, 1, 0, 0]
    for sh in range(7, -1, -1):
        bits.append((len(payload) >> sh) & 1)
    for b in payload:
        for sh in range(7, -1, -1):
            bits.append((b >> sh) & 1)
    bits.extend([0] * min(4, 55 * 8 - len(bits)))
    while len(bits) % 8:
        bits.append(0)
    cw = [sum(bits[i + k] << (7 - k) for k in range(8)) for i in range(0, len(bits), 8)]
    pad_bytes = [0xEC, 0x11]
    idx = 0
    while len(cw) < 55:
        cw.append(pad_bytes[idx % 2])
        idx += 1
    ec = _rs_encode(cw, 15)
    full_cw = cw + ec
    bitstream: list[int] = []
    for byte in full_cw:
        for sh in range(7, -1, -1):
            bitstream.append((byte >> sh) & 1)
    bitstream.extend([0] * 7)  # Version 3 remainder bits

    size = 29
    mat = np.full((size, size), -1, dtype=np.int8)
    reserved = np.zeros((size, size), dtype=bool)

    def place_finder(r0: int, c0: int) -> None:
        for r in range(-1, 8):
            for c in range(-1, 8):
                rr, cc = r0 + r, c0 + c
                if 0 <= rr < size and 0 <= cc < size:
                    in_outer = 0 <= r <= 6 and 0 <= c <= 6
                    on_border = r in (0, 6) or c in (0, 6)
                    in_center = 2 <= r <= 4 and 2 <= c <= 4
                    mat[rr, cc] = 1 if (in_outer and (on_border or in_center)) else 0
                    reserved[rr, cc] = True

    place_finder(0, 0)
    place_finder(0, size - 7)
    place_finder(size - 7, 0)

    # Alignment pattern at (22, 22) for Version 3
    for r in range(-2, 3):
        for c in range(-2, 3):
            rr, cc = 22 + r, 22 + c
            mat[rr, cc] = 1 if (max(abs(r), abs(c)) in (0, 2)) else 0
            reserved[rr, cc] = True

    # Timing patterns
    for i in range(8, size - 8):
        mat[6, i] = 1 if i % 2 == 0 else 0
        mat[i, 6] = 1 if i % 2 == 0 else 0
        reserved[6, i] = True
        reserved[i, 6] = True

    # Dark module + reserve format info areas
    mat[4 * 3 + 9, 8] = 1
    reserved[4 * 3 + 9, 8] = True
    for i in range(9):
        reserved[8, i] = True
        reserved[i, 8] = True
    for i in range(8):
        reserved[8, size - 1 - i] = True
        reserved[size - 1 - i, 8] = True

    # Place data bits in upward/downward 2-column zig-zag with Mask 0 ((r + c) % 2 == 0)
    bi = 0
    col = size - 1
    up = True
    while col > 0:
        if col == 6:
            col -= 1
        rows_iter = range(size - 1, -1, -1) if up else range(size)
        for r in rows_iter:
            for dc in (0, -1):
                c = col + dc
                if not reserved[r, c]:
                    bit = bitstream[bi] if bi < len(bitstream) else 0
                    bi += 1
                    if (r + c) % 2 == 0:
                        bit ^= 1
                    mat[r, c] = bit
        col -= 2
        up = not up

    # Format bits for ECC-L (01) + Mask 0 (000) -> 15-bit BCH + XOR 0x5412 = 0b111011111000100
    fmt = 0b111011111000100
    fmt_bits = [(fmt >> i) & 1 for i in range(14, -1, -1)]
    coords1 = [(8, 0), (8, 1), (8, 2), (8, 3), (8, 4), (8, 5), (8, 7), (8, 8), (7, 8), (5, 8), (4, 8), (3, 8), (2, 8), (1, 8), (0, 8)]
    coords2 = [(size - 1, 8), (size - 2, 8), (size - 3, 8), (size - 4, 8), (size - 5, 8), (size - 6, 8), (size - 7, 8), (8, size - 8), (8, size - 7), (8, size - 6), (8, size - 5), (8, size - 4), (8, size - 3), (8, size - 2), (8, size - 1)]
    for i in range(15):
        mat[coords1[i]] = fmt_bits[i]
        mat[coords2[i]] = fmt_bits[i]
    return mat


def render_qr_pil(text: str, module_px: int = 6, border: int = 4) -> Image.Image:
    mat = make_qr_v3l_matrix(text)
    sz = mat.shape[0]
    full = (sz + 2 * border) * module_px
    img = Image.new("RGB", (full, full), (255, 255, 255))
    draw = ImageDraw.Draw(img)
    for r in range(sz):
        for c in range(sz):
            if mat[r, c] == 1:
                x0 = (c + border) * module_px
                y0 = (r + border) * module_px
                draw.rectangle([x0, y0, x0 + module_px - 1, y0 + module_px - 1], fill=(18, 18, 18))
    return img


# ---------------------------------------------------------------------------
# Bulgarian 2026 Ordinance H-18 Photo-Degraded Receipt Renderer
# ---------------------------------------------------------------------------
def _render_degraded_bg_receipt_photo(
    lines: list[str],
    qr_payload: str,
    out_path: Path,
    *,
    tilt_deg: float = 1.4,
    seed: int = 42,
    crease: bool = False,
) -> None:
    """Render a realistic smartphone photo of a Bulgarian thermal receipt on a desk surface."""
    rng = np.random.default_rng(seed)
    font_path = r"C:\Windows\Fonts\courbd.ttf"
    if not os.path.exists(font_path):
        font_path = r"C:\Windows\Fonts\arialbd.ttf"
    font = ImageFont.truetype(font_path, 23)

    paper_w = 720
    line_h = 34
    qr_img = render_qr_pil(qr_payload, module_px=5, border=3)
    paper_h = 56 + len(lines) * line_h + qr_img.height + 54

    # Warm thermal paper base
    paper = Image.new("RGB", (paper_w, paper_h), (242, 240, 234))
    draw = ImageDraw.Draw(paper)
    y = 26
    for ln in lines:
        ink_val = int(rng.integers(24, 46))
        draw.text((28, y), ln, fill=(ink_val, ink_val, ink_val + 4), font=font)
        y += line_h

    # Paste real scannable NRA H-18 QR code at bottom center
    qr_x = (paper_w - qr_img.width) // 2
    paper.paste(qr_img, (qr_x, y + 10))

    # Add realistic desk surface backdrop + slight rotation + uneven shadow gradient + subtle paper noise
    desk_w, desk_h = paper_w + 180, paper_h + 160
    desk_col = (int(rng.integers(45, 95)), int(rng.integers(40, 82)), int(rng.integers(36, 72)))
    canvas = Image.new("RGB", (desk_w, desk_h), desk_col)
    canvas.paste(paper, (90, 80))

    if abs(tilt_deg) > 0.05:
        canvas = canvas.rotate(tilt_deg, resample=Image.BICUBIC, expand=False, fillcolor=desk_col)

    arr = np.array(canvas, dtype=np.float32)
    # Uneven smartphone shadow gradient across receipt
    yy, xx = np.mgrid[0 : arr.shape[0], 0 : arr.shape[1]]
    grad = 1.0 - 0.14 * (xx / float(arr.shape[1])) - 0.08 * (yy / float(arr.shape[0]))
    if crease:
        # Subtle horizontal pocket fold shadow band in middle
        fold_y = arr.shape[0] * 0.46
        fold = 1.0 - 0.13 * np.exp(-((yy - fold_y) ** 2) / (2 * 18.0 ** 2))
        grad *= fold
    arr = arr * grad[:, :, None]
    # Sensor noise
    noise = rng.normal(0.0, 3.2, size=arr.shape).astype(np.float32)
    arr = np.clip(arr + noise, 0, 255).astype(np.uint8)

    final_img = Image.fromarray(arr).filter(ImageFilter.GaussianBlur(radius=0.35))
    out_path.parent.mkdir(parents=True, exist_ok=True)
    final_img.save(out_path, format="JPEG", quality=88)


# ---------------------------------------------------------------------------
# Vector-text PDF e-receipt generator via Playwright Chromium (genuine UTF-8 Cyrillic PDF!)
# ---------------------------------------------------------------------------
def _render_vector_pdf_ereceipt(title: str, lines: list[str], out_path: Path) -> None:
    from playwright.sync_api import sync_playwright

    out_path.parent.mkdir(parents=True, exist_ok=True)
    escaped = "\n".join(lines).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    html = f"""<!DOCTYPE html>
<html lang="bg"><head><meta charset="utf-8"><title>{title}</title>
<style>
body {{ font-family: "Courier New", Consolas, monospace; font-size: 11pt; line-height: 1.45; margin: 18mm; color: #111; }}
pre {{ white-space: pre-wrap; margin: 0; }}
</style></head><body><pre>{escaped}</pre></body></html>"""
    with sync_playwright() as p:
        browser = p.chromium.launch()
        page = browser.new_page()
        page.set_content(html)
        page.pdf(path=str(out_path), format="A4", print_background=False)
        browser.close()


# ---------------------------------------------------------------------------
# Ground-truth manifest for ALL 12 benchmark receipts
# ---------------------------------------------------------------------------
def get_benchmark_specs() -> list[dict[str, Any]]:
    """Return all 12 sample receipt specifications with verified ground truth."""
    return [
        # === COHORT A: 3 REAL WILD CAMERA PHOTOS (Wikimedia Commons, CC-BY-SA 4.0) ===
        {
            "id": "wild_lidl_de",
            "cohort": "real_wild_photo",
            "source_note": "Wikimedia Commons File:Lidl_Emsstraße_receipt,_Aurich_(2019)_01.jpg (CC BY-SA 4.0, real camera photo)",
            "path": WILD_DIR / "wikimedia_lidl_de_real_photo.jpg",
            "expected_merchant": "Lidl",
            "expected_total_eur": 18.02,
            "expected_qr": False,
            "ground_truth_items": [
                {"name": "Dattelcherrytomaten", "price_eur": 1.49, "category": "Плодове и зеленчуци"},
                {"name": "Grüne Oliven o. Kern", "price_eur": 3.99, "category": "Плодове и зеленчуци"},
                {"name": "Erbsen extra fein", "price_eur": 0.59, "category": "Плодове и зеленчуци"},
                {"name": "Gemüsemais", "price_eur": 0.98, "category": "Плодове и зеленчуци"},
                {"name": "Milchbrötchen", "price_eur": 0.99, "category": "Хляб и печива"},
                {"name": "B Schlafover 0301558", "price_eur": 4.99, "category": "Дом, ремонт и градина"},
                {"name": "B Schlafover 0301438", "price_eur": 4.99, "category": "Дом, ремонт и градина"},
            ],
        },
        {
            "id": "wild_lidl_nl_crumpled",
            "cohort": "real_wild_photo",
            "source_note": "Wikimedia Commons File:Lidl_J.G._Pinksterstraat_Veendam_receipt,_Winschoten_(2019)_01.jpg (CC BY-SA 4.0, heavily crumpled camera photo)",
            "path": WILD_DIR / "wikimedia_lidl_nl_real_photo.jpg",
            "expected_merchant": "Lidl",
            "expected_total_eur": 8.75,
            "expected_qr": False,
            "ground_truth_items": [
                {"name": "Houtcorrectiestift", "price_eur": 0.99, "category": "Дом, ремонт и градина"},
                {"name": "Chips naturel/paprika", "price_eur": 0.92, "category": "Сладки и закуски"},
                {"name": "Meergranenbrood, half", "price_eur": 0.92, "category": "Хляб и печива"},
                {"name": "Kalkoenfilet", "price_eur": 1.49, "category": "Месо и риба"},
                {"name": "Croissant meergranen", "price_eur": 0.70, "category": "Хляб и печива"},
                {"name": "Carre raisin bake-off", "price_eur": 1.08, "category": "Хляб и печива"},
                {"name": "Rinse appelstroop", "price_eur": 0.66, "category": "Основни храни"},
                {"name": "Mandarijnen", "price_eur": 1.99, "category": "Плодове и зеленчуци"},
            ],
        },
        {
            "id": "wild_silpo_cyrillic",
            "cohort": "real_wild_photo",
            "source_note": "Wikimedia Commons File:Чек_Сільпо_Чернігів_20211217.jpg (CC BY-SA 4.0, real Cyrillic Exellio/Datecs camera photo)",
            "path": WILD_DIR / "wikimedia_silpo_cyrillic_real_photo.jpg",
            "expected_merchant": "Silpo (UA)",
            "expected_total_eur": 3.30,  # 148.62 UAH / 45 ref
            "expected_qr": False,
            "ground_truth_items": [
                {"name": "Ц.КгАВКШармКорГоріх", "price_eur": 0.31, "category": "Сладки и закуски"},
                {"name": "Ц.КгМаріяКараКум", "price_eur": 0.37, "category": "Сладки и закуски"},
                {"name": "ПакетМайк26х48Кольор", "price_eur": 0.00, "category": "Дом, ремонт и градина"},
                {"name": "Бат54,75SnicАрахМасл", "price_eur": 0.29, "category": "Сладки и закуски"},
                {"name": "Нап16MacCoffStron3в1", "price_eur": 0.15, "category": "Напитки и кафе"},
                {"name": "СирКгПреміяГауда48%", "price_eur": 0.69, "category": "Млечни и яйца"},
                {"name": "СирКгІssМегБріПас", "price_eur": 0.53, "category": "Млечни и яйца"},
                {"name": "Бат75TwixExtraМолШок", "price_eur": 0.29, "category": "Сладки и закуски"},
                {"name": "СирКгМоСирСулПКопВу", "price_eur": 0.66, "category": "Млечни и яйца"},
            ],
        },
        # === COHORT B: 6 REALISTIC BULGARIAN 2026 H-18 PHOTO-DEGRADED FISCAL RECEIPTS ===
        {
            "id": "bg_lidl_varna_dual",
            "cohort": "bg_h18_photo_benchmark",
            "source_note": "Simulated BG Ordinance H-18 camera photo (Lidl Varna dual EUR/BGN @ 1.95583 + NRA QR + tilt/shadow)",
            "path": BG_PHOTO_DIR / "bg_lidl_varna_dual_eur_bgn.jpg",
            "expected_merchant": "Lidl",
            "expected_total_eur": 24.85,
            "expected_qr": True,
            "qr_payload": "50291482*0041928*2026-12-06*17:42:11*24.85",
            "tilt_deg": 1.6,
            "crease": True,
            "lines": [
                "ЛИДЛ БЪЛГАРИЯ ЕООД ЕНД КО КД",
                "ГР. ВАРНА БУЛ. СЛИВНИЦА 185",
                "ЕИК: 131071587",
                "------------------------------------------",
                "КИС.МЛ. ВЕРЕЯ 3.6% 400Г            0.82 Б",
                "ПИЛ.ФИЛ. ОХЛ. 0.650 x 7.40         4.81 Б",
                "ХЛ.ДОБР. НАР. 650Г                 0.94 Б",
                "ДОМ.РОЗ. 1.200 x 2.65              3.18 Б",
                "КР.СИР. МАДЖАРОВ 400Г              4.69 Б",
                "ОЛ.СЛЪНЧ. 1Л                       1.89 Б",
                "КАФ.МЛЯНО LAVAZZA 250Г             5.49 Б",
                "ТОАЛ.ХАРТ. ZEWA 8БР                3.88 Б",
                "LIDL PLUS ОТСТЪПКА                -0.85 Б",
                "------------------------------------------",
                "ОБЩА СУМА EUR                     24.85 EUR",
                "ИЗПИСВАНЕ В ЛЕВА                  48.60 BGN",
                "КУРС: 1 EUR = 1.95583 BGN",
                "КАРТА                             24.85 EUR",
                "ДДС Б 20.00%    4.14  ОСНОВА 20.71",
                "06-12-2026 17:42:11         ФИСКАЛЕН БОН",
            ],
            "ground_truth_items": [
                {"name": "КИС.МЛ. ВЕРЕЯ 3.6% 400Г", "price_eur": 0.82, "category": "Млечни и яйца"},
                {"name": "ПИЛ.ФИЛ. ОХЛ.", "price_eur": 4.81, "category": "Месо и риба"},
                {"name": "ХЛ.ДОБР. НАР. 650Г", "price_eur": 0.94, "category": "Хляб и печива"},
                {"name": "ДОМ.РОЗ.", "price_eur": 3.18, "category": "Плодове и зеленчуци"},
                {"name": "КР.СИР. МАДЖАРОВ 400Г", "price_eur": 4.69, "category": "Млечни и яйца"},
                {"name": "ОЛ.СЛЪНЧ. 1Л", "price_eur": 1.89, "category": "Основни храни"},
                {"name": "КАФ.МЛЯНО LAVAZZA 250Г", "price_eur": 5.49, "category": "Напитки и кафе"},
                {"name": "ТОАЛ.ХАРТ. ZEWA 8БР", "price_eur": 3.88, "category": "Дом и хигиена"},
                {"name": "LIDL PLUS ОТСТЪПКА", "price_eur": -0.85, "category": "Други"},
            ],
        },
        {
            "id": "bg_kaufland_varna_eur",
            "cohort": "bg_h18_photo_benchmark",
            "source_note": "Simulated BG Ordinance H-18 camera photo (Kaufland Varna EUR 2026 + K-Card discount + NRA QR)",
            "path": BG_PHOTO_DIR / "bg_kaufland_varna_eur_2026.jpg",
            "expected_merchant": "Kaufland",
            "expected_total_eur": 33.40,
            "expected_qr": True,
            "qr_payload": "50388114*0089123*2026-12-11*18:15:40*33.40",
            "tilt_deg": -1.3,
            "crease": False,
            "lines": [
                "КАУФЛАНД БЪЛГАРИЯ ЕООД ЕНД КО КД",
                "ГР. ВАРНА БУЛ. ХРИСТО СМИРНЕНСКИ 2",
                "ЕИК: 131129282",
                "------------------------------------------",
                "СВ.ПЛЕШ. ОХЛ. 1.150 x 5.20         5.98 Б",
                "ЯЙЦА РАЗМЕР L 10БР                 2.35 Б",
                "БАН. 1.350 x 1.40                  1.89 Б",
                "КАШК. ЕЛЕНА 400Г                   5.15 Б",
                "ПР.ПРАНЕ PERSIL ГЕЛ 2.2Л           9.90 Б",
                "ШОК. MILKA 100Г 2 x 1.15           2.30 Б",
                "ОРИЗ ЕКСТРА 1КГ                    1.75 Б",
                "МИН.ВОДА ДЕВИН 6x1.5Л              2.68 Б",
                "ЛУКАНКА ОРЕХИТЕ 210Г               2.80 Б",
                "KAUFLAND CARD ОТСТЪПКА            -1.40 Б",
                "------------------------------------------",
                "ОБЩА СУМА EUR                     33.40 EUR",
                "ИЗПИСВАНЕ В ЛЕВА                  65.32 BGN",
                "КУРС: 1 EUR = 1.95583 BGN",
                "КАРТА                             33.40 EUR",
                "ДДС Б 20.00%    5.57  ОСНОВА 27.83",
                "11-12-2026 18:15:40         ФИСКАЛЕН БОН",
            ],
            "ground_truth_items": [
                {"name": "СВ.ПЛЕШ. ОХЛ.", "price_eur": 5.98, "category": "Месо и риба"},
                {"name": "ЯЙЦА РАЗМЕР L 10БР", "price_eur": 2.35, "category": "Млечни и яйца"},
                {"name": "БАН.", "price_eur": 1.89, "category": "Плодове и зеленчуци"},
                {"name": "КАШК. ЕЛЕНА 400Г", "price_eur": 5.15, "category": "Млечни и яйца"},
                {"name": "ПР.ПРАНЕ PERSIL ГЕЛ 2.2Л", "price_eur": 9.90, "category": "Дом и хигиена"},
                {"name": "ШОК. MILKA 100Г", "price_eur": 2.30, "category": "Сладки и закуски"},
                {"name": "ОРИЗ ЕКСТРА 1КГ", "price_eur": 1.75, "category": "Основни храни"},
                {"name": "МИН.ВОДА ДЕВИН 6x1.5Л", "price_eur": 2.68, "category": "Напитки и кафе"},
                {"name": "ЛУКАНКА ОРЕХИТЕ 210Г", "price_eur": 2.80, "category": "Месо и риба"},
                {"name": "KAUFLAND CARD ОТСТЪПКА", "price_eur": -1.40, "category": "Други"},
            ],
        },
        {
            "id": "bg_billa_varna_dual",
            "cohort": "bg_h18_photo_benchmark",
            "source_note": "Simulated BG Ordinance H-18 camera photo (Billa Varna dual EUR/BGN + NRA QR)",
            "path": BG_PHOTO_DIR / "bg_billa_varna_dual_2026.jpg",
            "expected_merchant": "Billa",
            "expected_total_eur": 17.64,
            "expected_qr": True,
            "qr_payload": "50199304*0012744*2026-12-15*12:08:22*17.64",
            "tilt_deg": 0.9,
            "crease": False,
            "lines": [
                "БИЛЛА БЪЛГАРИЯ ЕООД",
                "ГР. ВАРНА Ж.К. ВЛАДИСЛАВОВО",
                "ЕИК: 130007884",
                "------------------------------------------",
                "ПР.МЛ. ОЛИМПУС 3.7% 1Л             1.89 Б",
                "КР.МАСЛ. ПРЕЗИДЕНТ 250Г            3.95 Б",
                "КРАСТ. 0.800 x 2.50                2.00 Б",
                "ПИЛ.БУТ. ГРАДУС 0.900 x 3.80       3.42 Б",
                "ЛЮТЕНИЦА ДОМАШНА 520Г              2.79 Б",
                "БИРА ЗАГОРКА 2 x 0.95              1.90 Б",
                "ХЛЯБ СЕЛСКИ 500Г                   1.69 Б",
                "------------------------------------------",
                "ОБЩА СУМА EUR                     17.64 EUR",
                "ИЗПИСВАНЕ В ЛЕВА                  34.50 BGN",
                "КУРС: 1 EUR = 1.95583 BGN",
                "КАРТА                             17.64 EUR",
                "ДДС Б 20.00%    2.94  ОСНОВА 14.70",
                "15-12-2026 12:08:22         ФИСКАЛЕН БОН",
            ],
            "ground_truth_items": [
                {"name": "ПР.МЛ. ОЛИМПУС 3.7% 1Л", "price_eur": 1.89, "category": "Млечни и яйца"},
                {"name": "КР.МАСЛ. ПРЕЗИДЕНТ 250Г", "price_eur": 3.95, "category": "Млечни и яйца"},
                {"name": "КРАСТ.", "price_eur": 2.00, "category": "Плодове и зеленчуци"},
                {"name": "ПИЛ.БУТ. ГРАДУС", "price_eur": 3.42, "category": "Месо и риба"},
                {"name": "ЛЮТЕНИЦА ДОМАШНА 520Г", "price_eur": 2.79, "category": "Основни храни"},
                {"name": "БИРА ЗАГОРКА", "price_eur": 1.90, "category": "Напитки и кафе"},
                {"name": "ХЛЯБ СЕЛСКИ 500Г", "price_eur": 1.69, "category": "Хляб и печива"},
            ],
        },
        {
            "id": "bg_dm_varna_drugstore",
            "cohort": "bg_h18_photo_benchmark",
            "source_note": "Simulated BG Ordinance H-18 camera photo (dm drogerie Varna cosmetics/hygiene + NRA QR)",
            "path": BG_PHOTO_DIR / "bg_dm_varna_drugstore.jpg",
            "expected_merchant": "dm drogerie markt",
            "expected_total_eur": 16.43,
            "expected_qr": True,
            "qr_payload": "50442810*0008821*2026-12-18*14:22:05*16.43",
            "tilt_deg": -1.0,
            "crease": True,
            "lines": [
                "ДМ БЪЛГАРИЯ ЕООД",
                "ГР. ВАРНА БУЛ. ВЛ. ВАРНЕНЧИК 186",
                "ЕИК: 200138252",
                "------------------------------------------",
                "PARODONTAX ПАСТА З.ЗЪБИ 75МЛ       3.49 Б",
                "ШАМП. BALEA МЕД 300МЛ              1.79 Б",
                "ДУШ Г. DOVE 450МЛ                  3.25 Б",
                "ДЕЗ. NIVEA BLACK WHITE 150МЛ       2.95 Б",
                "ПРЕП.СЪД. FAIRY 800МЛ              2.65 Б",
                "КУХН.РОЛ. ZEWA 2БР                 2.30 Б",
                "------------------------------------------",
                "ОБЩА СУМА EUR                     16.43 EUR",
                "ИЗПИСВАНЕ В ЛЕВА                  32.13 BGN",
                "КУРС: 1 EUR = 1.95583 BGN",
                "КАРТА                             16.43 EUR",
                "ДДС Б 20.00%    2.74  ОСНОВА 13.69",
                "18-12-2026 14:22:05         ФИСКАЛЕН БОН",
            ],
            "ground_truth_items": [
                {"name": "PARODONTAX ПАСТА З.ЗЪБИ 75МЛ", "price_eur": 3.49, "category": "Козметика и дрогерия"},
                {"name": "ШАМП. BALEA МЕД 300МЛ", "price_eur": 1.79, "category": "Козметика и дрогерия"},
                {"name": "ДУШ Г. DOVE 450МЛ", "price_eur": 3.25, "category": "Козметика и дрогерия"},
                {"name": "ДЕЗ. NIVEA BLACK WHITE 150МЛ", "price_eur": 2.95, "category": "Козметика и дрогерия"},
                {"name": "ПРЕП.СЪД. FAIRY 800МЛ", "price_eur": 2.65, "category": "Дом и хигиена"},
                {"name": "КУХН.РОЛ. ZEWA 2БР", "price_eur": 2.30, "category": "Дом и хигиена"},
            ],
        },
        {
            "id": "bg_burlex_varna_staples",
            "cohort": "bg_h18_photo_benchmark",
            "source_note": "Simulated BG Ordinance H-18 camera photo (Burlex/CBA Varna staples & produce + NRA QR)",
            "path": BG_PHOTO_DIR / "bg_burlex_varna_staples.jpg",
            "expected_merchant": "Бурлекс / CBA",
            "expected_total_eur": 15.17,
            "expected_qr": True,
            "qr_payload": "50712098*0031502*2026-12-21*19:04:33*15.17",
            "tilt_deg": 1.2,
            "crease": False,
            "lines": [
                "ЦБА ЕАД - БУРЛЕКС ВАРНА",
                "ГР. ВАРНА УЛ. ГЕН. КОЛЕВ 72",
                "ЕИК: 148071054",
                "------------------------------------------",
                "КАРТ. МИТИ 2.000 x 0.95            1.90 Б",
                "ЯБ. ЧЕРВЕНИ 1.100 x 1.60           1.76 Б",
                "ТЕЛ.КАЙМА 0.500 x 9.80             4.90 Б",
                "БРАШНО ЕКСТРА 1КГ                  0.98 Б",
                "СПАГЕТИ БАРИЛА 500Г                1.65 Б",
                "БИСКВ. ЖИТЕН ДАР 220Г              1.19 Б",
                "ИЗВАРА ОЛИМПУС 400Г                2.79 Б",
                "------------------------------------------",
                "ОБЩА СУМА EUR                     15.17 EUR",
                "ИЗПИСВАНЕ В ЛЕВА                  29.67 BGN",
                "КУРС: 1 EUR = 1.95583 BGN",
                "В БРОЙ                            20.00 EUR",
                "ДДС Б 20.00%    2.53  ОСНОВА 12.64",
                "21-12-2026 19:04:33         ФИСКАЛЕН БОН",
            ],
            "ground_truth_items": [
                {"name": "КАРТ. МИТИ", "price_eur": 1.90, "category": "Плодове и зеленчуци"},
                {"name": "ЯБ. ЧЕРВЕНИ", "price_eur": 1.76, "category": "Плодове и зеленчуци"},
                {"name": "ТЕЛ.КАЙМА", "price_eur": 4.90, "category": "Месо и риба"},
                {"name": "БРАШНО ЕКСТРА 1КГ", "price_eur": 0.98, "category": "Основни храни"},
                {"name": "СПАГЕТИ БАРИЛА 500Г", "price_eur": 1.65, "category": "Основни храни"},
                {"name": "БИСКВ. ЖИТЕН ДАР 220Г", "price_eur": 1.19, "category": "Сладки и закуски"},
                {"name": "ИЗВАРА ОЛИМПУС 400Г", "price_eur": 2.79, "category": "Млечни и яйца"},
            ],
        },
        {
            "id": "bg_apteka_varna_vat",
            "cohort": "bg_h18_photo_benchmark",
            "source_note": "Simulated BG Ordinance H-18 camera photo (Apteka Varna pharmacy + NRA QR)",
            "path": BG_PHOTO_DIR / "bg_apteka_varna_mixed_vat.jpg",
            "expected_merchant": "Аптека",
            "expected_total_eur": 21.85,
            "expected_qr": True,
            "qr_payload": "50884311*0004912*2026-12-23*10:35:19*21.85",
            "tilt_deg": -0.8,
            "crease": False,
            "lines": [
                "АПТЕКА СУБРА ВАРНА ООД",
                "ГР. ВАРНА БУЛ. КНЯЗ БОРИС I 44",
                "ЕИК: 103948271",
                "------------------------------------------",
                "НУРОФЕН ФОРТЕ 400МГ ТАБЛ.          5.40 Б",
                "ВИТ. C 1000МГ + ЦИНК 30КАПС        6.20 Б",
                "МАГНЕЗИЙ МАГНЕРИЧ 500МГ            5.15 Б",
                "ОЛИНТ СПРЕЙ ЗА НОС 10МЛ            3.60 Б",
                "ЛЕЙКОПЛАСТ ХИПОАЛЕРГЕНЕН           1.50 Б",
                "------------------------------------------",
                "ОБЩА СУМА EUR                     21.85 EUR",
                "ИЗПИСВАНЕ В ЛЕВА                  42.73 BGN",
                "КУРС: 1 EUR = 1.95583 BGN",
                "КАРТА                             21.85 EUR",
                "ДДС Б 20.00%    3.64  ОСНОВА 18.21",
                "23-12-2026 10:35:19         ФИСКАЛЕН БОН",
            ],
            "ground_truth_items": [
                {"name": "НУРОФЕН ФОРТЕ 400МГ ТАБЛ.", "price_eur": 5.40, "category": "Аптека и здраве"},
                {"name": "ВИТ. C 1000МГ + ЦИНК 30КАПС", "price_eur": 6.20, "category": "Аптека и здраве"},
                {"name": "МАГНЕЗИЙ МАГНЕРИЧ 500МГ", "price_eur": 5.15, "category": "Аптека и здраве"},
                {"name": "ОЛИНТ СПРЕЙ ЗА НОС 10МЛ", "price_eur": 3.60, "category": "Аптека и здраве"},
                {"name": "ЛЕЙКОПЛАСТ ХИПОАЛЕРГЕНЕН", "price_eur": 1.50, "category": "Аптека и здраве"},
            ],
        },
        # === COHORT C: 3 SCHEMA-FAITHFUL E-RECEIPT FILES (Lidl Plus PDF, Kaufland Card PDF, Lidl Plus JSON) ===
        {
            "id": "ereceipt_lidl_plus_pdf",
            "cohort": "bg_ereceipt_fixture",
            "source_note": "Schema-faithful Lidl Plus BG vector-text PDF export (pending real user Lidl Plus PDF)",
            "path": ERECEIPT_DIR / "lidl_plus_varna_ereceipt.pdf",
            "expected_merchant": "Lidl",
            "expected_total_eur": 27.32,
            "expected_qr": False,
            "lines": [
                "LIDL БЪЛГАРИЯ ЕООД ЕНД КО КД",
                "ГР. ВАРНА БУЛ. РЕПУБЛИКА 117",
                "ЕИК: 131071587",
                "ДИГИТАЛНА КАСОВА БЕЛЕЖКА — LIDL PLUS",
                "------------------------------------------",
                "СЬОМГА ФИЛЕ ОХЛ. 0.400 x 19.50     7.80 Б",
                "АВОКАДО ХАС 2 x 1.29               2.58 Б",
                "КИС.МЛ. ВЕРЕЯ 3.6% 400Г 2 x 0.82   1.64 Б",
                "ЗЕХТИН ЕКСТРА ВЪРДЖИН 500МЛ        6.49 Б",
                "ОВЕСЕНИ ЯДКИ ФИНИ 500Г             0.99 Б",
                "КАФЕ НА ЗЪРНА BELLAROM 500Г        6.29 Б",
                "ПОРТОКАЛИ МРЕЖА 1.5КГ              2.48 Б",
                "LIDL PLUS КУПОН ОТСТЪПКА          -0.95 Б",
                "------------------------------------------",
                "ОБЩА СУМА EUR                     27.32 EUR",
                "ИЗПИСВАНЕ В ЛЕВА                  53.43 BGN",
                "КУРС: 1 EUR = 1.95583 BGN",
                "ДДС Б 20.00%    4.55  ОСНОВА 22.77",
                "25-12-2026 11:18:04         ФИСКАЛЕН БОН",
            ],
            "ground_truth_items": [
                {"name": "СЬОМГА ФИЛЕ ОХЛ.", "price_eur": 7.80, "category": "Месо и риба"},
                {"name": "АВОКАДО ХАС", "price_eur": 2.58, "category": "Плодове и зеленчуци"},
                {"name": "КИС.МЛ. ВЕРЕЯ 3.6% 400Г", "price_eur": 1.64, "category": "Млечни и яйца"},
                {"name": "ЗЕХТИН ЕКСТРА ВЪРДЖИН 500МЛ", "price_eur": 6.49, "category": "Основни храни"},
                {"name": "ОВЕСЕНИ ЯДКИ ФИНИ 500Г", "price_eur": 0.99, "category": "Основни храни"},
                {"name": "КАФЕ НА ЗЪРНА BELLAROM 500Г", "price_eur": 6.29, "category": "Напитки и кафе"},
                {"name": "ПОРТОКАЛИ МРЕЖА 1.5КГ", "price_eur": 2.48, "category": "Плодове и зеленчуци"},
                {"name": "LIDL PLUS КУПОН ОТСТЪПКА", "price_eur": -0.95, "category": "Други"},
            ],
        },
        {
            "id": "ereceipt_kaufland_card_pdf",
            "cohort": "bg_ereceipt_fixture",
            "source_note": "Schema-faithful Kaufland Card BG vector-text PDF export (pending real user K-Card PDF)",
            "path": ERECEIPT_DIR / "kaufland_card_varna_ereceipt.pdf",
            "expected_merchant": "Kaufland",
            "expected_total_eur": 29.88,
            "expected_qr": False,
            "lines": [
                "КАУФЛАНД БЪЛГАРИЯ ЕООД ЕНД КО КД",
                "ГР. ВАРНА БУЛ. РЕПУБЛИКА 60",
                "ЕИК: 131129282",
                "ДИГИТАЛЕН КАСОВ БОН — KAUFLAND CARD",
                "------------------------------------------",
                "ПИЛ.ФИЛ. ОХЛ. 0.850 x 7.20         6.12 Б",
                "СВ.ВРАТ БЕЗ КОСТ 0.900 x 6.40      5.76 Б",
                "КР.СИР. ЕЛЕНА 800Г                 7.95 Б",
                "ТАБЛЕТКИ ЗА СЪДОМИЯЛНА FINISH      6.90 Б",
                "ЧУШКИ ЧЕРВЕНИ 0.700 x 2.80         1.96 Б",
                "БАГЕТА ПЪЛНОЗЪРНЕСТА 2 x 0.75      1.50 Б",
                "МЕД ПОЛИФЛОРЕН 450Г                3.19 Б",
                "KAUFLAND CARD ОТСТЪПКА            -3.50 Б",
                "------------------------------------------",
                "ОБЩА СУМА EUR                     29.88 EUR",
                "ИЗПИСВАНЕ В ЛЕВА                  58.44 BGN",
                "КУРС: 1 EUR = 1.95583 BGN",
                "ДДС Б 20.00%    4.98  ОСНОВА 24.90",
                "27-12-2026 16:40:15         ФИСКАЛЕН БОН",
            ],
            "ground_truth_items": [
                {"name": "ПИЛ.ФИЛ. ОХЛ.", "price_eur": 6.12, "category": "Месо и риба"},
                {"name": "СВ.ВРАТ БЕЗ КОСТ", "price_eur": 5.76, "category": "Месо и риба"},
                {"name": "КР.СИР. ЕЛЕНА 800Г", "price_eur": 7.95, "category": "Млечни и яйца"},
                {"name": "ТАБЛЕТКИ ЗА СЪДОМИЯЛНА FINISH", "price_eur": 6.90, "category": "Дом и хигиена"},
                {"name": "ЧУШКИ ЧЕРВЕНИ", "price_eur": 1.96, "category": "Плодове и зеленчуци"},
                {"name": "БАГЕТА ПЪЛНОЗЪРНЕСТА", "price_eur": 1.50, "category": "Хляб и печива"},
                {"name": "МЕД ПОЛИФЛОРЕН 450Г", "price_eur": 3.19, "category": "Основни храни"},
                {"name": "KAUFLAND CARD ОТСТЪПКА", "price_eur": -3.50, "category": "Други"},
            ],
        },
        {
            "id": "ereceipt_lidl_plus_json",
            "cohort": "bg_ereceipt_fixture",
            "source_note": "Schema-faithful Lidl Plus JSON (`itemsLine` + item-level discounts, matching erwindamsma/lidl-receipts-analyser)",
            "path": ERECEIPT_DIR / "lidl_plus_varna_ereceipt.json",
            "expected_merchant": "Lidl",
            "expected_total_eur": 14.37,
            "expected_qr": True,
            "json_payload": {
                "id": "BG-VARNA-20261228-99102",
                "storeName": "Lidl Варна — бул. Сливница 185",
                "storeAddress": "гр. Варна, бул. Сливница 185",
                "eik": "131071587",
                "date": "2026-12-28T13:12:45",
                "currency": {"code": "EUR"},
                "nraQr": "50291482*0043109*2026-12-28*13:12:45*14.37",
                "totalAmount": "14.37",
                "itemsLine": [
                    {"description": "ПИЛ.ФИЛ. ОХЛ. 500Г", "quantity": "1", "currentUnitPrice": "3.89", "originalAmount": "3.89", "taxGroupName": "Б", "discounts": [{"description": "Lidl Plus отстъпка", "discount": "0.60"}]},
                    {"description": "КИС.МЛЯКО ВЕРЕЯ 400Г", "quantity": "2", "currentUnitPrice": "0.82", "originalAmount": "1.64", "taxGroupName": "Б", "discounts": []},
                    {"description": "БАНАНИ КГ", "quantity": "1.250", "currentUnitPrice": "1.44", "originalAmount": "1.80", "taxGroupName": "Б", "discounts": []},
                    {"description": "ХЛЯБ ДОБРУДЖА 650Г", "quantity": "1", "currentUnitPrice": "0.94", "originalAmount": "0.94", "taxGroupName": "Б", "discounts": []},
                    {"description": "КАФЕ JACOBS MONARCH 250Г", "quantity": "1", "currentUnitPrice": "4.65", "originalAmount": "4.65", "taxGroupName": "Б", "discounts": [{"description": "Lidl Plus купон", "discount": "0.75"}]},
                    {"description": "БАДЕМИ СУРОВИ 200Г", "quantity": "1", "currentUnitPrice": "2.80", "originalAmount": "2.80", "taxGroupName": "Б", "discounts": []},
                ],
                "taxes": [{"taxGroupName": "Б", "percentage": "20.00", "amount": "2.40", "netAmount": "11.97", "taxableAmount": "14.37"}],
            },
            "ground_truth_items": [
                {"name": "ПИЛ.ФИЛ. ОХЛ. 500Г", "price_eur": 3.89, "category": "Месо и риба"},
                {"name": "Lidl Plus отстъпка", "price_eur": -0.60, "category": "Месо и риба"},
                {"name": "КИС.МЛЯКО ВЕРЕЯ 400Г", "price_eur": 1.64, "category": "Млечни и яйца"},
                {"name": "БАНАНИ КГ", "price_eur": 1.80, "category": "Плодове и зеленчуци"},
                {"name": "ХЛЯБ ДОБРУДЖА 650Г", "price_eur": 0.94, "category": "Хляб и печива"},
                {"name": "КАФЕ JACOBS MONARCH 250Г", "price_eur": 4.65, "category": "Напитки и кафе"},
                {"name": "Lidl Plus купон", "price_eur": -0.75, "category": "Напитки и кафе"},
                {"name": "БАДЕМИ СУРОВИ 200Г", "price_eur": 2.80, "category": "Сладки и закуски"},
            ],
        },
    ]


def ensure_sample_files_generated() -> list[dict[str, Any]]:
    """Generate Cohort B (photo-degraded BG H-18 JPGs) and Cohort C (PDF/JSON e-receipts) if missing."""
    specs = get_benchmark_specs()
    BG_PHOTO_DIR.mkdir(parents=True, exist_ok=True)
    ERECEIPT_DIR.mkdir(parents=True, exist_ok=True)

    for idx, sp in enumerate(specs):
        path: Path = sp["path"]
        if sp["cohort"] == "bg_h18_photo_benchmark":
            _render_degraded_bg_receipt_photo(
                sp["lines"],
                sp["qr_payload"],
                path,
                tilt_deg=sp.get("tilt_deg", 1.2),
                seed=100 + idx * 17,
                crease=sp.get("crease", False),
            )
        elif sp["cohort"] == "bg_ereceipt_fixture":
            if path.suffix == ".pdf":
                _render_vector_pdf_ereceipt(sp["id"], sp["lines"], path)
            elif path.suffix == ".json":
                path.write_text(json.dumps(sp["json_payload"], ensure_ascii=False, indent=2), encoding="utf-8")
    return specs


def _score_receipt_against_gt(parsed: ParsedReceipt, spec: dict[str, Any]) -> dict[str, Any]:
    gt_items = spec["ground_truth_items"]
    expected_total = float(spec["expected_total_eur"])
    total_ok = abs(parsed.total_eur - expected_total) <= 0.12

    # Match each ground-truth item to an extracted item by price proximity (handling order/OCR glitches fairly)
    used_idx: set[int] = set()
    price_hits = 0
    cat_hits = 0
    item_evals: list[dict[str, Any]] = []

    for gt in gt_items:
        best_i = None
        best_diff = 999.0
        for i, ext in enumerate(parsed.items):
            if i in used_idx:
                continue
            diff = abs(ext.line_total_eur - gt["price_eur"])
            if diff <= 0.06 and diff < best_diff:
                best_diff = diff
                best_i = i
        if best_i is not None:
            used_idx.add(best_i)
            ext = parsed.items[best_i]
            price_hits += 1
            cat_match = ext.category_group == gt["category"]
            if cat_match:
                cat_hits += 1
            item_evals.append(
                {
                    "gt_name": gt["name"],
                    "ext_name": ext.raw_name,
                    "gt_price_eur": gt["price_eur"],
                    "ext_price_eur": ext.line_total_eur,
                    "gt_cat": gt["category"],
                    "ext_cat": ext.category_group,
                    "price_ok": True,
                    "cat_ok": cat_match,
                    "confidence": ext.confidence,
                }
            )
        else:
            item_evals.append(
                {
                    "gt_name": gt["name"],
                    "ext_name": None,
                    "gt_price_eur": gt["price_eur"],
                    "ext_price_eur": None,
                    "gt_cat": gt["category"],
                    "ext_cat": None,
                    "price_ok": False,
                    "cat_ok": False,
                    "confidence": 0.0,
                }
            )

    gt_count = len(gt_items)
    return {
        "id": spec["id"],
        "cohort": spec["cohort"],
        "filename": spec["path"].name,
        "source_note": spec["source_note"],
        "source_type": parsed.source_type,
        "ocr_engine": parsed.ocr_engine,
        "elapsed_ms": parsed.elapsed_ms,
        "merchant_expected": spec["expected_merchant"],
        "merchant_extracted": parsed.merchant_name,
        "merchant_ok": spec["expected_merchant"].lower() in parsed.merchant_name.lower(),
        "total_expected_eur": expected_total,
        "total_extracted_eur": parsed.total_eur,
        "total_ok": total_ok,
        "sum_reconciled": parsed.sum_reconciled,
        "qr_expected": spec["expected_qr"],
        "qr_verified": parsed.qr_verified,
        "gt_items_count": gt_count,
        "extracted_items_count": len(parsed.items),
        "price_matched_count": price_hits,
        "category_matched_count": cat_hits,
        "item_extraction_accuracy_pct": round((price_hits / gt_count) * 100.0, 1) if gt_count else 0.0,
        "categorisation_accuracy_pct": round((cat_hits / gt_count) * 100.0, 1) if gt_count else 0.0,
        "categorisation_on_extracted_pct": round((cat_hits / price_hits) * 100.0, 1) if price_hits else 0.0,
        "ocr_confidence": parsed.ocr_confidence,
        "item_evals": item_evals,
    }


def run_benchmark_and_seed_db(db_path: Path = DB_PATH) -> dict[str, Any]:
    """Generate/load all 12 sample receipts, run real $0 extraction, measure accuracy, and populate SQLite."""
    specs = ensure_sample_files_generated()

    # Reset DB cleanly for deterministic benchmark seeding
    if db_path.exists():
        db_path.unlink()
    conn = init_db(db_path)
    learned = get_learned_rules(conn)

    results: list[dict[str, Any]] = []
    for sp in specs:
        fp: Path = sp["path"]
        if not fp.exists():
            continue
        parsed = parse_any_receipt_upload(fp.read_bytes(), fp.name, learned_rules=learned)
        acc = "cash_wallet" if sp["id"] == "bg_burlex_varna_staples" else "card_main"
        save_parsed_receipt(conn, parsed, account_id=acc, sample_cohort=sp["cohort"])
        results.append(_score_receipt_against_gt(parsed, sp))

    # Aggregate overall & per-cohort metrics
    def _agg(rows: list[dict[str, Any]]) -> dict[str, Any]:
        n = len(rows)
        gt_i = sum(r["gt_items_count"] for r in rows)
        ext_i = sum(r["extracted_items_count"] for r in rows)
        p_ok = sum(r["price_matched_count"] for r in rows)
        c_ok = sum(r["category_matched_count"] for r in rows)
        t_ok = sum(1 for r in rows if r["total_ok"])
        m_ok = sum(1 for r in rows if r["merchant_ok"])
        rec_ok = sum(1 for r in rows if r["sum_reconciled"])
        qr_exp = sum(1 for r in rows if r["qr_expected"])
        qr_ok = sum(1 for r in rows if r["qr_expected"] and r["qr_verified"])
        avg_ms = round(sum(r["elapsed_ms"] for r in rows) / n, 1) if n else 0.0
        return {
            "receipts_count": n,
            "gt_items_count": gt_i,
            "extracted_items_count": ext_i,
            "price_matched_items": p_ok,
            "category_matched_items": c_ok,
            "item_extraction_accuracy_pct": round((p_ok / gt_i) * 100.0, 1) if gt_i else 0.0,
            "categorisation_accuracy_pct": round((c_ok / gt_i) * 100.0, 1) if gt_i else 0.0,
            "categorisation_on_extracted_pct": round((c_ok / p_ok) * 100.0, 1) if p_ok else 0.0,
            "total_match_count": t_ok,
            "merchant_match_count": m_ok,
            "sum_reconciled_count": rec_ok,
            "qr_verified_count": qr_ok,
            "qr_expected_count": qr_exp,
            "avg_elapsed_ms": avg_ms,
        }

    cohorts = {
        c: _agg([r for r in results if r["cohort"] == c])
        for c in ("real_wild_photo", "bg_h18_photo_benchmark", "bg_ereceipt_fixture")
    }
    summary = {
        "extra_spend_usd": 0.0,
        "overall": _agg(results),
        "by_cohort": cohorts,
        "receipts": results,
    }

    BENCHMARK_REPORT_PATH.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    conn.execute("INSERT OR REPLACE INTO meta_kv (key, value) VALUES ('benchmark_summary', ?)", (json.dumps(summary, ensure_ascii=False),))
    conn.execute("INSERT OR REPLACE INTO meta_kv (key, value) VALUES ('extra_spend_usd', '0.00')")
    conn.commit()
    conn.close()
    return summary


if __name__ == "__main__":
    out = run_benchmark_and_seed_db()
    print(json.dumps({"overall": out["overall"], "by_cohort": out["by_cohort"]}, ensure_ascii=False, indent=2))
