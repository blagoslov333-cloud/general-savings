package com.blagoslov333.money.domain

import java.util.regex.Pattern

data class ClassificationResult(
    val category: Category,
    val categoryDetail: String,
    val normalizedName: String,
    val confidence: Double,
    val matchedRule: String,
)

object CategoryClassifier {

    private val LAT_TO_CYR: Map<Char, Char> = mapOf(
        'A' to 'А', 'B' to 'В', 'C' to 'С', 'E' to 'Е', 'H' to 'Н', 'K' to 'К',
        'M' to 'М', 'O' to 'О', 'P' to 'Р', 'T' to 'Т', 'X' to 'Х',
        'a' to 'а', 'c' to 'с', 'e' to 'е', 'o' to 'о', 'p' to 'р', 'x' to 'х',
    )

    private val CYR_TO_LAT: Map<Char, Char> = mapOf(
        'А' to 'A', 'В' to 'B', 'С' to 'C', 'Е' to 'E', 'Н' to 'H', 'К' to 'K',
        'М' to 'M', 'О' to 'O', 'Р' to 'P', 'Т' to 'T', 'Х' to 'X',
        'а' to 'a', 'с' to 'c', 'е' to 'e', 'о' to 'o', 'р' to 'p', 'х' to 'x',
    )

    private val DIGIT_3_AFTER_CYR = Pattern.compile("([А-Яа-я.])3(?=[А-Яа-я.\\s]|$)")
    private val DIGIT_3_BEFORE_CYR = Pattern.compile("(^|[\\s.])3(?=[А-Яа-я.])")
    private val MULTI_SPACE = Pattern.compile("\\s+")
    private val BARCODE_SKU = Pattern.compile("\\b\\d{6,14}\\b")

    private fun uPattern(raw: String): Pattern =
        Pattern.compile(raw, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE or Pattern.UNICODE_CHARACTER_CLASS)

    private val BG_POS_ABBREVIATIONS: List<Pair<Pattern, String>> = listOf(
        uPattern("\\bкис\\.?\\s*мл(?:яко)?\\.?\\b") to "кисело мляко",
        uPattern("\\bпр\\.?\\s*мл(?:яко)?\\.?\\b") to "прясно мляко",
        uPattern("\\bкр\\.?\\s*сир(?:ене)?\\.?\\b") to "краве сирене",
        uPattern("\\bкр\\.?\\s*масл(?:о)?\\.?\\b") to "краве масло",
        uPattern("\\bкашк\\.?\\b") to "кашкавал",
        uPattern("\\bпил\\.?\\s*фил(?:е)?\\.?\\b") to "пилешко филе",
        uPattern("\\bпил\\.?\\s*бут(?:че|чета)?\\.?\\b") to "пилешки бутчета",
        uPattern("\\bсв\\.?\\s*плеш(?:ка)?\\.?\\b") to "свинска плешка",
        uPattern("\\bсв\\.?\\s*врат\\.?\\b") to "свински врат",
        uPattern("\\bсв\\.?\\s*бут\\.?\\b") to "свински бут",
        uPattern("\\bтел\\.?\\s*кайма\\.?\\b") to "телешка кайма",
        uPattern("\\bхл\\.?\\s*добр(?:уджа)?\\.?\\b") to "хляб добруджа",
        uPattern("\\bхл\\.?\\b") to "хляб",
        uPattern("\\bнар\\.?\\b") to "нарязан",
        uPattern("\\bохл\\.?\\b") to "охладено",
        uPattern("\\bзамр\\.?\\b") to "замразено",
        uPattern("\\bол\\.?\\s*сл[ъь]нч\\.?\\b") to "слънчогледово олио",
        uPattern("\\bсл[ъь]нч\\.?\\s*олио\\b") to "слънчогледово олио",
        uPattern("\\bтоал\\.?\\s*харт\\.?\\b") to "тоалетна хартия",
        uPattern("\\bкухн\\.?\\s*рол(?:ка)?\\.?\\b") to "кухненска ролка",
        uPattern("\\bпр\\.?\\s*пране\\b") to "препарат за пране",
        uPattern("\\bпреп\\.?\\s*съд(?:ове)?\\.?\\b") to "препарат за съдове",
        uPattern("\\bп\\.?\\s*зъби\\b") to "паста за зъби",
        uPattern("\\bпаста\\s*[з3]\\.?\\s*зъби\\b") to "паста за зъби",
        uPattern("\\bч\\.?\\s*зъби\\b") to "четка за зъби",
        uPattern("\\bдуш\\s*г\\.?\\b") to "душ гел",
        uPattern("\\bшамп\\.?\\b") to "шампоан",
        uPattern("\\bде[з3]\\.?\\b") to "дезодорант",
        uPattern("\\bмин\\.?\\s*вода\\b") to "минерална вода",
        uPattern("\\bгаз\\.?\\s*вода\\b") to "газирана вода",
        uPattern("\\bкаф\\.?\\s*мляно\\b") to "мляно кафе",
        uPattern("\\bкаф\\.?\\s*зърна\\b") to "кафе на зърна",
        uPattern("\\bшок\\.?\\b") to "шоколад",
        uPattern("\\bбискв\\.?\\b") to "бисквити",
        uPattern("\\bдом\\.?\\s*ро[з3](?:ов|ови)?\\.?\\b") to "розови домати",
        uPattern("\\bкраст\\.?\\b") to "краставици",
        uPattern("\\bкарт\\.?\\b") to "картофи",
        uPattern("\\bбан\\.?(?=\\s|$|\\d)") to "банани",
        uPattern("\\bяб\\.?\\b") to "ябълки",
        uPattern("\\bтабл\\.?\\b") to "таблетки",
        uPattern("\\bкапс\\.?\\b") to "капсули",
        uPattern("\\bвит\\.?\\b") to "витамини",
        uPattern("\\bторб(?:ичка)?\\b") to "торбичка",
    )

