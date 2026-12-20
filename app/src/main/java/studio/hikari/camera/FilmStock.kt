package studio.hikari.camera

/** IDs are persisted in preferences, capture metadata and the development queue. */
internal enum class FilmStock(
    val id: String, val title: String, val label: String, val description: String,
    val printAsset: String, val grain: Float, val halation: Float
) {
    DAILY("daily", "日常", "日常", "自然均衡", "paper.rgb", 1f, 1f),
    PORTRA("portra400", "Portra 400", "Portra", "柔和暖调", "portra400.rgb", .78f, .76f),
    ULTRAMAX("ultramax400", "UltraMax 400", "全能", "浓郁鲜明", "ultramax400.rgb", 1.12f, 1.27f),
    C200("c200", "富士 C200", "C200", "清透青绿", "c200.rgb", .80f, 1.13f),
    GOLD("gold200", "Gold 200", "Gold", "暖阳金调", "gold200.rgb", .92f, 1.18f),
    EKTAR("ektar100", "Ektar 100", "Ektar", "细腻浓彩", "ektar100.rgb", .58f, .68f),
    PRO_H("pro400h", "Pro 400H", "400H", "柔青淡彩", "pro400h.rgb", .81f, .74f),
    VELVIA("velvia100", "Velvia 100", "Velvia", "明艳反转", "velvia100.rgb", .56f, .67f),
    VISION("vision500t", "电影 500T", "500T", "冷影暖光", "vision500t.rgb", 1.07f, 1.12f),
    SILVER("silver", "银盐黑白", "银盐", "深黑银调", "silver.rgb", 1.05f, .90f);

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: DAILY
    }
}

/** The preview and accepted shutter carry one immutable selection. */
internal data class FilmLook(val stock:FilmStock=FilmStock.DAILY, val grainEnabled:Boolean=true)
