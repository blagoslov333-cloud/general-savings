package com.blagoslov333.money.parser

import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.domain.CategoryClassifier
import com.blagoslov333.money.domain.CurrencyConverter
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.util.regex.Pattern
import kotlin.math.abs
import kotlin.math.roundToLong

object ReceiptParser {

    // Historical reference rate strictly for non-EUR/BGN wild benchmark receipts (Wikimedia UA Silpo photo)
    private const val UAH_TO_EUR_REF: Double = 1.0 / 45.0

    private data class MerchantRule(val keywords: List<String>, val name: String, val slug: String)

    private val MERCHANT_CANONICAL: List<MerchantRule> = listOf(
        MerchantRule(listOf("лидл", "lidl"), "Lidl", "lidl"),
        MerchantRule(listOf("кауфланд", "kaufland"), "Kaufland", "kaufland"),
        MerchantRule(listOf("билла", "billa"), "Billa", "billa"),
        MerchantRule(listOf("фантастико", "fantastico"), "Fantastico", "fantastico"),
        MerchantRule(listOf("бурлекс", "цба", "cba", "burlex"), "Бурлекс / CBA", "burlex"),
        MerchantRule(listOf("булмаг", "bulmag", "трънчев"), "BulMag", "bulmag"),
        MerchantRule(listOf("т маркет", "t market", "максима българия"), "T Market", "tmarket"),
        MerchantRule(listOf("метро", "metro"), "Metro", "metro"),
        MerchantRule(listOf("дм българия", "dm drogerie", "dm българия", "дм дрогери"), "dm drogerie markt", "dm"),
        MerchantRule(listOf("лили дрогери", "lilly"), "Lilly Drogerie", "lilly"),
        MerchantRule(listOf("технополис", "technopolis"), "Technopolis", "technopolis"),
        MerchantRule(listOf("практикер", "praktiker"), "Praktiker", "praktiker"),
        MerchantRule(listOf("техномаркет", "technomarket"), "Technomarket", "technomarket"),
        MerchantRule(listOf("зора", "zora"), "Zora", "zora"),
        MerchantRule(listOf("аптека", "субра", "sopharmacy", "марешки", "гален", "36.6"), "Аптека", "pharmacy"),
        MerchantRule(listOf("сільпо", "сильпо", "стльпо", "silpo"), "Silpo (UA)", "silpo"),
    )

