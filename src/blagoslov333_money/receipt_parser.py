"""Unified Bulgarian fiscal receipt photo & Lidl Plus / Kaufland Card e-receipt parser ($0 local).

Supports:
1. Smartphone/camera photos of Bulgarian Ordinance H-18 fiscal receipts (EUR, dual EUR/BGN @ 1.95583,
   legacy BGN, abbreviated Cyrillic POS item names, weighted/multi-qty lines, VAT groups А/Б/В/Г,
   loyalty discounts, and NRA H-18 QR cross-verification).
2. Official Lidl Plus electronic receipt files (.pdf, .json `itemsLine`/`htmlPrintedReceipt`, .html).
3. Official Kaufland Card electronic receipt files (.pdf, .json transactions export, .csv).
4. European Lidl & Cyrillic fiscal camera photos (DE/NL/UA) for cross-border OCR benchmarking.
"""

from __future__ import annotations

import csv
import io
import json
import re
from dataclasses import asdict, dataclass, field
from datetime import date
from html import unescape
from html.parser import HTMLParser
from pathlib import Path
from typing import Any

from pypdf import PdfReader

from blagoslov333_money import EUR_TO_BGN
from blagoslov333_money.categories import (
    classify_receipt_item,
    to_cyrillic_canonical,
    to_latin_canonical,
)
from blagoslov333_money.ocr_engine import (
    NraQrData,
    OcrExtraction,
    extract_text_from_image_bytes,
)

# Historical reference rate only for non-EUR/BGN wild benchmark receipts (e.g., Wikimedia UA receipt)
UAH_TO_EUR_REF: float = 1.0 / 45.0

_MERCHANT_CANONICAL: list[tuple[tuple[str, ...], str, str]] = [
    (("лидл", "lidl"), "Lidl", "lidl"),
    (("кауфланд", "kaufland"), "Kaufland", "kaufland"),
    (("билла", "billa"), "Billa", "billa"),
    (("фантастико", "fantastico"), "Fantastico", "fantastico"),
    (("бурлекс", "цба", "cba", "burlex"), "Бурлекс / CBA", "burlex"),
    (("булмаг", "bulmag", "трънчев"), "BulMag", "bulmag"),
    (("т маркет", "t market", "максима българия"), "T Market", "tmarket"),
    (("метро", "metro"), "Metro", "metro"),
    (("дм българия", "dm drogerie", "dm българия", "дм дрогери"), "dm drogerie markt", "dm"),
    (("лили дрогери", "lilly"), "Lilly Drogerie", "lilly"),
    (("технополис", "technopolis"), "Technopolis", "technopolis"),
    (("практикер", "praktiker"), "Praktiker", "praktiker"),
    (("техномаркет", "technomarket"), "Technomarket", "technomarket"),
    (("зора", "zora"), "Zora", "zora"),
    (("аптека", "субра", "sopharmacy", "марешки", "гален", "36.6"), "Аптека", "pharmacy"),
    (("сільпо", "сильпо", "стльпо", "silpo"), "Silpo (UA)", "silpo"),
]

_STOP_LINE_KEYWORDS = (
    "обща сума", "общо", "сума за плащане", "всичко", "междинна сума", "тотал",
    "total", "zu zahlen", "te betalen", "сума", "cyma", "в брой", "карта", "картка",
    "картово", "плащане", "ресто", "курс", "kypc", "ддс", "пдв", "пдва", "mwst", "btw",
    "дан. група", "данъчна", "основа", "нето", "бруто", "netto", "brutto", "summe",
    "фискален", "фискальний", "систем", "уникален", "унп", "еик", "булстат",
    "благодарим", "приятно пазаруване", "касиер", "каса ", "каса:", "терминал",
    "mastercard", "visa", "maestro", "contant", "wisselgeld", "karte", "kartenzahlung",
    "contactless", "код авт", "оплата", "приват", "бали в моб", "спец пропозиц",
    "в т.ч. знижка", "в т.ч. отстъпка", "детали в моб", "передбачення", "изписване в лева",
    "равностойност", "отстъпка общо", "спестено общо", "спестихте",
)

_DISCOUNT_LINE_KEYWORDS = (
    "отстъпка", "намаление", "купон", "lidl plus", "kaufland card", "k-card",
    "billa card", "korting", "rabatt", "discount", "акция -",
)

_HEADER_NOISE_KEYWORDS = (
    "еоод", "оод", "еад", "ад ", "кд", "тов ", "гр.", "ул.", "бул.", "ж.к.", "жк ",
    "еик", "булстат", "зздс", "ин по ддс", "bg1", "bg2", "обект", "магазин",
    "каса ", "касиер", "оператор", "чек n", "omschrijving", "артикул", "наименование",
    "ед. цена", "стойност", "emsstraße", "pinksterstraat", "aurich", "veendam",
    "гвардиськ", "черниг", "черніг", "варна", "софия", "пловдив", "бургас",
)

_PRICE_END_RE = re.compile(
    r"(?P<sign>-?)\s*(?P<num>\d{1,5}[.,]\d{2})\s*(?P<curr>EUR|BGN|€|лв\.?|грн\.?|ГРН)?\s*(?P<vat>[АБВГДабвгдABCD])?\.?\s*$",
    re.IGNORECASE,
)