    private data class CategoryRule(
        val category: Category,
        val detail: String,
        val keywords: List<String>,
    )

    private val CATEGORY_RULES: List<CategoryRule> = listOf(
        CategoryRule(
            Category.PHARMACY_HEALTH,
            "Лекарства и добавки",
            listOf(
                "нурофен", "nurofen", "парацетамол", "ибупрофен", "аспирин", "аналгин",
                "витамин", "магнезий", "магнерич", "стрепсилс", "тантум", "ношпа",
                "пробиотик", "олинт", "отривин", "сироп за кашлица", "лейкопласт",
                "термометър", "аптека", "спрей за нос", "спрей за гърло", "антибиотик",
                "обезболяв", "мелатонин", "омега 3", "цинк ", "цинк+",
            ),
        ),
        CategoryRule(
            Category.BABY_AND_KIDS,
            "Бебешки стоки",
            listOf(
                "памперс", "pampers", "пелени", "бебешк", "мокри кърп", "пюре ", "каша беб",
                "адаптирано мляко", "aptamil", "hipp", "bebelan", "nan optipro",
            ),
        ),
        CategoryRule(
            Category.ELECTRONICS_APPLIANCES,
            "Техника и уреди",
            listOf(
                "телевизор", "смартфон", "лаптоп", "кабел usb", "зарядно", "батерии",
                "слушалки", "монитор", "мишка", "клавиатура", "прахосмукачка", "кафемашина",
                "микровълнова", "air fryer", "еър фрайър", "флашка", "sd карта", "разклонител",
            ),
        ),
        CategoryRule(
            Category.HOME_DIY_GARDEN,
            "Дом и ремонт",
            listOf(
                "led ", "крушка", "плафон", "инструмент", "бормашина", "лепило", "боя ",
                "тиган", "тенджер", "чаша ", "чиния", "кърпа ", "възглавниц", "одеяло",
                "свещ", "саксия", "почва", "маркуч", "houtcorrectiestift", "schlafover",
                "торбичка", "пакет", "плик ",
            ),
        ),
        CategoryRule(
            Category.COSMETICS_DRUGSTORE,
            "Козметика и лична грижа",
            listOf(
                "шампоан", "балсам", "душ гел", "сапун", "паста за зъби", "четка за зъби",
                "parodontax", "colgate", "sensodyne", "oral-b", "дезодорант", "антиперспирант",
                "крем за", "лосион", "серум", "мицеларна", "парфюм", "самобръснач",
                "пяна за бръсн", "nivea", "dove", "balea", "alverde", "rexona", "garnier",
                "козмети", "тампон", "превръзки", "кърпички носни", "клечки за уши",
            ),
        ),
        CategoryRule(
            Category.HOME_AND_HYGIENE,
            "Битова химия и хартия",
            listOf(
                "тоалетна хартия", "кухненска ролка", "кухненска хартия", "салфетки",
                "препарат за пране", "прах за пране", "капсули за пране", "гел за пране",
                "омекотител", "препарат за съдове", "таблетки за съдомиял", "fairy", "finish",
                "persil", "ariel", "lenor", "somat", "domestos", "белина", "обезмаслител",
                "гъба за съдове", "торби за смет", "чували за смет", "фолио", "хартия за печене",
                "zewa", "emeka", "milfey", "медикс", "medix", "sano", "cilit",
            ),
        ),
        CategoryRule(
            Category.MEAT_AND_FISH,
            "Месо, колбаси и риба",
            listOf(
                "пилеш", "пиле ", "свинск", "телешк", "говежд", "агнешк", "пуешк",
                "кайма", "филе", "бутче", "плешка", "врат ", "ребра", "кюфте", "кебапч",
                "надениц", "кренвирш", "салам", "шунка", "луканка", "суджук", "пастърма",
                "бекон", "прошуто", "сьомга", "скумрия", "пъстърва", "ципура", "лаврак",
                "риба ", "рибно", "тон консерв", "скариди", "херинга", "kalkoenfilet",
                "колбас", "тандем", "орехите", "кфм", "градус",
            ),
        ),
        CategoryRule(
            Category.DAIRY_AND_EGGS,
            "Млечни продукти и яйца",
            listOf(
                "кисело мляко", "прясно мляко", "мляко", "сирене", "кашкавал", "краве масло",
                "масло ", "извара", "сметана", "яйца", "моцарела", "крема сирене", "айрян",
                "йогурт", "кефир", "скир", "skyr", "пармезан", "гауда", "едам", "бри ",
                "чедър", "маскарпоне", "верея", "олимпус", "маджаров", "боженци", "елена",
                "президент", "president", "сир ", "сиркг", "cupkr", "cиpkr", "cipk", "брі", "merbpi",
            ),
        ),
        CategoryRule(
            Category.FRUITS_AND_VEG,
            "Свежи плодове и зеленчуци",
            listOf(
                "домат", "краставиц", "картоф", "лук ", "морков", "зеле ", "пипер",
                "чушк", "тиквички", "патладжан", "чесън", "гъби", "печурк", "салата",
                "маруля", "спанак", "рукола", "броколи", "карфиол", "маслин", "авокадо",
                "банан", "ябълк", "портокал", "мандарин", "лимон", "грейпфрут", "круш",
                "грозде", "прасков", "кайсии", "ягоди", "малини", "боровин", "диня",
                "пъпеш", "киви", "нар ", "cherrytomaten", "tomaten", "oliven", "erbsen",
                "gemüsemais", "mais", "mandarijnen", "appel",
            ),
        ),
        CategoryRule(
            Category.BREAD_AND_BAKERY,
            "Хляб и пекарна",
            listOf(
                "хляб", "добруджа", "багета", "земел", "питка", "баница", "баничк",
                "кифла", "погача", "кори за баница", "франзела", "хлебче", "тост ",
                "тортила", "лаваш", "milchbrötchen", "brötchen", "brood", "meergranen",
                "croissant", "carre raisin", "bake-off", "симид", "добруджан",
            ),
        ),
        CategoryRule(
            Category.PANTRY_STAPLES,
            "Основни храни и консерви",
            listOf(
                "олио", "зехтин", "брашно", "ориз", "боб ", "леща", "нахут", "захар",
                "сол ", "спагети", "макарони", "паста ", "юфка", "кус кус", "лютеница",
                "оцет", "кетчуп", "майонеза", "горчица", "сос ", "консерв", "доматено пюре",
                "грах ", "царевица", "мед ", "овесени ядки", "мюсли", "мармалад", "сладко",
                "appelstroop", "конфитюр", "подправк", "бульон",
            ),
        ),
        CategoryRule(
            Category.SWEETS_SNACKS,
            "Сладки, снаксове и ядки",
            listOf(
                "шоколад", "milka", "милка", "lindt", "своге", "вафл", "бисквит", "бонбон",
                "кроасан", "7days", "чипс", "lays", "ruffles", "солети", "крекери",
                "ядки", "бадем", "орех", "кашу", "фъстъц", "слънчоглед семки", "пуканки",
                "торта", "кекс", "сладолед", "халва", "локум", "десерт", "батон",
                "snickers", "snic", "twix", "mars", "kitkat", "oreo", "chips", "каракум",
                "шарм", "паприка",
            ),
        ),
        CategoryRule(
            Category.DRINKS_AND_COFFEE,
            "Напитки, кафе и чай",
            listOf(
                "кафе", "еспресо", "lavazza", "jacobs", "tchibo", "nescafe", "maccof",
                "чай ", "вода ", "минерална", "изворна", "девин", "горна баня", "банкя",
                "бира", "загорка", "каменица", "шуменско", "пиринско", "heineken", "stella",
                "вино", "ракия", "уиски", "водка", "сок ", "нектар", "cappy", " кола",
                "coca-cola", "кока-кола", "pepsi", "fanta", "sprite", "швепс", "schweppes",
                "газирана", "енергийна", "red bull", "комбуча", "студен чай",
            ),
        ),
        CategoryRule(
            Category.TRANSPORT_FUEL,
            "Гориво и транспорт",
            listOf(
                "бензин", "дизел", "гориво", "газ пропан", "лукойл", "omv", "shell",
                "еко българия", "паркинг", "винетка", "градски транспорт", "билет ",
            ),
        ),
        CategoryRule(
            Category.DINING_OUT,
            "Ресторанти и кафенета",
            listOf(
                "ресторант", "пицария", "дюнер", "бургер", "кафене", "бар ", "доставка храна",
                "glovo", "takeaway", "happy bar",
            ),
        ),
        CategoryRule(
            Category.BILLS_AND_RENT,
            "Битови сметки и наем",
            listOf(
                "енерго-про", "вик варна", "топлофикация", "наем ", "ток ", "вода сметка",
                "интернет", "а1 българия", "vivacom", "yettel",
            ),
        ),
        CategoryRule(
            Category.SUBSCRIPTIONS_SERVICES,
            "Абонаменти и дигитални услуги",
            listOf(
                "абонамент", "netflix", "spotify", "youtube", "google one", "icloud",
                "фитнес", "застраховка",
            ),
        ),
    )

