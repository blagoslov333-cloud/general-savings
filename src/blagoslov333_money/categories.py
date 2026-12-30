"""Canonical Bulgarian money-manager category taxonomy & abbreviated POS item classifier.

Aligned 1:1 with Blagoslov333 Offers Tracker (`ALL_CATEGORY_GROUPS`, 14 retail groups)
plus non-retail personal finance groups so both systems can merge without taxonomy drift.
"""

from __future__ import annotations

import re
from dataclasses import dataclass

# Exact 14 retail category groups shared with general-deals/src/blagoslov333/categories.py
OFFERS_CATEGORY_GROUPS: tuple[str, ...] = (
    "Плодове и зеленчуци",
    "Месо и риба",
    "Млечни и яйца",
    "Хляб и печива",
    "Основни храни",
    "Сладки и закуски",
    "Напитки и кафе",
    "Козметика и дрогерия",
    "Дом и хигиена",
    "Електроника и уреди",
    "Дом, ремонт и градина",
    "Бебе и деца",
    "Аптека и здраве",
    "Други",
)

# Additional personal finance groups (outside weekly retail brochures)
HOUSEHOLD_ONLY_GROUPS: tuple[str, ...] = (
    "Сметки и наем",
    "Транспорт и гориво",
    "Хранене навън",
    "Абонаменти и услуги",
)

ALL_MONEY_CATEGORIES: tuple[str, ...] = OFFERS_CATEGORY_GROUPS + HOUSEHOLD_ONLY_GROUPS

# Default starter monthly budget limits in EUR for a Varna personal/household budget (user-editable)
DEFAULT_MONTHLY_BUDGETS_EUR: dict[str, float] = {
    "Плодове и зеленчуци": 65.00,
    "Месо и риба": 95.00,
    "Млечни и яйца": 60.00,
    "Хляб и печива": 30.00,
    "Основни храни": 55.00,
    "Сладки и закуски": 25.00,
    "Напитки и кафе": 40.00,
    "Козметика и дрогерия": 35.00,
    "Дом и хигиена": 30.00,
    "Електроника и уреди": 40.00,
    "Дом, ремонт и градина": 35.00,
    "Бебе и деца": 20.00,
    "Аптека и здраве": 45.00,
    "Други": 30.00,
    "Сметки и наем": 220.00,
    "Транспорт и гориво": 90.00,
    "Хранене навън": 60.00,
    "Абонаменти и услуги": 35.00,
}

# Homoglyph translation tables for OCR resilience (RapidOCR mixes Latin/Cyrillic visually identical glyphs)
_LAT_TO_CYR = str.maketrans({
    "A": "А", "B": "В", "C": "С", "E": "Е", "H": "Н", "K": "К",
    "M": "М", "O": "О", "P": "Р", "T": "Т", "X": "Х",
    "a": "а", "c": "с", "e": "е", "o": "о", "p": "р", "x": "х",
})
_CYR_TO_LAT = str.maketrans({
    "А": "A", "В": "B", "С": "C", "Е": "E", "Н": "H", "К": "K",
    "М": "M", "О": "O", "Р": "P", "Т": "T", "Х": "X",
    "а": "a", "с": "c", "е": "e", "о": "o", "р": "p", "х": "x",
})


def to_cyrillic_canonical(text: str) -> str:
    """Normalize mixed OCR Latin lookalikes (A,B,C,E,H,K,M,O,P,T,X,3->З,Ь->Ъ) into clean Bulgarian Cyrillic."""
    t = (text or "").translate(_LAT_TO_CYR)
    # Fix OCR digit-for-letter confusions inside Cyrillic words (e.g., ДОМ.РО3 -> ДОМ.РОЗ, З.ЗЪБИ vs 3.ЗЪБИ, Ь vs Ъ)
    t = re.sub(r"([А-Яа-я\.])3(?=[А-Яа-я\.\s]|$)", r"\1З", t)
    t = re.sub(r"(^|[\s\.])3(?=[А-Яа-я\.])", r"\1З", t)
    t = t.replace("СЛЬНЧ", "СЛЪНЧ").replace("сльнч", "слънч").replace("ОТСТЬПК", "ОТСТЪПК")
    return t


def to_latin_canonical(text: str) -> str:
    """Normalize mixed OCR Cyrillic lookalikes into Latin for international brand matching."""
    return (text or "").translate(_CYR_TO_LAT)