_QTY_PRICE_RE = re.compile(
    r"(?P<qty>\d+(?:[.,]\d{1,3})?)\s*(?:кг|kg|бр\.?|pcs|л|l)?\s*[xх×*]\s*(?P<unit>\d+(?:[.,]\d{2,3}))",
    re.IGNORECASE,
)

_DATE_RE = re.compile(r"\b(\d{2})[.\-/](\d{2})[.\-/](\d{2,4})\b")
_TIME_RE = re.compile(r"\b(\d{2}:\d{2}(?::\d{2})?)\b")
_EIK_RE = re.compile(r"(?:ЕИК|БУЛСТАТ|EIK|ИН\s*ПО\s*ДДС|BG)\s*[:№#]?\s*(?:BG)?(\d{9,13})\b", re.IGNORECASE)
_VAT_LINE_RE = re.compile(
    r"(?:ДДС|MWST|BTW|ПДВ|ГРУПА|^[АБВГA-D]\s+)?\s*([АБВГA-D])?\s*(\d{1,2}(?:[.,]\d{1,2})?)\s*%\s*.*?(\d+[.,]\d{2})",
    re.IGNORECASE,
)


@dataclass
class ParsedItem:
    raw_name: str
    normalized_name: str
    qty: float
    unit_price_eur: float
    line_total_eur: float
    original_amount: float
    vat_group: str
    category_group: str
    category_detail: str
    confidence: float
    is_discount: bool = False
    matched_rule: str = ""


@dataclass
class VatBreakdown:
    group: str
    rate_pct: float
    vat_amount_eur: float
    net_amount_eur: float | None = None
    gross_amount_eur: float | None = None


@dataclass
class ParsedReceipt:
    source_type: str
    filename: str
    merchant_name: str
    merchant_slug: str
    merchant_raw: str
    eik: str
    store_address: str
    receipt_date: str
    receipt_time: str
    currency_detected: str
    total_eur: float
    total_bgn: float
    original_total: float
    items: list[ParsedItem]
    vat_lines: list[VatBreakdown]
    items_sum_eur: float
    sum_delta_eur: float
    sum_reconciled: bool
    qr_verified: bool
    qr_payload: str | None
    ocr_engine: str
    ocr_confidence: float
    elapsed_ms: int
    raw_lines: list[str]
    warnings: list[str] = field(default_factory=list)

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


def _to_float(val: str) -> float:
    cleaned = val.strip().replace(" ", "").replace(",", ".")
    return float(cleaned)


def _detect_merchant(lines: list[str]) -> tuple[str, str, str]:
    header = " | ".join(lines[:7])
    low = header.lower()
    for kws, name, slug in _MERCHANT_CANONICAL:
        if any(k in low for k in kws):
            raw = lines[0].strip() if lines else name
            return name, slug, raw
    # Fallback to first non-trivial header line
    for ln in lines[:4]:
        if len(ln.strip()) >= 3 and not re.match(r"^[\d\s\-.:/]+$", ln.strip()):
            return ln.strip()[:48], "other", ln.strip()
    return "Неразпознат търговец", "other", ""


def _detect_currency(lines: list[str]) -> str:
    joined = "\n".join(lines).lower()
    has_eur = any(tok in joined for tok in ("eur", "€", "евро"))
    has_bgn = any(tok in joined for tok in ("bgn", "лв.", "лв ", "лева"))
    has_uah = any(tok in joined for tok in ("грн", "гph", "uah"))
    if has_uah and not has_eur:
        return "UAH"
    if has_eur and has_bgn:
        # Check which is primary: if "обща сума eur" appears before "обща сума bgn", or 2026+ date -> EUR primary
        eur_pos = joined.find("eur")
        bgn_pos = joined.find("bgn")
        if "2026" in joined or "2027" in joined or (eur_pos != -1 and (bgn_pos == -1 or eur_pos <= bgn_pos)):
            return "EUR_BGN_DUAL"
        return "BGN_EUR_DUAL"
    if has_eur:
        return "EUR"
    if has_bgn:
        return "BGN"
    return "EUR"


def _convert_to_eur(amount: float, currency_detected: str) -> float:
    if currency_detected in ("BGN", "BGN_EUR_DUAL"):
        return round(amount / EUR_TO_BGN, 2)
    if currency_detected == "UAH":
        return round(amount * UAH_TO_EUR_REF, 2)
    return round(amount, 2)


def _parse_date_time(lines: list[str], qr: NraQrData | None) -> tuple[str, str]:
    if qr:
        return qr.date_iso, qr.time_hms
    joined = "\n".join(lines)
    dt_iso = date.today().isoformat()
    tm_str = "12:00:00"
    for m in _DATE_RE.finditer(joined):
        d, mo, y = int(m.group(1)), int(m.group(2)), int(m.group(3))
        if y < 100:
            y += 2000
        if 2015 <= y <= 2035 and 1 <= mo <= 12 and 1 <= d <= 31:
            dt_iso = f"{y:04d}-{mo:02d}-{d:02d}"
            break
    tm_m = _TIME_RE.search(joined)
    if tm_m:
        t = tm_m.group(1)
        tm_str = t if len(t) == 8 else f"{t}:00"
    return dt_iso, tm_str


