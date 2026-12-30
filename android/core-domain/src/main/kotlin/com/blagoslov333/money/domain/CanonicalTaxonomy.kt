package com.blagoslov333.money.domain

enum class SuperGroup(val labelBg: String) {
    FOOD_AND_HOME("Храна и дом"),
    PERSONAL_HEALTH_HOME("Лични, здраве и дом"),
    BILLS_AND_TRANSIT("Постоянни сметки"),
    DINING_AND_LEISURE("Хранене навън"),
}

enum class Category(
    val labelBg: String,
    val superGroup: SuperGroup,
    val isOffersShared: Boolean,
    val defaultMonthlyBudgetCents: Long,
) {
    FRUITS_AND_VEG("Плодове и зеленчуци", SuperGroup.FOOD_AND_HOME, true, 6_500L),
    MEAT_AND_FISH("Месо и риба", SuperGroup.FOOD_AND_HOME, true, 9_500L),
    DAIRY_AND_EGGS("Млечни и яйца", SuperGroup.FOOD_AND_HOME, true, 6_000L),
    BREAD_AND_BAKERY("Хляб и печива", SuperGroup.FOOD_AND_HOME, true, 3_000L),
    PANTRY_STAPLES("Основни храни", SuperGroup.FOOD_AND_HOME, true, 5_500L),
    SWEETS_SNACKS("Сладки и закуски", SuperGroup.FOOD_AND_HOME, true, 2_500L),
    DRINKS_AND_COFFEE("Напитки и кафе", SuperGroup.FOOD_AND_HOME, true, 4_000L),
    COSMETICS_DRUGSTORE("Козметика и дрогерия", SuperGroup.PERSONAL_HEALTH_HOME, true, 3_500L),
    HOME_AND_HYGIENE("Дом и хигиена", SuperGroup.FOOD_AND_HOME, true, 3_000L),
    ELECTRONICS_APPLIANCES("Електроника и уреди", SuperGroup.PERSONAL_HEALTH_HOME, true, 4_000L),
    HOME_DIY_GARDEN("Дом, ремонт и градина", SuperGroup.PERSONAL_HEALTH_HOME, true, 3_500L),
    BABY_AND_KIDS("Бебе и деца", SuperGroup.PERSONAL_HEALTH_HOME, true, 2_000L),
    PHARMACY_HEALTH("Аптека и здраве", SuperGroup.PERSONAL_HEALTH_HOME, true, 4_500L),
    OTHER("Други", SuperGroup.PERSONAL_HEALTH_HOME, true, 3_000L),
    BILLS_AND_RENT("Сметки и наем", SuperGroup.BILLS_AND_TRANSIT, false, 22_000L),
    TRANSPORT_FUEL("Транспорт и гориво", SuperGroup.BILLS_AND_TRANSIT, false, 9_000L),
    DINING_OUT("Хранене навън", SuperGroup.DINING_AND_LEISURE, false, 6_000L),
    SUBSCRIPTIONS_SERVICES("Абонаменти и услуги", SuperGroup.BILLS_AND_TRANSIT, false, 3_500L),
}

object CanonicalTaxonomy {
    val ALL_CATEGORIES: List<Category> = Category.entries
    val OFFERS_CATEGORY_GROUPS: List<Category> = Category.entries.filter { it.isOffersShared }

    fun categoriesIn(superGroup: SuperGroup): List<Category> =
        Category.entries.filter { it.superGroup == superGroup }

    fun fromLabelBg(labelBg: String): Category =
        Category.entries.firstOrNull { it.labelBg == labelBg } ?: Category.OTHER

    fun isOffersTrackable(category: Category): Boolean =
        category.isOffersShared && category != Category.OTHER
}