# Bulgarian fiscal receipt POS abbreviations -> expanded human-readable Bulgarian tokens
BG_POS_ABBREVIATIONS: list[tuple[str, str]] = [
    (r"\bкис\.?\s*мл(?:яко)?\.?\b", "кисело мляко"),
    (r"\bпр\.?\s*мл(?:яко)?\.?\b", "прясно мляко"),
    (r"\bкр\.?\s*сир(?:ене)?\.?\b", "краве сирене"),
    (r"\bкр\.?\s*масл(?:о)?\.?\b", "краве масло"),
    (r"\bкашк\.?\b", "кашкавал"),
    (r"\bпил\.?\s*фил(?:е)?\.?\b", "пилешко филе"),
    (r"\bпил\.?\s*бут(?:че|чета)?\.?\b", "пилешки бутчета"),
    (r"\bсв\.?\s*плеш(?:ка)?\.?\b", "свинска плешка"),
    (r"\bсв\.?\s*врат\.?\b", "свински врат"),
    (r"\bсв\.?\s*бут\.?\b", "свински бут"),
    (r"\bтел\.?\s*кайма\.?\b", "телешка кайма"),
    (r"\bхл\.?\s*добр(?:уджа)?\.?\b", "хляб добруджа"),
    (r"\bхл\.?\b", "хляб"),
    (r"\bнар\.?\b", "нарязан"),
    (r"\bохл\.?\b", "охладено"),
    (r"\bзамр\.?\b", "замразено"),
    (r"\bол\.?\s*сл[ъь]нч\.?\b", "слънчогледово олио"),
    (r"\bсл[ъь]нч\.?\s*олио\b", "слънчогледово олио"),
    (r"\bтоал\.?\s*харт\.?\b", "тоалетна хартия"),
    (r"\bкухн\.?\s*рол(?:ка)?\.?\b", "кухненска ролка"),
    (r"\bпр\.?\s*пране\b", "препарат за пране"),
    (r"\bпреп\.?\s*съд(?:ове)?\.?\b", "препарат за съдове"),
    (r"\bп\.?\s*зъби\b", "паста за зъби"),
    (r"\bпаста\s*[з3]\.?\s*зъби\b", "паста за зъби"),
    (r"\bч\.?\s*зъби\b", "четка за зъби"),
    (r"\bдуш\s*г\.?\b", "душ гел"),
    (r"\bшамп\.?\b", "шампоан"),
    (r"\bде[з3]\.?\b", "дезодорант"),
    (r"\bмин\.?\s*вода\b", "минерална вода"),
    (r"\bгаз\.?\s*вода\b", "газирана вода"),
    (r"\bкаф\.?\s*мляно\b", "мляно кафе"),
    (r"\bкаф\.?\s*зърна\b", "кафе на зърна"),
    (r"\bшок\.?\b", "шоколад"),
    (r"\bбискв\.?\b", "бисквити"),
    (r"\bдом\.?\s*ро[з3](?:ов|ови)?\.?\b", "розови домати"),
    (r"\bкраст\.?\b", "краставици"),
    (r"\bкарт\.?\b", "картофи"),
    (r"\bбан\.?(?=\s|$|\d)", "банани"),
    (r"\bяб\.?\b", "ябълки"),
    (r"\bтабл\.?\b", "таблетки"),
    (r"\bкапс\.?\b", "капсули"),
    (r"\bвит\.?\b", "витамини"),
    (r"\bторб(?:ичка)?\b", "торбичка"),
]