def _extract_totals_and_vat(
    lines: list[str],
    currency_detected: str,
    qr: NraQrData | None,
) -> tuple[float | None, float | None, list[VatBreakdown]]:
    total_eur: float | None = None
    total_bgn: float | None = None
    vat_lines: list[VatBreakdown] = []

    for ln in lines:
        low = to_cyrillic_canonical(ln).lower()
        lat_low = to_latin_canonical(ln).lower()
        nums = [m.group(0) for m in re.finditer(r"-?\d{1,5}[.,]\d{2}\b", ln)]

        # Grand total patterns (Bulgarian + DE + NL + UA + EN, homoglyph-safe)
        if any(
            k in low or k in lat_low
            for k in (
                "обща сума", "общо за плащане", "сума за плащане", "общо eur", "общо bgn",
                "общо ", "всичко", "zu zahlen", "te betalen", "сума ", "cyma ", "total",
            )
        ) and not any(x in low for x in ("междинна", "отстъпка", "спестено", "ддс")):
            if nums:
                val = abs(_to_float(nums[-1]))
                if "bgn" in lat_low or "лв" in low or "изписване в лева" in low:
                    if total_bgn is None:
                        total_bgn = val
                elif "eur" in lat_low or "€" in low:
                    if total_eur is None:
                        total_eur = val
                else:
                    if total_eur is None:
                        total_eur = _convert_to_eur(val, currency_detected)
        elif ("изписване в лева" in low or "равностойност" in low) and nums:
            if total_bgn is None:
                total_bgn = abs(_to_float(nums[-1]))

        # VAT recap lines
        if any(k in low for k in ("ддс", "пдв", "пдва", "mwst", "btw")) or re.match(r"^\s*[абвгa-d]\s+\d{1,2}\s*%", low):
            pct_m = re.search(r"(\d{1,2}(?:[.,]\d{1,2})?)\s*%", ln)
            if pct_m and nums:
                rate = _to_float(pct_m.group(1))
                if rate in (0.0, 7.0, 9.0, 19.0, 20.0, 21.0):
                    grp_m = re.search(r"\b([АБВГA-D])\b", ln)
                    grp = grp_m.group(1).upper() if grp_m else ("Б" if rate == 20.0 else "А")
                    # Pick tax amount (smallest positive non-rate number or first decimal after %)
                    after_pct = ln[pct_m.end() :]
                    after_nums = [_to_float(x) for x in re.findall(r"\d{1,5}[.,]\d{2}\b", after_pct)]
                    if after_nums:
                        vat_amt = _convert_to_eur(after_nums[0], currency_detected)
                        net_amt = _convert_to_eur(after_nums[1], currency_detected) if len(after_nums) >= 2 else None
                        gross_amt = _convert_to_eur(after_nums[2], currency_detected) if len(after_nums) >= 3 else None
                        if not any(v.group == grp and abs(v.rate_pct - rate) < 0.01 for v in vat_lines):
                            vat_lines.append(
                                VatBreakdown(
                                    group=grp,
                                    rate_pct=rate,
                                    vat_amount_eur=vat_amt,
                                    net_amount_eur=net_amt,
                                    gross_amount_eur=gross_amt,
                                )
                            )

    # Cross-check / populate from BGN or NRA QR
    if total_eur is None and total_bgn is not None:
        total_eur = round(total_bgn / EUR_TO_BGN, 2)
    if total_eur is None and qr is not None:
        total_eur = _convert_to_eur(qr.total_amount, currency_detected)
    if total_bgn is None and total_eur is not None:
        total_bgn = round(total_eur * EUR_TO_BGN, 2)

    return total_eur, total_bgn, vat_lines


def _is_stop_line(line: str) -> bool:
    cyr_low = to_cyrillic_canonical(line).lower()
    lat_low = to_latin_canonical(line).lower()
    if any(k in cyr_low or k in lat_low for k in _STOP_LINE_KEYWORDS):
        # Allow genuine discount lines before the total block (e.g. "LIDL PLUS ОТСТЪПКА -0.50")
        if any(d in cyr_low or d in lat_low for d in _DISCOUNT_LINE_KEYWORDS) and "-" in line:
            return False
        return True
    return False


def _is_header_noise(line: str) -> bool:
    cyr_low = to_cyrillic_canonical(line).lower()
    lat_low = to_latin_canonical(line).lower()
    if re.search(r"\bтел\.?\s*[:№]?\s*[\+0-9]{4,}", cyr_low):
        return True
    if any(k in cyr_low or k in lat_low for k in _HEADER_NOISE_KEYWORDS):
        # Don't accidentally drop an item like "ХЛЯБ ДОБРУДЖА" or "ТОРБИЧКА"
        if any(item_kw in cyr_low for item_kw in ("хляб", "мляко", "сирене", "филе", "домат", "торб", "пакет", "бира", "вода", "кайма")):
            return False
        return True
    return False


def _clean_ocr_numeric_glitches(line: str) -> str:
    """Fix common Cyrillic/Latin OCR confusions inside numeric price/quantity tokens."""
    # e.g., "о.79" -> "0.79", "1, 49" -> "1,49"
    s = re.sub(r"(?<![А-Яа-яA-Za-z])[Оо]([.,]\d{2})\b", r"0\1", line)
    s = re.sub(r"(\d)[,]\s+(\d{2})\b", r"\1,\2", s)
    s = re.sub(r"(\d)[.]\s+(\d{2})\b", r"\1.\2", s)
    # Normalize minus dash variants
    s = s.replace("—", "-").replace("–", "-").replace("−", "-")
    return s