    private val DISCOUNT_TOKENS = listOf(
        "отстъпка", "отстьпка", "намаление", "купон", "lidl plus", "kaufland card",
        "billa card", "korting", "rabatt", "знижка", "otctb", "otst",
    )

    fun toCyrillicCanonical(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(LAT_TO_CYR[ch] ?: ch)
        }
        var t = sb.toString()
        t = DIGIT_3_AFTER_CYR.matcher(t).replaceAll("$1З")
        t = DIGIT_3_BEFORE_CYR.matcher(t).replaceAll("$1З")
        t = t.replace("СЛЬНЧ", "СЛЪНЧ")
            .replace("сльнч", "слънч")
            .replace("ОТСТЬПК", "ОТСТЪПК")
        return t
    }

    fun toLatinCanonical(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(CYR_TO_LAT[ch] ?: ch)
        }
        return sb.toString()
    }

    fun normalizePosItemName(rawName: String): String {
        val text = MULTI_SPACE.matcher(rawName.trim()).replaceAll(" ")
        val cleaned = BARCODE_SKU.matcher(text).replaceAll("").trim()
        val cyrView = toCyrillicCanonical(cleaned).lowercase()
        var expanded = cyrView
        for ((pat, repl) in BG_POS_ABBREVIATIONS) {
            expanded = pat.matcher(expanded).replaceAll(repl)
        }
        expanded = MULTI_SPACE.matcher(expanded).replaceAll(" ").trim()
        return expanded.ifEmpty { cyrView }
    }

    fun classify(
        rawName: String,
        merchant: String = "",
        learnedRules: Map<String, Category> = emptyMap(),
    ): ClassificationResult {
        val norm = normalizePosItemName(rawName)
        val rawLow = rawName.lowercase().trim()
        val latLow = toLatinCanonical(rawName).lowercase().trim()
        val cyrLow = toCyrillicCanonical(rawName).lowercase().trim()
        val merchantLow = toCyrillicCanonical(merchant).lowercase()

        // 1. User-confirmed learned rules (highest precedence, 0.99 confidence)
        for ((pattern, targetCat) in learnedRules) {
            val pLow = pattern.lowercase().trim()
            if (pLow.isNotEmpty() && (norm.contains(pLow) || rawLow.contains(pLow) || cyrLow.contains(pLow))) {
                return ClassificationResult(
                    category = targetCat,
                    categoryDetail = "Потребителско правило",
                    normalizedName = norm,
                    confidence = 0.99,
                    matchedRule = "learned:$pLow",
                )
            }
        }

        // 2. Discount / loyalty adjustment lines
        val discHay = " $norm $rawLow $latLow $cyrLow "
        if (DISCOUNT_TOKENS.any { discHay.contains(it) }) {
            return ClassificationResult(
                category = Category.OTHER,
                categoryDetail = "Отстъпка по карта / купон",
                normalizedName = norm,
                confidence = 0.95,
                matchedRule = "discount_line",
            )
        }

        // 3. Canonical keyword rules across Cyrillic, Latin, and raw views
        val haystack = " $norm $cyrLow $latLow $rawLow "
        for (rule in CATEGORY_RULES) {
            for (kw in rule.keywords) {
                if (haystack.contains(kw)) {
                    return ClassificationResult(
                        category = rule.category,
                        categoryDetail = rule.detail,
                        normalizedName = norm,
                        confidence = 0.92,
                        matchedRule = "kw:${kw.trim()}",
                    )
                }
            }
        }

        // 4. Merchant-level contextual fallback
        if (listOf("аптека", "pharmacy", "sopharmacy", "марешки", "субра", "гален", "36.6").any { merchantLow.contains(it) }) {
            return ClassificationResult(Category.PHARMACY_HEALTH, "Аптека (контекст)", norm, 0.78, "merchant:pharmacy")
        }
        if (listOf("dm ", "дм ", "drogerie", "lilly", "лили").any { merchantLow.contains(it) }) {
            return ClassificationResult(Category.COSMETICS_DRUGSTORE, "Дрогерия (контекст)", norm, 0.75, "merchant:drugstore")
        }
        if (listOf("technopolis", "технополис", "technomarket", "техномаркет", "zora", "зора").any { merchantLow.contains(it) }) {
            return ClassificationResult(Category.ELECTRONICS_APPLIANCES, "Техника (контекст)", norm, 0.78, "merchant:electronics")
        }
        if (listOf("praktiker", "практикер", "bricolage", "бриколаж", "bauhaus", "ikea", "икеа").any { merchantLow.contains(it) }) {
            return ClassificationResult(Category.HOME_DIY_GARDEN, "Дом и ремонт (контекст)", norm, 0.75, "merchant:diy")
        }
        if (listOf("omv", "shell", "lukoil", "лукойл", "eko ", "петрол").any { merchantLow.contains(it) }) {
            return ClassificationResult(Category.TRANSPORT_FUEL, "Бензиностанция (контекст)", norm, 0.80, "merchant:fuel")
        }

        return ClassificationResult(Category.OTHER, "Некатегоризиран артикул (за преглед)", norm, 0.40, "fallback:other")
    }
}