    private val STOP_LINE_KEYWORDS = listOf(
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

    private val DISCOUNT_LINE_KEYWORDS = listOf(
        "отстъпка", "намаление", "купон", "lidl plus", "kaufland card", "k-card",
        "billa card", "korting", "rabatt", "discount", "акция -",
    )

    private val HEADER_NOISE_KEYWORDS = listOf(
        "еоод", "оод", "еад", "ад ", "кд", "тов ", "гр.", "ул.", "бул.", "ж.к.", "жк ",
        "еик", "булстат", "зздс", "ин по ддс", "bg1", "bg2", "обект", "магазин",
        "каса ", "касиер", "оператор", "чек n", "omschrijving", "артикул", "наименование",
        "ед. цена", "стойност", "emsstraße", "pinksterstraat", "aurich", "veendam",
        "гвардиськ", "черниг", "черніг", "варна", "софия", "пловдив", "бургас",
    )

    private val ITEM_KEEP_KEYWORDS = listOf(
        "хляб", "мляко", "сирене", "филе", "домат", "торб", "пакет", "бира", "вода", "кайма",
    )

    private fun uPattern(raw: String): Pattern =
        Pattern.compile(raw, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE or Pattern.UNICODE_CHARACTER_CLASS)

    private val PRICE_END_RE = uPattern(
        "(?<sign>-?)\\s*(?<num>\\d{1,5}[.,]\\d{2})\\s*(?<curr>EUR|BGN|€|лв\\.?|грн\\.?|ГРН)?\\s*(?<vat>[АБВГДабвгдABCD])?\\.?\\s*$"
    )
    private val QTY_PRICE_RE = uPattern(
        "(?<qty>\\d+(?:[.,]\\d{1,3})?)\\s*(?:кг|kg|бр\\.?|pcs|л|l)?\\s*[xх×*]\\s*(?<unit>\\d+(?:[.,]\\d{2,3}))"
    )
    private val DATE_RE = Pattern.compile("\\b(\\d{2})[.\\-/](\\d{2})[.\\-/](\\d{2,4})\\b")
    private val TIME_RE = Pattern.compile("\\b(\\d{2}:\\d{2}(?::\\d{2})?)\\b")
    private val EIK_RE = uPattern("(?:ЕИК|БУЛСТАТ|EIK|ИН\\s*ПО\\s*ДДС|BG)\\s*[:№#]?\\s*(?:BG)?(\\d{9,13})\\b")
    private val NUM_MONEY_RE = Pattern.compile("-?\\d{1,5}[.,]\\d{2}\\b")
    private val PCT_RE = Pattern.compile("(\\d{1,2}(?:[.,]\\d{1,2})?)\\s*%")
    private val VAT_GRP_RE = uPattern("\\b([АБВГA-D])\\b")
    private val VAT_START_RE = uPattern("^\\s*[абвгa-d]\\s+\\d{1,2}\\s*%")
    private val PHONE_RE = uPattern("\\bтел\\.?\\s*[:№]?\\s*[+0-9]{4,}")
    private val SEP_RE = Pattern.compile("^[-=_*.\\s#:]{3,}$")
    private val ONLY_DIGITS_PUNCT_RE = Pattern.compile("^[\\d\\s\\-.:/]+$")
    private val OCR_ZERO_RE = uPattern("(?<![А-Яа-яA-Za-z])[Оо]([.,]\\d{2})\\b")
    private val COMMA_SPACE_RE = Pattern.compile("(\\d),\\s+(\\d{2})\\b")
    private val DOT_SPACE_RE = Pattern.compile("(\\d)\\.\\s+(\\d{2})\\b")
    private val ALPHA3_RE = uPattern("[А-Яа-яA-Za-z]{3,}")
    private val ALPHA2_RE = uPattern("[А-Яа-яA-Za-z]{2,}")
    private val CURRENCY_HEADER_ONLY_RE = uPattern("^(EUR|BGN|ЛВ\\.?|ГРН\\.?|OMSCHRIJVING|АРТИКУЛ)$")
    private val HTML_SPAN_RE = Pattern.compile("<span([^>]*)>(.*?)</span>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
    private val HTML_ATTR_RE = Pattern.compile("([a-zA-Z0-9_-]+)\\s*=\\s*\"([^\"]*)\"")

    private fun parseDouble(raw: String): Double =
        raw.trim().replace(" ", "").replace(",", ".").toDouble()

    private fun convertToEurCents(amount: Double, currencyDetected: String): Long =
        when (currencyDetected) {
            "BGN", "BGN_EUR_DUAL" -> CurrencyConverter.bgnToEurCents(BigDecimal.valueOf(amount))
            "UAH" -> (amount * UAH_TO_EUR_REF * 100.0).roundToLong()
            else -> BigDecimal.valueOf(amount).multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).longValueExact()
        }

    private fun detectMerchant(lines: List<String>): Triple<String, String, String> {
        val header = lines.take(7).joinToString(" | ")
        val low = header.lowercase()
        val cyrLow = CategoryClassifier.toCyrillicCanonical(header).lowercase()
        for (rule in MERCHANT_CANONICAL) {
            if (rule.keywords.any { low.contains(it) || cyrLow.contains(it) }) {
                val raw = lines.firstOrNull()?.trim() ?: rule.name
                return Triple(rule.name, rule.slug, raw)
            }
        }
        for (ln in lines.take(4)) {
            val t = ln.trim()
            if (t.length >= 3 && !ONLY_DIGITS_PUNCT_RE.matcher(t).matches()) {
                return Triple(t.take(48), "other", t)
            }
        }
        return Triple("Неразпознат търговец", "other", "")
    }

    private fun detectCurrency(lines: List<String>): String {
        val joined = lines.joinToString("\n").lowercase()
        val cyrJoined = CategoryClassifier.toCyrillicCanonical(joined).lowercase()
        val hasEur = listOf("eur", "€", "евро").any { joined.contains(it) }
        val hasBgn = listOf("bgn", "лв.", "лв ", "лева").any { joined.contains(it) }
        val hasUah = listOf("грн", "гph", "uah").any { joined.contains(it) || cyrJoined.contains(it) }
        if (hasUah && !hasEur) return "UAH"
        if (hasEur && hasBgn) {
            val eurPos = joined.indexOf("eur")
            val bgnPos = joined.indexOf("bgn")
            if (joined.contains("2026") || joined.contains("2027") || (eurPos != -1 && (bgnPos == -1 || eurPos <= bgnPos))) {
                return "EUR_BGN_DUAL"
            }
            return "BGN_EUR_DUAL"
        }
        if (hasEur) return "EUR"
        if (hasBgn) return "BGN"
        return "EUR"
    }

    private fun parseDateTime(lines: List<String>, qr: NraQrData?): Pair<LocalDate, String> {
        if (qr != null) return qr.date to qr.time
        val joined = lines.joinToString("\n")
        var dt = LocalDate.of(2026, 12, 30)
        val dm = DATE_RE.matcher(joined)
        while (dm.find()) {
            val d = dm.group(1).toInt()
            val mo = dm.group(2).toInt()
            var y = dm.group(3).toInt()
            if (y < 100) y += 2000
            if (y in 2015..2035 && mo in 1..12 && d in 1..31) {
                val candidate = runCatching { LocalDate.of(y, mo, d) }.getOrNull()
                if (candidate != null) {
                    dt = candidate
                    break
                }
            }
        }
        val tmMatcher = TIME_RE.matcher(joined)
        val tm = if (tmMatcher.find()) {
            val t = tmMatcher.group(1)
            if (t.length == 8) t else "$t:00"
        } else {
            "12:00:00"
        }
        return dt to tm
    }

    private fun cleanOcrNumericGlitches(line: String): String {
        var s = OCR_ZERO_RE.matcher(line).replaceAll("0$1")
        s = COMMA_SPACE_RE.matcher(s).replaceAll("$1,$2")
        s = DOT_SPACE_RE.matcher(s).replaceAll("$1.$2")
        s = s.replace("—", "-").replace("–", "-").replace("−", "-")
        return s
    }

    private fun isStopLine(line: String): Boolean {
        val cyrLow = CategoryClassifier.toCyrillicCanonical(line).lowercase()
        val latLow = CategoryClassifier.toLatinCanonical(line).lowercase()
        if (STOP_LINE_KEYWORDS.any { cyrLow.contains(it) || latLow.contains(it) }) {
            if (DISCOUNT_LINE_KEYWORDS.any { cyrLow.contains(it) || latLow.contains(it) } && line.contains("-")) {
                return false
            }
            return true
        }
        return false
    }

    private fun isHeaderNoise(line: String): Boolean {
        val cyrLow = CategoryClassifier.toCyrillicCanonical(line).lowercase()
        val latLow = CategoryClassifier.toLatinCanonical(line).lowercase()
        if (PHONE_RE.matcher(cyrLow).find()) return true
        if (HEADER_NOISE_KEYWORDS.any { cyrLow.contains(it) || latLow.contains(it) }) {
            if (ITEM_KEEP_KEYWORDS.any { cyrLow.contains(it) }) return false
            return true
        }
        return false
    }

    private fun extractTotalsAndVat(
        lines: List<String>,
        currencyDetected: String,
        qr: NraQrData?,
    ): Pair<Long?, List<VatBreakdown>> {
        var totalEurCents: Long? = null
        var totalBgnVal: BigDecimal? = null
        val vatLines = mutableListOf<VatBreakdown>()

        val totalKeywords = listOf(
            "обща сума", "общо за плащане", "сума за плащане", "общо eur", "общо bgn",
            "общо ", "всичко", "zu zahlen", "te betalen", "сума ", "cyma ", "total",
        )
        val totalExclusions = listOf("междинна", "отстъпка", "спестено", "ддс")

        for (ln in lines) {
            val low = CategoryClassifier.toCyrillicCanonical(ln).lowercase()
            val latLow = CategoryClassifier.toLatinCanonical(ln).lowercase()
            val nums = mutableListOf<String>()
            val nm = NUM_MONEY_RE.matcher(ln)
            while (nm.find()) nums.add(nm.group())

            if (totalKeywords.any { low.contains(it) || latLow.contains(it) } && totalExclusions.none { low.contains(it) }) {
                if (nums.isNotEmpty()) {
                    val lastNumStr = nums.last().replace(',', '.').removePrefix("-")
                    val valDouble = lastNumStr.toDouble()
                    when {
                        latLow.contains("bgn") || low.contains("лв") || low.contains("изписване в лева") -> {
                            if (totalBgnVal == null) totalBgnVal = BigDecimal(lastNumStr)
                        }
                        latLow.contains("eur") || low.contains("€") -> {
                            if (totalEurCents == null) totalEurCents = CurrencyConverter.eurDecimalToCents(BigDecimal(lastNumStr))
                        }
                        else -> {
                            if (totalEurCents == null) totalEurCents = convertToEurCents(valDouble, currencyDetected)
                        }
                    }
                }
            } else if ((low.contains("изписване в лева") || low.contains("равностойност")) && nums.isNotEmpty()) {
                if (totalBgnVal == null) totalBgnVal = BigDecimal(nums.last().replace(',', '.').removePrefix("-"))
            }

            if (listOf("ддс", "пдв", "пдва", "mwst", "btw").any { low.contains(it) } || VAT_START_RE.matcher(low).find()) {
                val pctM = PCT_RE.matcher(ln)
                if (pctM.find() && nums.isNotEmpty()) {
                    val rate = parseDouble(pctM.group(1))
                    if (rate in setOf(0.0, 7.0, 9.0, 19.0, 20.0, 21.0)) {
                        val grpM = VAT_GRP_RE.matcher(ln)
                        val grp = if (grpM.find()) grpM.group(1).uppercase() else if (rate == 20.0) "Б" else "А"
                        val afterPct = ln.substring(pctM.end())
                        val afterNums = mutableListOf<Double>()
                        val anm = NUM_MONEY_RE.matcher(afterPct)
                        while (anm.find()) afterNums.add(abs(parseDouble(anm.group())))
                        if (afterNums.isNotEmpty() && vatLines.none { it.group == grp && abs(it.ratePct - rate) < 0.01 }) {
                            vatLines.add(
                                VatBreakdown(
                                    group = grp,
                                    ratePct = rate,
                                    vatAmountCents = convertToEurCents(afterNums[0], currencyDetected),
                                    netAmountCents = afterNums.getOrNull(1)?.let { convertToEurCents(it, currencyDetected) },
                                    grossAmountCents = afterNums.getOrNull(2)?.let { convertToEurCents(it, currencyDetected) },
                                )
                            )
                        }
                    }
                }
            }
        }

        if (totalEurCents == null && totalBgnVal != null) {
            totalEurCents = CurrencyConverter.bgnToEurCents(totalBgnVal)
        }
        if (totalEurCents == null && qr != null) {
            totalEurCents = NraQrParser.resolveTotalEurCents(qr, lines)
        }
        return totalEurCents to vatLines
    }

    fun parseOcrRows(
        rows: List<RawOcrRow>,
        qrPayload: String? = null,
        sourceType: String = "photo_ocr",
        fileName: String = "receipt",
        learnedRules: Map<String, Category> = emptyMap(),
    ): ParsedReceipt {
        val cleanRows = rows
            .map { RawOcrRow(cleanOcrNumericGlitches(it.text.trim()), it.confidence) }
            .filter { it.text.isNotEmpty() }
        val cleanLines = cleanRows.map { it.text }
        val qr = NraQrParser.parse(qrPayload)

        val (merchantName, merchantSlug, merchantRaw) = detectMerchant(cleanLines)
        val currencyDetected = detectCurrency(cleanLines)
        val (receiptDate, receiptTime) = parseDateTime(cleanLines, qr)

        var eik = ""
        var storeAddress = ""
        for (ln in cleanLines.take(10)) {
            if (eik.isEmpty()) {
                val em = EIK_RE.matcher(ln)
                if (em.find()) eik = em.group(1)
            }
            if (storeAddress.isEmpty() && listOf("гр.", "бул.", "ул.", "ж.к.", "варна", "софия", "emsstraße", "pinksterstraat").any { ln.lowercase().contains(it) }) {
                storeAddress = ln
            }
        }

        val (extractedTotalCents, vatLines) = extractTotalsAndVat(cleanLines, currencyDetected, qr)

        val items = mutableListOf<ParsedLineItem>()
        var pendingName: String? = null
        var pendingQty = 1.0
        var pendingUnitOrig: Double? = null
        var pendingConf = 1.0

        val trimChars = charArrayOf(' ', '.', '-', ':', '|', '*', '#')

        for ((idx, row) in cleanRows.withIndex()) {
            val ln = row.text
            val low = ln.lowercase()
            val conf = row.confidence

            if (idx >= 2 && isStopLine(ln)) {
                val cyrLow = CategoryClassifier.toCyrillicCanonical(ln).lowercase()
                if (items.isNotEmpty() || listOf("обща сума", "zu zahlen", "te betalen", "сума ", "cyma ").any { cyrLow.contains(it) || low.contains(it) }) {
                    break
                }
                continue
            }

            if (SEP_RE.matcher(ln).matches()) continue
            val priceM = PRICE_END_RE.matcher(ln)
            val hasPrice = priceM.find()
            if (idx < 5 && isHeaderNoise(ln) && !hasPrice) continue

            val qtyM = QTY_PRICE_RE.matcher(ln)
            val hasQty = qtyM.find()

            // Case 1: Standalone qty x unit_price line (also when priceM only matched the trailing unit price inside qtyM)
            val isStandaloneQty = hasQty && (!hasPrice || qtyM.end() > priceM.start())
            if (isStandaloneQty) {
                val qtyVal = parseDouble(qtyM.group("qty"))
                val unitVal = parseDouble(qtyM.group("unit"))
                if (pendingName != null) {
                    pendingQty = qtyVal
                    pendingUnitOrig = unitVal
                } else if (items.isNotEmpty()) {
                    val prev = items.last()
                    val expectedCents = convertToEurCents(qtyVal * unitVal, currencyDetected)
                    if (abs(expectedCents - abs(prev.lineTotalCents)) <= 3L) {
                        items[items.lastIndex] = prev.copy(
                            qty = qtyVal,
                            unitPriceCents = convertToEurCents(unitVal, currencyDetected),
                        )
                    }
                }
                continue
            }

            // Case 2: Line ending with a monetary price
            if (hasPrice) {
                val sign = if (priceM.group("sign") == "-") -1.0 else 1.0
                var origAmt = sign * parseDouble(priceM.group("num"))
                val vatGrp = (priceM.group("vat") ?: "Б").uppercase()
                var leftPart = ln.substring(0, priceM.start()).trim(*trimChars)

                var qty = pendingQty
                var unitOrig = pendingUnitOrig
                if (hasQty && qtyM.end() <= priceM.start()) {
                    qty = parseDouble(qtyM.group("qty"))
                    unitOrig = parseDouble(qtyM.group("unit"))
                    leftPart = (ln.substring(0, qtyM.start()) + " " + ln.substring(qtyM.end(), priceM.start())).trim(*trimChars)
                }

                val rawName: String
                val itemConf: Double
                when {
                    leftPart.isEmpty() && pendingName != null -> {
                        rawName = pendingName
                        itemConf = minOf(conf, pendingConf)
                    }
                    pendingName != null && leftPart.length <= 3 -> {
                        rawName = pendingName
                        itemConf = minOf(conf, pendingConf)
                    }
                    pendingName != null && hasQty && !ALPHA3_RE.matcher(leftPart).find() -> {
                        rawName = pendingName
                        itemConf = minOf(conf, pendingConf)
                    }
                    else -> {
                        rawName = leftPart.ifEmpty { "Артикул" }
                        itemConf = conf
                    }
                }

                pendingName = null
                pendingQty = 1.0
                pendingUnitOrig = null

                val rawLow = CategoryClassifier.toCyrillicCanonical(rawName).lowercase()
                val rawLatLow = CategoryClassifier.toLatinCanonical(rawName).lowercase()
                if (isHeaderNoise(rawName) && DISCOUNT_LINE_KEYWORDS.none { rawLow.contains(it) || rawLatLow.contains(it) }) {
                    continue
                }
                if (abs(origAmt) > 2500.0 || abs(origAmt) == 0.0) continue

                val isDisc = origAmt < 0.0 || DISCOUNT_LINE_KEYWORDS.any { rawLow.contains(it) || rawLatLow.contains(it) }
                if (isDisc && origAmt > 0.0 && listOf("отстъпка", "намаление", "korting", "rabatt", "купон").any { rawLow.contains(it) || rawLatLow.contains(it) }) {
                    origAmt = -origAmt
                }

                val lineCents = convertToEurCents(origAmt, currencyDetected)
                val unitCents = when {
                    unitOrig != null -> convertToEurCents(unitOrig, currencyDetected)
                    qty > 0.0 -> (abs(lineCents).toDouble() / qty).roundToLong()
                    else -> abs(lineCents)
                }

                val cls = CategoryClassifier.classify(rawName, merchant = merchantName, learnedRules = learnedRules)
                items.add(
                    ParsedLineItem(
                        rawName = rawName,
                        normalizedName = cls.normalizedName,
                        qty = (qty * 1000.0).roundToLong() / 1000.0,
                        unitPriceCents = unitCents,
                        lineTotalCents = lineCents,
                        vatGroup = vatGrp,
                        category = cls.category,
                        categoryDetail = cls.categoryDetail,
                        confidence = minOf(itemConf, cls.confidence),
                        isDiscount = isDisc,
                        isSyntheticAdjustment = false,
                        matchedRule = cls.matchedRule,
                    )
                )
                continue
            }

            // Case 3: Pure text line (item name preceding qty/price on next row)
            if (idx >= 1 && !isHeaderNoise(ln) && ALPHA2_RE.matcher(ln).find()) {
                if (!CURRENCY_HEADER_ONLY_RE.matcher(ln).matches()) {
                    pendingName = ln.trim(*trimChars)
                    pendingQty = 1.0
                    pendingUnitOrig = null
                    pendingConf = conf
                }
            }
        }

        val rawItemsSumCents = items.sumOf { it.lineTotalCents }
        var totalCents = extractedTotalCents ?: rawItemsSumCents
        val warnings = mutableListOf<String>()

        var qrVerified = false
        if (qr != null) {
            val qrEurCents = NraQrParser.resolveTotalEurCents(qr, cleanLines)
            if (abs(qrEurCents - totalCents) <= 3L) {
                qrVerified = true
            } else {
                warnings.add("НАП QR сума се различава от OCR общо — приета е QR сумата.")
                totalCents = qrEurCents
                qrVerified = true
            }
        }

        val sumDeltaCents = rawItemsSumCents - totalCents
        val sumReconciled = abs(sumDeltaCents) <= 5L && items.isNotEmpty()

        // Explicit amber "Неразчетена разлика" row whenever |sum - total| > 5 cents
        if (!sumReconciled && items.isNotEmpty() && abs(sumDeltaCents) > 5L) {
            val adjustmentCents = totalCents - rawItemsSumCents
            items.add(
                ParsedLineItem(
                    rawName = "Неразчетена разлика",
                    normalizedName = "неразчетена разлика",
                    qty = 1.0,
                    unitPriceCents = abs(adjustmentCents),
                    lineTotalCents = adjustmentCents,
                    vatGroup = "Б",
                    category = Category.OTHER,
                    categoryDetail = "Ръчна проверка на разлика",
                    confidence = 0.0,
                    isDiscount = adjustmentCents < 0L,
                    isSyntheticAdjustment = true,
                    matchedRule = "synthetic:sum_mismatch",
                )
            )
            warnings.add("Добавен е ред 'Неразчетена разлика' за ръчна проверка.")
        }

        return ParsedReceipt(
            sourceType = sourceType,
            fileName = fileName,
            merchantName = merchantName,
            merchantSlug = merchantSlug,
            merchantRaw = merchantRaw,
            eik = eik,
            storeAddress = storeAddress,
            receiptDate = receiptDate,
            receiptTime = receiptTime,
            currencyDetected = currencyDetected,
            totalCents = totalCents,
            itemsSumCents = rawItemsSumCents,
            sumDeltaCents = sumDeltaCents,
            sumReconciled = sumReconciled,
            qrVerified = qrVerified,
            qrPayload = qr?.raw,
            items = items,
            vatLines = vatLines,
            rawLines = cleanLines,
            warnings = warnings,
        )
    }

    fun parseDigital(
        bytes: ByteArray,
        mimeType: String,
        fileName: String,
        learnedRules: Map<String, Category> = emptyMap(),
    ): ParsedReceipt {
        val text = String(bytes, StandardCharsets.UTF_8).removePrefix("\uFEFF")
        val mime = mimeType.lowercase()
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            mime.contains("json") || ext == "json" || text.trimStart().startsWith("{") || text.trimStart().startsWith("[") ->
                parseLidlOrKauflandJson(text, fileName, learnedRules)
            mime.contains("html") || ext == "html" || ext == "htm" ->
                parseHtmlReceipt(text, fileName, "Lidl", "lidl", "EUR", learnedRules)
            mime.contains("csv") || ext == "csv" ->
                parseCsvReceipt(text, fileName, learnedRules)
            else -> {
                val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
                val joinedLow = lines.joinToString("\n").lowercase()
                val src = when {
                    joinedLow.contains("kaufland") || joinedLow.contains("кауфланд") -> "kaufland_card_pdf"
                    joinedLow.contains("lidl") || joinedLow.contains("лидл") -> "lidl_plus_pdf"
                    else -> "ereceipt_pdf"
                }
                parseOcrRows(
                    rows = lines.map { RawOcrRow(it, 1.0) },
                    qrPayload = null,
                    sourceType = src,
                    fileName = fileName,
                    learnedRules = learnedRules,
                )
            }
        }
    }