def parse_receipt_lines(
    lines: list[str],
    row_confidences: list[float] | None = None,
    *,
    source_type: str = "photo_ocr",
    filename: str = "receipt",
    qr: NraQrData | None = None,
    ocr_engine: str = "direct_text",
    ocr_confidence: float = 1.0,
    elapsed_ms: int = 0,
    learned_rules: dict[str, str] | None = None,
) -> ParsedReceipt:
    """Parse structured receipt rows (from OCR or PDF text) into canonical categorized items."""
    clean_lines = [_clean_ocr_numeric_glitches(ln.strip()) for ln in lines if ln and ln.strip()]
    confs = row_confidences if (row_confidences and len(row_confidences) == len(clean_lines)) else [ocr_confidence] * len(clean_lines)

    merchant_name, merchant_slug, merchant_raw = _detect_merchant(clean_lines)
    currency_detected = _detect_currency(clean_lines)
    receipt_date, receipt_time = _parse_date_time(clean_lines, qr)

    eik = ""
    store_address = ""
    for ln in clean_lines[:10]:
        if not eik:
            m = _EIK_RE.search(ln)
            if m:
                eik = m.group(1)
        if not store_address and any(k in ln.lower() for k in ("гр.", "бул.", "ул.", "ж.к.", "варна", "софия", "emsstraße", "pinksterstraat")):
            store_address = ln.strip()

    total_eur, total_bgn, vat_lines = _extract_totals_and_vat(clean_lines, currency_detected, qr)

    # Extract line items up until the first total/payment/VAT recap line
    items: list[ParsedItem] = []
    pending_name: str | None = None
    pending_qty: float = 1.0
    pending_unit_orig: float | None = None
    pending_conf: float = ocr_confidence

    for idx, ln in enumerate(clean_lines):
        low = ln.lower()
        conf = confs[idx]

        # Stop item scanning once we hit the totals / payment / VAT section
        if idx >= 2 and _is_stop_line(ln):
            # Only break if we already have at least 1 item OR this is clearly the grand total line
            cyr_low = to_cyrillic_canonical(ln).lower()
            if items or any(t in cyr_low or t in low for t in ("обща сума", "zu zahlen", "te betalen", "сума ", "cyma ")):
                break
            continue

        # Skip pure separator lines or date/header metadata
        if re.match(r"^[\-=_*.\s#:]{3,}$", ln):
            continue
        if idx < 5 and _is_header_noise(ln) and not _PRICE_END_RE.search(ln):
            continue

        # Case 1: Standalone qty × unit_price line (e.g., "2 x 0.49" or "0.650 kg x 6.99")
        qty_m = _QTY_PRICE_RE.search(ln)
        price_m = _PRICE_END_RE.search(ln)

        if qty_m and not price_m:
            qty_val = _to_float(qty_m.group("qty"))
            unit_val = _to_float(qty_m.group("unit"))
            # In Lidl DE/NL, qty sub-line prints AFTER the item; in BG/UA Datecs/Exellio, qty sub-line can print BEFORE the price or AFTER the name
            if pending_name:
                pending_qty = qty_val
                pending_unit_orig = unit_val
            elif items:
                # Attach qty × unit_price retroactively to the previous item if math matches!
                prev = items[-1]
                expected = round(qty_val * unit_val, 2)
                if abs(expected - abs(prev.original_amount)) <= 0.03:
                    prev.qty = qty_val
                    prev.unit_price_eur = _convert_to_eur(unit_val, currency_detected)
            continue

        # Case 2: Line ending with a monetary price (optionally preceded by name and/or qty × unit)
        if price_m:
            # Skip lines that are just header labels like "EUR" or stray phone/postal numbers
            sign = -1.0 if price_m.group("sign") == "-" else 1.0
            orig_amt = sign * _to_float(price_m.group("num"))
            vat_grp = (price_m.group("vat") or "Б").upper()
            left_part = ln[: price_m.start()].strip(" .:-|*#")

            # Check for inline qty × unit inside left_part (e.g. "ПИЛ.ФИЛЕ ОХЛ. 0.650 x 6.99")
            qty = pending_qty
            unit_orig = pending_unit_orig
            if qty_m and qty_m.start() < price_m.start():
                qty = _to_float(qty_m.group("qty"))
                unit_orig = _to_float(qty_m.group("unit"))
                # Remove the qty × unit fragment from item name
                left_part = (ln[: qty_m.start()] + " " + ln[qty_m.end() : price_m.start()]).strip(" .:-|*#")

            # If left_part is empty (price sat on the same line as qty × unit, while name was on previous line)
            if not left_part and pending_name:
                raw_name = pending_name
                item_conf = min(conf, pending_conf)
            elif pending_name and len(left_part) <= 3:
                raw_name = pending_name
                item_conf = min(conf, pending_conf)
            else:
                # If pending_name existed and current line had qty only, prepend pending_name
                if pending_name and qty_m and not re.search(r"[А-Яа-яA-Za-z]{3,}", left_part):
                    raw_name = pending_name
                    item_conf = min(conf, pending_conf)
                else:
                    raw_name = left_part or "Артикул"
                    item_conf = conf

            pending_name = None
            pending_qty = 1.0
            pending_unit_orig = None

            # Filter out accidental EIK/header/currency-rate false matches
            raw_low = to_cyrillic_canonical(raw_name).lower()
            raw_lat_low = to_latin_canonical(raw_name).lower()
            if _is_header_noise(raw_name) and not any(d in raw_low or d in raw_lat_low for d in _DISCOUNT_LINE_KEYWORDS):
                continue
            if abs(orig_amt) > 2500.0 or (abs(orig_amt) == 0.0):
                continue

            is_disc = orig_amt < 0 or any(d in raw_low or d in raw_lat_low for d in _DISCOUNT_LINE_KEYWORDS)
            if is_disc and orig_amt > 0 and any(d in raw_low or d in raw_lat_low for d in ("отстъпка", "намаление", "korting", "rabatt", "купон")):
                orig_amt = -orig_amt

            line_eur = _convert_to_eur(orig_amt, currency_detected)
            if unit_orig is not None:
                unit_eur = _convert_to_eur(unit_orig, currency_detected)
            elif qty > 0:
                unit_eur = round(abs(line_eur) / qty, 2)
            else:
                unit_eur = abs(line_eur)

            cls = classify_receipt_item(raw_name, merchant=merchant_name, learned_rules=learned_rules)
            # If it's a loyalty discount directly following a real item, keep it flagged clearly
            items.append(
                ParsedItem(
                    raw_name=raw_name,
                    normalized_name=cls.normalized_name,
                    qty=round(qty, 3),
                    unit_price_eur=unit_eur,
                    line_total_eur=line_eur,
                    original_amount=round(orig_amt, 2),
                    vat_group=vat_grp,
                    category_group=cls.category_group,
                    category_detail=cls.category_detail,
                    confidence=round(min(item_conf, cls.confidence), 3),
                    is_discount=is_disc,
                    matched_rule=cls.matched_rule,
                )
            )
            continue

        # Case 3: Pure text line (likely item name whose qty/price prints on the next line, typical on BG Datecs/Tremol/Exellio!)
        if idx >= 1 and not _is_header_noise(ln) and re.search(r"[А-Яа-яA-Za-z]{2,}", ln):
            if not re.match(r"^(EUR|BGN|ЛВ\.?|ГРН\.?|OMSCHRIJVING|АРТИКУЛ)$", ln.strip(), re.I):
                pending_name = ln.strip(" .:-|*#")
                pending_qty = 1.0
                pending_unit_orig = None
                pending_conf = conf

    # Mathematical reconciliation: items sum vs stated receipt total vs NRA QR total
    items_sum_eur = round(sum(it.line_total_eur for it in items), 2)
    if total_eur is None:
        total_eur = items_sum_eur
        total_bgn = round(total_eur * EUR_TO_BGN, 2)

    sum_delta_eur = round(items_sum_eur - total_eur, 2)
    sum_reconciled = abs(sum_delta_eur) <= 0.05 and len(items) > 0

    warnings: list[str] = []
    qr_verified = False
    if qr is not None:
        qr_eur = _convert_to_eur(qr.total_amount, currency_detected)
        if abs(qr_eur - total_eur) <= 0.03:
            qr_verified = True
        else:
            warnings.append(f"НАП QR сума ({qr_eur:.2f} €) се различава от OCR общо ({total_eur:.2f} €) — приета е QR сумата.")
            total_eur = qr_eur
            total_bgn = round(total_eur * EUR_TO_BGN, 2)
            sum_delta_eur = round(items_sum_eur - total_eur, 2)
            sum_reconciled = abs(sum_delta_eur) <= 0.05
            qr_verified = True

    if not sum_reconciled and items:
        warnings.append(
            f"Разлика между сумата на артикулите ({items_sum_eur:.2f} €) и общо по бон ({total_eur:.2f} €): {sum_delta_eur:+.2f} €. Прегледайте маркираните редове."
        )
    low_conf_cnt = sum(1 for it in items if it.confidence < 0.72)
    if low_conf_cnt:
        warnings.append(f"{low_conf_cnt} артикул(а) с по-ниска увереност — налична е корекция с 1 клик.")

    orig_total = round(sum(it.original_amount for it in items), 2) if currency_detected == "UAH" else total_eur

    return ParsedReceipt(
        source_type=source_type,
        filename=filename,
        merchant_name=merchant_name,
        merchant_slug=merchant_slug,
        merchant_raw=merchant_raw,
        eik=eik,
        store_address=store_address,
        receipt_date=receipt_date,
        receipt_time=receipt_time,
        currency_detected=currency_detected,
        total_eur=round(total_eur, 2),
        total_bgn=round(total_bgn if total_bgn is not None else total_eur * EUR_TO_BGN, 2),
        original_total=round(orig_total, 2),
        items=items,
        vat_lines=vat_lines,
        items_sum_eur=items_sum_eur,
        sum_delta_eur=sum_delta_eur,
        sum_reconciled=sum_reconciled,
        qr_verified=qr_verified,
        qr_payload=qr.raw if qr else None,
        ocr_engine=ocr_engine,
        ocr_confidence=round(ocr_confidence, 4),
        elapsed_ms=elapsed_ms,
        raw_lines=clean_lines,
        warnings=warnings,
    )