# Rule table: (category_group, detail_label, keyword_patterns)
# Ordered from most specific (pharmacy, baby, electronics, hygiene, cosmetics) to grocery food groups.
CATEGORY_RULES: list[tuple[str, str, tuple[str, ...]]] = [
    (
        "Аптека и здраве",
        "Лекарства и добавки",
        (
            "нурофен", "nurofen", "парацетамол", "ибупрофен", "аспирин", "аналгин",
            "витамин", "магнезий", "магнерич", "стрепсилс", "тантум", "ношпа",
            "пробиотик", "олинт", "отривин", "сироп за кашлица", "лейкопласт",
            "термометър", "аптека", "спрей за нос", "спрей за гърло", "антибиотик",
            "обезболяв", "мелатонин", "омега 3", "цинк ", "цинк+",
        ),
    ),
    (
        "Бебе и деца",
        "Бебешки стоки",
        (
            "памперс", "pampers", "пелени", "бебешк", "мокри кърп", "пюре ", "каша беб",
            "адаптирано мляко", "aptamil", "hipp", "bebelan", "nan optipro",
        ),
    ),
    (
        "Електроника и уреди",
        "Техника и уреди",
        (
            "телевизор", "смартфон", "лаптоп", "кабел usb", "зарядно", "батерии",
            "слушалки", "монитор", "мишка", "клавиатура", "прахосмукачка", "кафемашина",
            "микровълнова", "air fryer", "еър фрайър", "флашка", "sd карта", "разклонител",
        ),
    ),
    (
        "Дом, ремонт и градина",
        "Дом и ремонт",
        (
            "led ", "крушка", "плафон", "инструмент", "бормашина", "лепило", "боя ",
            "тиган", "тенджер", "чаша ", "чиния", "кърпа ", "възглавниц", "одеяло",
            "свещ", "саксия", "почва", "маркуч", "houtcorrectiestift", "schlafover",
            "торбичка", "пакет", "плик ",
        ),
    ),
    (
        "Козметика и дрогерия",
        "Козметика и лична грижа",
        (
            "шампоан", "балсам", "душ гел", "сапун", "паста за зъби", "четка за зъби",
            "parodontax", "colgate", "sensodyne", "oral-b", "дезодорант", "антиперспирант",
            "крем за", "лосион", "серум", "мицеларна", "парфюм", "самобръснач",
            "пяна за бръсн", "nivea", "dove", "balea", "alverde", "rexona", "garnier",
            "козмети", "тампон", "превръзки", "кърпички носни", "клечки за уши",
        ),
    ),
    (
        "Дом и хигиена",
        "Битова химия и хартия",
        (
            "тоалетна хартия", "кухненска ролка", "кухненска хартия", "салфетки",
            "препарат за пране", "прах за пране", "капсули за пране", "гел за пране",
            "омекотител", "препарат за съдове", "таблетки за съдомиял", "fairy", "finish",
            "persil", "ariel", "lenor", "somat", "domestos", "белина", "обезмаслител",
            "гъба за съдове", "торби за смет", "чували за смет", "фолио", "хартия за печене",
            "zewa", "emeka", "milfey", "медикс", "medix", "sano", "cilit",
        ),
    ),
    (
        "Месо и риба",
        "Месо, колбаси и риба",
        (
            "пилеш", "пиле ", "свинск", "телешк", "говежд", "агнешк", "пуешк",
            "кайма", "филе", "бутче", "плешка", "врат ", "ребра", "кюфте", "кебапч",
            "надениц", "кренвирш", "салам", "шунка", "луканка", "суджук", "пастърма",
            "бекон", "прошуто", "сьомга", "скумрия", "пъстърва", "ципура", "лаврак",
            "риба ", "рибно", "тон консерв", "скариди", "херинга", "kalkoenfilet",
            "колбас", "тандем", "орехите", "кфм", "градус",
        ),
    ),
    (
        "Млечни и яйца",
        "Млечни продукти и яйца",
        (
            "кисело мляко", "прясно мляко", "мляко", "сирене", "кашкавал", "краве масло",
            "масло ", "извара", "сметана", "яйца", "моцарела", "крема сирене", "айрян",
            "йогурт", "кефир", "скир", "skyr", "пармезан", "гауда", "едам", "бри ",
            "чедър", "маскарпоне", "верея", "олимпус", "маджаров", "боженци", "елена",
            "президент", "president", "сир ", "сиркг", "cupkr", "cиpkr", "cipk", "брі", "merbpi",
        ),
    ),
    (
        "Плодове и зеленчуци",
        "Свежи плодове и зеленчуци",
        (
            "домат", "краставиц", "картоф", "лук ", "морков", "зеле ", "пипер",
            "чушк", "тиквички", "патладжан", "чесън", "гъби", "печурк", "салата",
            "маруля", "спанак", "рукола", "броколи", "карфиол", "маслин", "авокадо",
            "банан", "ябълк", "портокал", "мандарин", "лимон", "грейпфрут", "круш",
            "грозде", "прасков", "кайсии", "ягоди", "малини", "боровин", "диня",
            "пъпеш", "киви", "нар ", "cherrytomaten", "tomaten", "oliven", "erbsen",
            "gemüsemais", "mais", "mandarijnen", "appel",
        ),
    ),
    (
        "Хляб и печива",
        "Хляб и пекарна",
        (
            "хляб", "добруджа", "багета", "земел", "питка", "баница", "баничк",
            "кифла", "погача", "кори за баница", "франзела", "хлебче", "тост ",
            "тортила", "лаваш", "milchbrötchen", "brötchen", "brood", "meergranen",
            "croissant", "carre raisin", "bake-off", "симид", "добруджан",
        ),
    ),
    (
        "Основни храни",
        "Основни храни и консерви",
        (
            "олио", "зехтин", "брашно", "ориз", "боб ", "леща", "нахут", "захар",
            "сол ", "спагети", "макарони", "паста ", "юфка", "кус кус", "лютеница",
            "оцет", "кетчуп", "майонеза", "горчица", "сос ", "консерв", "доматено пюре",
            "грах ", "царевица", "мед ", "овесени ядки", "мюсли", "мармалад", "сладко",
            "appelstroop", "конфитюр", "подправк", "бульон",
        ),
    ),
    (
        "Сладки и закуски",
        "Сладки, снаксове и ядки",
        (
            "шоколад", "milka", "милка", "lindt", "своге", "вафл", "бисквит", "бонбон",
            "кроасан", "7days", "чипс", "lays", "ruffles", "солети", "крекери",
            "ядки", "бадем", "орех", "кашу", "фъстъц", "слънчоглед семки", "пуканки",
            "торта", "кекс", "сладолед", "халва", "локум", "десерт", "батон",
            "snickers", "snic", "twix", "mars", "kitkat", "oreo", "chips", "каракум",
            "шарм", "паприка",
        ),
    ),
    (
        "Напитки и кафе",
        "Напитки, кафе и чай",
        (
            "кафе", "еспресо", "lavazza", "jacobs", "tchibo", "nescafe", "maccof",
            "чай ", "вода ", "минерална", "изворна", "девин", "горна баня", "банкя",
            "бира", "загорка", "каменица", "шуменско", "пиринско", "heineken", "stella",
            "вино", "ракия", "уиски", "водка", "сок ", "нектар", "cappy", " кола",
            "coca-cola", "кока-кола", "pepsi", "fanta", "sprite", "швепс", "schweppes",
            "газирана", "енергийна", "red bull", "комбуча", "студен чай",
        ),
    ),
    (
        "Транспорт и гориво",
        "Гориво и транспорт",
        (
            "бензин", "дизел", "гориво", "газ пропан", "лукойл", "omv", "shell",
            "еко българия", "паркинг", "винетка", "градски транспорт", "билет ",
        ),
    ),
    (
        "Хранене навън",
        "Ресторанти и кафенета",
        (
            "ресторант", "пицария", "дюнер", "бургер", "кафене", "бар ", "доставка храна",
            "glovo", "takeaway", "happy bar",
        ),
    ),
    (
        "Сметки и наем",
        "Битови сметки и наем",
        (
            "енерго-про", "вик варна", "топлофикация", "наем ", "ток ", "вода сметка",
            "интернет", "а1 българия", "vivacom", "yettel",
        ),
    ),
    (
        "Абонаменти и услуги",
        "Абонаменти и дигитални услуги",
        (
            "абонамент", "netflix", "spotify", "youtube", "google one", "icloud",
            "фитнес", "застраховка",
        ),
    ),
]