    private fun JsonObject.str(vararg keys: String): String {
        for (k in keys) {
            val el = this.get(k)
            if (el != null && !el.isJsonNull && el.isJsonPrimitive) return el.asString
        }
        return ""
    }

    private fun parseLidlOrKauflandJson(
        jsonText: String,
        fileName: String,
        learnedRules: Map<String, Category>,
    ): ParsedReceipt {
        var root: JsonElement = JsonParser.parseString(jsonText)
        if (root.isJsonArray && root.asJsonArray.size() > 0) {
            root = root.asJsonArray.get(0)
        }
        var data = root.asJsonObject
        if (data.has("receipt") && data.get("receipt").isJsonObject) {
            data = data.getAsJsonObject("receipt")
        }

        val storeName = data.str("storeName", "merchant")
        val isKaufland = storeName.lowercase().contains("kaufland") ||
            fileName.lowercase().contains("kaufland") ||
            data.has("receiptLines")
        val merchantName = if (isKaufland) "Kaufland" else "Lidl"
        val merchantSlug = if (isKaufland) "kaufland" else "lidl"
        val sourceType = if (isKaufland) "kaufland_card_json" else "lidl_plus_json"

        val currCode = when {
            data.has("currency") && data.get("currency").isJsonObject ->
                data.getAsJsonObject("currency").str("code").ifEmpty { "EUR" }
            else -> data.str("currency").ifEmpty { "EUR" }
        }.uppercase()
        val currMode = if (currCode == "BGN") "BGN" else "EUR"

        val dtRaw = data.str("date", "transactionDate", "purchaseDate").ifEmpty { "2026-12-30" }
        val receiptDate = runCatching { LocalDate.parse(dtRaw.take(10)) }.getOrElse { LocalDate.of(2026, 12, 30) }
        val receiptTime = if (dtRaw.length >= 19) dtRaw.substring(11, 19) else "12:00:00"
        val storeAddr = when {
            data.str("storeAddress").isNotEmpty() -> data.str("storeAddress")
            data.has("store") && data.get("store").isJsonObject -> data.getAsJsonObject("store").str("address")
            else -> ""
        }
        val eik = data.str("eik", "fiscalId").ifEmpty { if (isKaufland) "131129282" else "131071587" }
        val qrPayload = data.str("nraQr", "fiscalQr").ifEmpty { null }

        val items = mutableListOf<ParsedLineItem>()
        val rawLines = mutableListOf("$merchantName E-Receipt ($fileName)")

        val rowsArr = when {
            data.has("itemsLine") && data.get("itemsLine").isJsonArray -> data.getAsJsonArray("itemsLine")
            data.has("items") && data.get("items").isJsonArray -> data.getAsJsonArray("items")
            data.has("receiptLines") && data.get("receiptLines").isJsonArray -> data.getAsJsonArray("receiptLines")
            else -> null
        }

        if (rowsArr != null) {
            for (el in rowsArr) {
                if (!el.isJsonObject) continue
                val row = el.asJsonObject
                val name = row.str("description", "name", "articleName").trim()
                if (name.isEmpty()) continue
                val qty = parseDouble(row.str("quantity").ifEmpty { "1" })
                val origAmt = parseDouble(row.str("originalAmount", "totalPrice", "amount", "price").ifEmpty { "0" })
                val unitStr = row.str("currentUnitPrice", "unitPrice")
                val unitOrig = if (unitStr.isNotEmpty()) parseDouble(unitStr) else if (qty != 0.0) origAmt / qty else origAmt
                val vatGrp = row.str("taxGroupName", "vatGroup").ifEmpty { "Б" }.uppercase()

                val lineCents = convertToEurCents(origAmt, currMode)
                val unitCents = convertToEurCents(unitOrig, currMode)
                val cls = CategoryClassifier.classify(name, merchant = merchantName, learnedRules = learnedRules)
                items.add(
                    ParsedLineItem(
                        rawName = name,
                        normalizedName = cls.normalizedName,
                        qty = (qty * 1000.0).roundToLong() / 1000.0,
                        unitPriceCents = unitCents,
                        lineTotalCents = lineCents,
                        vatGroup = vatGrp,
                        category = cls.category,
                        categoryDetail = cls.categoryDetail,
                        confidence = cls.confidence,
                        isDiscount = lineCents < 0L,
                        isSyntheticAdjustment = false,
                        matchedRule = cls.matchedRule,
                    )
                )
                rawLines.add("$name = ${CurrencyConverter.eurCentsToDecimal(lineCents)} EUR")

                if (row.has("discounts") && row.get("discounts").isJsonArray) {
                    for (dEl in row.getAsJsonArray("discounts")) {
                        if (!dEl.isJsonObject) continue
                        val dObj = dEl.asJsonObject
                        val dName = dObj.str("description").ifEmpty { "$merchantName отстъпка" }.trim()
                        val dAmtRaw = parseDouble(dObj.str("discount", "amount").ifEmpty { "0" })
                        if (dAmtRaw != 0.0) {
                            val dCents = -abs(convertToEurCents(dAmtRaw, currMode))
                            items.add(
                                ParsedLineItem(
                                    rawName = "$dName (${name.take(24)})",
                                    normalizedName = "отстъпка ${cls.normalizedName}",
                                    qty = 1.0,
                                    unitPriceCents = abs(dCents),
                                    lineTotalCents = dCents,
                                    vatGroup = vatGrp,
                                    category = cls.category,
                                    categoryDetail = "Отстъпка по карта лоялност",
                                    confidence = 0.98,
                                    isDiscount = true,
                                    isSyntheticAdjustment = false,
                                    matchedRule = "ereceipt:item_discount",
                                )
                            )
                        }
                    }
                }
            }
        }

        if (items.isEmpty() && data.str("htmlPrintedReceipt").isNotEmpty()) {
            return parseHtmlReceipt(data.str("htmlPrintedReceipt"), fileName, merchantName, merchantSlug, currMode, learnedRules)
        }

        val itemsSumCents = items.sumOf { it.lineTotalCents }
        val totalStr = data.str("totalAmount", "total")
        val totalCents = if (totalStr.isNotEmpty()) convertToEurCents(parseDouble(totalStr), currMode) else itemsSumCents
        val sumDelta = itemsSumCents - totalCents

        val vatLines = mutableListOf<VatBreakdown>()
        if (data.has("taxes") && data.get("taxes").isJsonArray) {
            for (tEl in data.getAsJsonArray("taxes")) {
                if (!tEl.isJsonObject) continue
                val t = tEl.asJsonObject
                vatLines.add(
                    VatBreakdown(
                        group = t.str("taxGroupName").ifEmpty { "Б" },
                        ratePct = parseDouble(t.str("percentage").ifEmpty { "20" }),
                        vatAmountCents = convertToEurCents(parseDouble(t.str("amount").ifEmpty { "0" }), currMode),
                        netAmountCents = t.str("netAmount").takeIf { it.isNotEmpty() }?.let { convertToEurCents(parseDouble(it), currMode) },
                        grossAmountCents = t.str("taxableAmount").takeIf { it.isNotEmpty() }?.let { convertToEurCents(parseDouble(it), currMode) },
                    )
                )
            }
        }

        return ParsedReceipt(
            sourceType = sourceType,
            fileName = fileName,
            merchantName = merchantName,
            merchantSlug = merchantSlug,
            merchantRaw = storeName.ifEmpty { merchantName },
            eik = eik,
            storeAddress = storeAddr,
            receiptDate = receiptDate,
            receiptTime = receiptTime,
            currencyDetected = if (currMode == "EUR") "EUR_BGN_DUAL" else "BGN",
            totalCents = totalCents,
            itemsSumCents = itemsSumCents,
            sumDeltaCents = sumDelta,
            sumReconciled = abs(sumDelta) <= 5L && items.isNotEmpty(),
            qrVerified = qrPayload != null && NraQrParser.parse(qrPayload) != null,
            qrPayload = qrPayload,
            items = items,
            vatLines = vatLines,
            rawLines = rawLines,
            warnings = emptyList(),
        )
    }