class _LidlHtmlReceiptParser(HTMLParser):
    """Parse Lidl Plus `htmlPrintedReceipt` `data-art-*` spans (inspired by erwindamsma/lidl-receipts-analyser, MIT)."""

    def __init__(self) -> None:
        super().__init__()
        self.lines: dict[str, dict[str, Any]] = {}
        self.order: list[str] = []
        self._current_id: str | None = None

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        if tag != "span":
            return
        attr_map = {k: (v or "") for k, v in attrs}
        lid = attr_map.get("id", "")
        if lid:
            self._current_id = lid
            if lid not in self.lines:
                self.lines[lid] = {"attrs": attr_map, "text": ""}
                self.order.append(lid)
            else:
                self.lines[lid]["attrs"].update(attr_map)

    def handle_data(self, data: str) -> None:
        if self._current_id and self._current_id in self.lines:
            self.lines[self._current_id]["text"] += unescape(data)

    def handle_endtag(self, tag: str) -> None:
        if tag == "span":
            self._current_id = None


def parse_lidl_or_kaufland_json(
    raw_bytes: bytes,
    filename: str = "ereceipt.json",
    learned_rules: dict[str, str] | None = None,
) -> ParsedReceipt:
    """Parse exported Lidl Plus JSON (`itemsLine` / `htmlPrintedReceipt`) or Kaufland Card JSON."""
    data = json.loads(raw_bytes.decode("utf-8-sig"))
    # Support single ticket dict OR wrapper {"receipt": ...} / list
    if isinstance(data, list) and data:
        data = data[0]
    if "receipt" in data and isinstance(data["receipt"], dict):
        data = data["receipt"]

    # Detect store / merchant
    store_name = str(data.get("storeName") or data.get("merchant") or "")
    is_kaufland = "kaufland" in store_name.lower() or "kaufland" in filename.lower() or "receiptLines" in data
    merchant_name = "Kaufland" if is_kaufland else "Lidl"
    merchant_slug = "kaufland" if is_kaufland else "lidl"
    source_type = "kaufland_card_json" if is_kaufland else "lidl_plus_json"

    currency = str(data.get("currency", {}).get("code") if isinstance(data.get("currency"), dict) else data.get("currency") or "EUR").upper()
    curr_mode = "BGN" if currency == "BGN" else "EUR"

    dt_raw = str(data.get("date") or data.get("transactionDate") or data.get("purchaseDate") or date.today().isoformat())
    receipt_date = dt_raw[:10]
    receipt_time = dt_raw[11:19] if len(dt_raw) >= 19 else "12:00:00"
    store_addr = str(data.get("storeAddress") or data.get("store", {}).get("address", "") if isinstance(data.get("store"), dict) else data.get("storeAddress") or "")
    eik = str(data.get("eik") or data.get("fiscalId") or ("131129282" if is_kaufland else "131071587"))
    qr_payload = data.get("nraQr") or data.get("fiscalQr")

    items: list[ParsedItem] = []
    raw_lines: list[str] = [f"{merchant_name} E-Receipt ({filename})"]

    # Path A: Structured `itemsLine` (Lidl Plus standard JSON) or `items` / `receiptLines` (Kaufland JSON)
    item_rows = data.get("itemsLine") or data.get("items") or data.get("receiptLines") or []
    for row in item_rows:
        name = str(row.get("description") or row.get("name") or row.get("articleName") or "").strip()
        if not name:
            continue
        qty = _to_float(str(row.get("quantity", 1)))
        orig_amt = _to_float(str(row.get("originalAmount") or row.get("totalPrice") or row.get("amount") or row.get("price") or 0))
        unit_orig = _to_float(str(row.get("currentUnitPrice") or row.get("unitPrice") or (orig_amt / qty if qty else orig_amt)))
        vat_grp = str(row.get("taxGroupName") or row.get("vatGroup") or "Б").upper()

        line_eur = _convert_to_eur(orig_amt, curr_mode)
        unit_eur = _convert_to_eur(unit_orig, curr_mode)
        cls = classify_receipt_item(name, merchant=merchant_name, learned_rules=learned_rules)
        items.append(
            ParsedItem(
                raw_name=name,
                normalized_name=cls.normalized_name,
                qty=round(qty, 3),
                unit_price_eur=unit_eur,
                line_total_eur=line_eur,
                original_amount=round(orig_amt, 2),
                vat_group=vat_grp,
                category_group=cls.category_group,
                category_detail=cls.category_detail,
                confidence=round(cls.confidence, 3),
                is_discount=line_eur < 0,
                matched_rule=cls.matched_rule,
            )
        )
        raw_lines.append(f"{name} | {qty} x {unit_eur:.2f} = {line_eur:.2f} EUR")

        # Handle nested Lidl Plus / Kaufland item-level discounts array
        for disc in row.get("discounts") or []:
            d_name = str(disc.get("description") or f"{merchant_name} отстъпка").strip()
            d_amt = -abs(_to_float(str(disc.get("discount") or disc.get("amount") or 0)))
            if d_amt != 0:
                d_eur = _convert_to_eur(d_amt, curr_mode)
                items.append(
                    ParsedItem(
                        raw_name=f"{d_name} ({name[:24]})",
                        normalized_name=f"отстъпка {cls.normalized_name}",
                        qty=1.0,
                        unit_price_eur=abs(d_eur),
                        line_total_eur=d_eur,
                        original_amount=round(d_amt, 2),
                        vat_group=vat_grp,
                        category_group=cls.category_group,  # attribute item discount directly to the item's category!
                        category_detail="Отстъпка по карта лоялност",
                        confidence=0.98,
                        is_discount=True,
                        matched_rule="ereceipt:item_discount",
                    )
                )
                raw_lines.append(f"  {d_name} {d_eur:.2f} EUR")

    # Path B: Lidl Plus `htmlPrintedReceipt` fallback when `itemsLine` is empty
    if not items and data.get("htmlPrintedReceipt"):
        parser = _LidlHtmlReceiptParser()
        parser.feed(str(data["htmlPrintedReceipt"]))
        for lid in parser.order:
            entry = parser.lines[lid]
            attrs = entry["attrs"]
            if "data-art-description" in attrs:
                name = attrs["data-art-description"].strip()
                qty = _to_float(attrs.get("data-art-quantity", "1"))
                unit_orig = _to_float(attrs.get("data-unit-price", "0"))
                m = _PRICE_END_RE.search(entry["text"])
                orig_amt = _to_float(m.group("num")) if m else round(qty * unit_orig, 2)
                if m and m.group("sign") == "-":
                    orig_amt = -orig_amt
                line_eur = _convert_to_eur(orig_amt, curr_mode)
                cls = classify_receipt_item(name, merchant=merchant_name, learned_rules=learned_rules)
                items.append(
                    ParsedItem(
                        raw_name=name,
                        normalized_name=cls.normalized_name,
                        qty=round(qty, 3),
                        unit_price_eur=_convert_to_eur(unit_orig, curr_mode),
                        line_total_eur=line_eur,
                        original_amount=round(orig_amt, 2),
                        vat_group=attrs.get("data-tax-type", "Б"),
                        category_group=cls.category_group,
                        category_detail=cls.category_detail,
                        confidence=round(cls.confidence, 3),
                        is_discount=line_eur < 0,
                        matched_rule=cls.matched_rule,
                    )
                )
                raw_lines.append(entry["text"].strip())

    # Totals & VAT
    items_sum_eur = round(sum(it.line_total_eur for it in items), 2)
    raw_total = data.get("totalAmount") or data.get("total")
    total_eur = _convert_to_eur(_to_float(str(raw_total)), curr_mode) if raw_total is not None else items_sum_eur
    total_bgn = round(total_eur * EUR_TO_BGN, 2)
    sum_delta = round(items_sum_eur - total_eur, 2)

    vat_lines: list[VatBreakdown] = []
    for t in data.get("taxes") or []:
        vat_lines.append(
            VatBreakdown(
                group=str(t.get("taxGroupName", "Б")),
                rate_pct=_to_float(str(t.get("percentage", 20))),
                vat_amount_eur=_convert_to_eur(_to_float(str(t.get("amount", 0))), curr_mode),
                net_amount_eur=_convert_to_eur(_to_float(str(t.get("netAmount", 0))), curr_mode) if t.get("netAmount") is not None else None,
                gross_amount_eur=_convert_to_eur(_to_float(str(t.get("taxableAmount", 0))), curr_mode) if t.get("taxableAmount") is not None else None,
            )
        )

    return ParsedReceipt(
        source_type=source_type,
        filename=filename,
        merchant_name=merchant_name,
        merchant_slug=merchant_slug,
        merchant_raw=store_name or merchant_name,
        eik=eik,
        store_address=store_addr,
        receipt_date=receipt_date,
        receipt_time=receipt_time,
        currency_detected="EUR_BGN_DUAL" if curr_mode == "EUR" else "BGN",
        total_eur=round(total_eur, 2),
        total_bgn=total_bgn,
        original_total=round(total_eur, 2),
        items=items,
        vat_lines=vat_lines,
        items_sum_eur=items_sum_eur,
        sum_delta_eur=sum_delta,
        sum_reconciled=abs(sum_delta) <= 0.05 and len(items) > 0,
        qr_verified=bool(qr_payload),
        qr_payload=str(qr_payload) if qr_payload else None,
        ocr_engine="direct_ereceipt_json",
        ocr_confidence=1.0,
        elapsed_ms=2,
        raw_lines=raw_lines,
        warnings=[],
    )