@dataclass(frozen=True)
class ClassificationResult:
    category_group: str
    category_detail: str
    normalized_name: str
    confidence: float
    matched_rule: str


def normalize_pos_item_name(raw_name: str) -> str:
    """Expand common Bulgarian thermal-receipt abbreviations into readable canonical text."""
    text = (raw_name or "").strip()
    text = re.sub(r"\s+", " ", text)
    # Strip trailing barcode / SKU numbers like 0301558 or 8-digit codes when normalizing for matching
    cleaned = re.sub(r"\b\d{6,14}\b", "", text).strip()
    # Canonicalize mixed OCR Latin/Cyrillic homoglyphs when text contains Cyrillic OR is a short BG abbrev
    cyr_view = to_cyrillic_canonical(cleaned).lower()
    expanded = cyr_view
    for pat, repl in BG_POS_ABBREVIATIONS:
        expanded = re.sub(pat, repl, expanded, flags=re.IGNORECASE)
    expanded = re.sub(r"\s+", " ", expanded).strip()
    return expanded or cyr_view


def classify_receipt_item(
    raw_name: str,
    merchant: str = "",
    learned_rules: dict[str, str] | None = None,
) -> ClassificationResult:
    """Classify a single abbreviated POS item into the canonical Blagoslov333 category taxonomy.

    Priority:
    1. User-confirmed learned correction rules (from manual correction fallback).
    2. Expanded Bulgarian + multi-language POS keyword rules (homoglyph-resilient).
    3. Merchant-level contextual fallback (e.g., DM/Lilly -> Козметика и дрогерия, Pharmacy -> Аптека).
    """
    norm = normalize_pos_item_name(raw_name)
    raw_low = (raw_name or "").lower().strip()
    lat_low = to_latin_canonical(raw_name).lower().strip()
    cyr_low = to_cyrillic_canonical(raw_name).lower().strip()
    merchant_low = to_cyrillic_canonical(merchant or "").lower()

    # 1. User learned rules (exact normalized substring or token match)
    if learned_rules:
        for pattern, target_cat in learned_rules.items():
            p_low = pattern.lower().strip()
            if p_low and (p_low in norm or p_low in raw_low or p_low in cyr_low):
                return ClassificationResult(
                    category_group=target_cat,
                    category_detail="Потребителско правило",
                    normalized_name=norm,
                    confidence=0.99,
                    matched_rule=f"learned:{p_low}",
                )

    # 2. Discount / loyalty adjustment lines handled gracefully
    disc_hay = f" {norm} {raw_low} {lat_low} {cyr_low} "
    if any(k in disc_hay for k in ("отстъпка", "отстьпка", "намаление", "купон", "lidl plus", "kaufland card", "billa card", "korting", "rabatt", "знижка", "otctb", "otst")):
        return ClassificationResult(
            category_group="Други",
            category_detail="Отстъпка по карта / купон",
            normalized_name=norm,
            confidence=0.95,
            matched_rule="discount_line",
        )

    # 3. Keyword rules over Cyrillic-canonical, Latin-canonical, and raw views
    haystack = f" {norm} {cyr_low} {lat_low} {raw_low} "
    for grp, detail, keywords in CATEGORY_RULES:
        for kw in keywords:
            if kw in haystack:
                return ClassificationResult(
                    category_group=grp,
                    category_detail=detail,
                    normalized_name=norm,
                    confidence=0.92,
                    matched_rule=f"kw:{kw.strip()}",
                )

    # 4. Merchant-context fallback for heavily abbreviated or degraded POS strings
    if any(m in merchant_low for m in ("аптека", "pharmacy", "sopharmacy", "марешки", "субра", "гален", "36.6")):
        return ClassificationResult("Аптека и здраве", "Аптека (контекст)", norm, 0.78, "merchant:pharmacy")
    if any(m in merchant_low for m in ("dm ", "дм ", "drogerie", "lilly", "лили")):
        return ClassificationResult("Козметика и дрогерия", "Дрогерия (контекст)", norm, 0.75, "merchant:drugstore")
    if any(m in merchant_low for m in ("technopolis", "технополис", "technomarket", "техномаркет", "zora", "зора")):
        return ClassificationResult("Електроника и уреди", "Техника (контекст)", norm, 0.78, "merchant:electronics")
    if any(m in merchant_low for m in ("praktiker", "практикер", "bricolage", "бриколаж", "bauhaus", "ikea", "икеа")):
        return ClassificationResult("Дом, ремонт и градина", "Дом и ремонт (контекст)", norm, 0.75, "merchant:diy")
    if any(m in merchant_low for m in ("omv", "shell", "lukoil", "лукойл", "eko ", "петрол")):
        return ClassificationResult("Транспорт и гориво", "Бензиностанция (контекст)", norm, 0.80, "merchant:fuel")

    return ClassificationResult("Други", "Некатегоризиран артикул (за преглед)", norm, 0.40, "fallback:other")


def is_offers_trackable_category(category_group: str) -> bool:
    """Return True if category maps directly to the Blagoslov333 Offers Tracker."""
    return category_group in OFFERS_CATEGORY_GROUPS and category_group != "Други"