    private fun parseHtmlReceipt(
        html: String,
        fileName: String,
        merchantName: String,
        merchantSlug: String,
        currMode: String,
        learnedRules: Map<String, Category>,
    ): ParsedReceipt {
        val items = mutableListOf<ParsedLineItem>()
        val rawLines = mutableListOf<String>()
        val spanM = HTML_SPAN_RE.matcher(html)
        while (spanM.find()) {
            val attrsRaw = spanM.group(1)
            val bodyText = spanM.group(2).replace(Regex("<[^>]+>"), "").trim()
            val attrs = HashMap<String, String>()
            val am = HTML_ATTR_RE.matcher(attrsRaw)
            while (am.find()) {
                attrs[am.group(1).lowercase()] = am.group(2)
            }
            val desc = attrs["data-art-description"]?.trim() ?: continue
            val qty = parseDouble(attrs["data-art-quantity"] ?: "1")
            val unitOrig = parseDouble(attrs["data-unit-price"] ?: "0")
            val pm = PRICE_END_RE.matcher(bodyText)
            var origAmt = if (pm.find()) {
                val s = if (pm.group("sign") == "-") -1.0 else 1.0
                s * parseDouble(pm.group("num"))
            } else {
                qty * unitOrig
            }
            val lineCents = convertToEurCents(origAmt, currMode)
            val cls = CategoryClassifier.classify(desc, merchant = merchantName, learnedRules = learnedRules)
            items.add(
                ParsedLineItem(
                    rawName = desc,
                    normalizedName = cls.normalizedName,
                    qty = (qty * 1000.0).roundToLong() / 1000.0,
                    unitPriceCents = convertToEurCents(unitOrig, currMode),
                    lineTotalCents = lineCents,
                    vatGroup = attrs["data-tax-type"]?.uppercase() ?: "Б",
                    category = cls.category,
                    categoryDetail = cls.categoryDetail,
                    confidence = cls.confidence,
                    isDiscount = lineCents < 0L,
                    isSyntheticAdjustment = false,
                    matchedRule = cls.matchedRule,
                )
            )
            rawLines.add(bodyText)
        }
        val totalCents = items.sumOf { it.lineTotalCents }
        return ParsedReceipt(
            sourceType = "lidl_plus_html",
            fileName = fileName,
            merchantName = merchantName,
            merchantSlug = merchantSlug,
            merchantRaw = merchantName,
            eik = "",
            storeAddress = "",
            receiptDate = LocalDate.of(2026, 12, 30),
            receiptTime = "12:00:00",
            currencyDetected = if (currMode == "EUR") "EUR_BGN_DUAL" else "BGN",
            totalCents = totalCents,
            itemsSumCents = totalCents,
            sumDeltaCents = 0L,
            sumReconciled = items.isNotEmpty(),
            qrVerified = false,
            qrPayload = null,
            items = items,
            vatLines = emptyList(),
            rawLines = rawLines,
            warnings = emptyList(),
        )
    }