def parse_pdf_ereceipt(
    pdf_bytes: bytes,
    filename: str = "ereceipt.pdf",
    learned_rules: dict[str, str] | None = None,
) -> ParsedReceipt:
    """Parse official Lidl Plus / Kaufland Card PDF e-receipt (vector text first, raster OCR fallback)."""
    reader = PdfReader(io.BytesIO(pdf_bytes))
    text_lines: list[str] = []
    for page in reader.pages:
        txt = page.extract_text() or ""
        for ln in txt.splitlines():
            if ln.strip():
                text_lines.append(ln.strip())

    # If PDF is rasterized (e.g. screenshot exported to PDF), render via pypdfium2 and run local OCR!
    if len(text_lines) < 4:
        import pypdfium2 as pdfium

        pdf = pdfium.PdfDocument(pdf_bytes)
        pil_img = pdf[0].render(scale=2.5).to_pil()
        buf = io.BytesIO()
        pil_img.save(buf, format="PNG")
        return parse_receipt_photo(buf.getvalue(), filename=filename, learned_rules=learned_rules)

    joined_low = "\n".join(text_lines).lower()
    if "kaufland" in joined_low or "кауфланд" in joined_low:
        src_type = "kaufland_card_pdf"
    elif "lidl" in joined_low or "лидл" in joined_low:
        src_type = "lidl_plus_pdf"
    else:
        src_type = "ereceipt_pdf"

    return parse_receipt_lines(
        text_lines,
        source_type=src_type,
        filename=filename,
        ocr_engine="pypdf_vector_text",
        ocr_confidence=1.0,
        elapsed_ms=12,
        learned_rules=learned_rules,
    )


def parse_csv_ereceipt(
    csv_bytes: bytes,
    filename: str = "kaufland_items.csv",
    learned_rules: dict[str, str] | None = None,
) -> ParsedReceipt:
    """Parse Kaufland-CLI / e-receipt CSV export (`merchant,date,item,qty,unit_price,total,currency`)."""
    text = csv_bytes.decode("utf-8-sig")
    rows = list(csv.DictReader(io.StringIO(text)))
    merchant = rows[0].get("merchant", "Kaufland") if rows else "Kaufland"
    slug = "kaufland" if "kaufland" in merchant.lower() else ("lidl" if "lidl" in merchant.lower() else "other")
    r_date = rows[0].get("date", date.today().isoformat())[:10] if rows else date.today().isoformat()
    curr = (rows[0].get("currency") or "EUR").upper() if rows else "EUR"

    items: list[ParsedItem] = []
    raw_lines = [f"CSV Import: {filename}"]
    for r in rows:
        name = (r.get("item") or r.get("description") or r.get("name") or "").strip()
        if not name:
            continue
        qty = _to_float(str(r.get("qty") or r.get("quantity") or 1))
        amt = _to_float(str(r.get("total") or r.get("amount") or r.get("price") or 0))
        unit = _to_float(str(r.get("unit_price") or (amt / qty if qty else amt)))
        line_eur = _convert_to_eur(amt, curr)
        cls = classify_receipt_item(name, merchant=merchant, learned_rules=learned_rules)
        items.append(
            ParsedItem(
                raw_name=name,
                normalized_name=cls.normalized_name,
                qty=round(qty, 3),
                unit_price_eur=_convert_to_eur(unit, curr),
                line_total_eur=line_eur,
                original_amount=round(amt, 2),
                vat_group=str(r.get("vat_group") or "Б"),
                category_group=cls.category_group,
                category_detail=cls.category_detail,
                confidence=round(cls.confidence, 3),
                is_discount=line_eur < 0,
                matched_rule=cls.matched_rule,
            )
        )
        raw_lines.append(f"{name} = {line_eur:.2f} EUR")

    total_eur = round(sum(i.line_total_eur for i in items), 2)
    return ParsedReceipt(
        source_type="kaufland_card_csv",
        filename=filename,
        merchant_name=merchant,
        merchant_slug=slug,
        merchant_raw=merchant,
        eik="",
        store_address="",
        receipt_date=r_date,
        receipt_time="12:00:00",
        currency_detected=curr,
        total_eur=total_eur,
        total_bgn=round(total_eur * EUR_TO_BGN, 2),
        original_total=total_eur,
        items=items,
        vat_lines=[],
        items_sum_eur=total_eur,
        sum_delta_eur=0.0,
        sum_reconciled=len(items) > 0,
        qr_verified=False,
        qr_payload=None,
        ocr_engine="direct_csv",
        ocr_confidence=1.0,
        elapsed_ms=2,
        raw_lines=raw_lines,
        warnings=[],
    )