    private fun parseCsvReceipt(
        csvText: String,
        fileName: String,
        learnedRules: Map<String, Category>,
    ): ParsedReceipt {
        val lines = csvText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 2) {
            return ParsedReceipt(
                sourceType = "kaufland_card_csv", fileName = fileName, merchantName = "Kaufland",
                merchantSlug = "kaufland", merchantRaw = "Kaufland", eik = "", storeAddress = "",
                receiptDate = LocalDate.of(2026, 12, 30), receiptTime = "12:00:00",
                currencyDetected = "EUR", totalCents = 0L, itemsSumCents = 0L, sumDeltaCents = 0L,
                sumReconciled = false, qrVerified = false, qrPayload = null,
                items = emptyList(), vatLines = emptyList(), rawLines = lines, warnings = emptyList(),
            )
        }
        val headers = splitCsvRow(lines[0]).map { it.lowercase().trim() }
        val rows = lines.drop(1).map { line ->
            val cols = splitCsvRow(line)
            headers.indices.associate { i -> headers[i] to (cols.getOrNull(i)?.trim() ?: "") }
        }
        val first = rows.first()
        val merchant = first["merchant"]?.ifEmpty { "Kaufland" } ?: "Kaufland"
        val slug = when {
            merchant.lowercase().contains("kaufland") -> "kaufland"
            merchant.lowercase().contains("lidl") -> "lidl"
            else -> "other"
        }
        val rDate = runCatching { LocalDate.parse((first["date"] ?: "").take(10)) }.getOrElse { LocalDate.of(2026, 12, 30) }
        val curr = (first["currency"] ?: "EUR").ifEmpty { "EUR" }.uppercase()