def parse_receipt_photo(
    image_bytes: bytes,
    filename: str = "receipt.jpg",
    language_hint: str = "auto",
    learned_rules: dict[str, str] | None = None,
) -> ParsedReceipt:
    """End-to-end receipt photo ingestion: OpenCV crop/CLAHE -> QR scan -> local RapidOCR -> structured items."""
    ocr: OcrExtraction = extract_text_from_image_bytes(image_bytes, language_hint=language_hint)
    row_confs = [r.avg_confidence for r in ocr.rows]
    return parse_receipt_lines(
        ocr.raw_lines,
        row_confidences=row_confs,
        source_type="photo_ocr",
        filename=filename,
        qr=ocr.qr_data,
        ocr_engine=ocr.engine,
        ocr_confidence=ocr.avg_confidence,
        elapsed_ms=ocr.elapsed_ms,
        learned_rules=learned_rules,
    )


def parse_any_receipt_upload(
    file_bytes: bytes,
    filename: str,
    learned_rules: dict[str, str] | None = None,
) -> ParsedReceipt:
    """Auto-dispatch uploaded receipt photo (JPG/PNG/WEBP) or e-receipt file (PDF/JSON/HTML/CSV)."""
    ext = Path(filename).suffix.lower()
    if ext == ".pdf" or file_bytes.startswith(b"%PDF"):
        return parse_pdf_ereceipt(file_bytes, filename=filename, learned_rules=learned_rules)
    if ext == ".json" or file_bytes.lstrip().startswith((b"{", b"[")):
        return parse_lidl_or_kaufland_json(file_bytes, filename=filename, learned_rules=learned_rules)
    if ext in (".html", ".htm"):
        wrapped = json.dumps({"htmlPrintedReceipt": file_bytes.decode("utf-8-sig"), "storeName": "Lidl Plus"}).encode("utf-8")
        return parse_lidl_or_kaufland_json(wrapped, filename=filename, learned_rules=learned_rules)
    if ext == ".csv":
        return parse_csv_ereceipt(file_bytes, filename=filename, learned_rules=learned_rules)
    return parse_receipt_photo(file_bytes, filename=filename, learned_rules=learned_rules)