        val items = mutableListOf<ParsedLineItem>()
        for (r in rows) {
            val name = (r["item"] ?: r["description"] ?: r["name"] ?: "").trim()
            if (name.isEmpty()) continue
            val qty = parseDouble((r["qty"] ?: r["quantity"] ?: "1").ifEmpty { "1" })
            val amt = parseDouble((r["total"] ?: r["amount"] ?: r["price"] ?: "0").ifEmpty { "0" })
            val unit = parseDouble((r["unit_price"] ?: "").ifEmpty { if (qty != 0.0) (amt / qty).toString() else amt.toString() })
            val lineCents = convertToEurCents(amt, curr)
            val cls = CategoryClassifier.classify(name, merchant = merchant, learnedRules = learnedRules)
            items.add(
                ParsedLineItem(
                    rawName = name,
                    normalizedName = cls.normalizedName,
                    qty = (qty * 1000.0).roundToLong() / 1000.0,
                    unitPriceCents = convertToEurCents(unit, curr),
                    lineTotalCents = lineCents,
                    vatGroup = r["vat_group"]?.ifEmpty { "Б" } ?: "Б",
                    category = cls.category,
                    categoryDetail = cls.categoryDetail,
                    confidence = cls.confidence,
                    isDiscount = lineCents < 0L,
                    isSyntheticAdjustment = false,
                    matchedRule = cls.matchedRule,
                )
            )
        }
        val totalCents = items.sumOf { it.lineTotalCents }
        return ParsedReceipt(
            sourceType = "kaufland_card_csv",
            fileName = fileName,
            merchantName = merchant,
            merchantSlug = slug,
            merchantRaw = merchant,
            eik = "",
            storeAddress = "",
            receiptDate = rDate,
            receiptTime = "12:00:00",
            currencyDetected = curr,
            totalCents = totalCents,
            itemsSumCents = totalCents,
            sumDeltaCents = 0L,
            sumReconciled = items.isNotEmpty(),
            qrVerified = false,
            qrPayload = null,
            items = items,
            vatLines = emptyList(),
            rawLines = lines,
            warnings = emptyList(),
        )
    }

    private fun splitCsvRow(line: String): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result.add(cur.toString())
                    cur.setLength(0)
                }
                else -> cur.append(ch)
            }
        }
        result.add(cur.toString())
        return result
    }
}
