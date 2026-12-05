package com.example.model

/** Backward-compatible Firestore representation; explicit mode and ordered product IDs. */
internal object HomeSectionCodec {
    fun decode(data: Map<String, Any?>?): HomeSectionConfig {
        val raw = data?.get("sections") as? List<*>
        val saved = raw.orEmpty().mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            val section = runCatching { HomeSection.valueOf(map["kind"] as? String ?: map["id"] as? String ?: "") }.getOrNull() ?: return@mapNotNull null
            val id = map["id"] as? String ?: ""
            val title = (map["title"] as? String ?: "").trim().take(60)
            if (section == HomeSection.CUSTOM && (!id.matches(Regex("custom_[a-f0-9-]{36}")) || title.isBlank())) return@mapNotNull null
            val selected = (map["selected"] as? List<*>).orEmpty().mapNotNull { value ->
                val item = value as? Map<*, *> ?: return@mapNotNull null
                val productId = item["productId"] as? String ?: return@mapNotNull null
                HomeProductSelection(productId, (item["startsAt"] as? Number)?.toLong() ?: 0L,
                    (item["endsAt"] as? Number)?.toLong() ?: 0L).takeIf { it.isValid() }
            }.distinctBy { it.productId }.take(MAX_HOME_SELECTION)
            val manual = when (map["mode"]) {
                "MANUAL" -> true
                "AUTOMATIC" -> false
                else -> map["manual"] == true
            }
            HomeSectionSetting(section, map["enabled"] != false, ((map["limit"] as? Number)?.toInt() ?: 6).coerceIn(2, 12),
                customId = if (section == HomeSection.CUSTOM) id else "",
                customTitle = title, manual = manual, selected = selected,
                endsAt = ((map["endsAt"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L))
        }.distinctBy { it.id }
        val customIds = saved.filter { it.section == HomeSection.CUSTOM }.take(MAX_CUSTOM_HOME_SECTIONS).map { it.id }.toSet()
        val bounded = saved.filter { it.section != HomeSection.CUSTOM || it.id in customIds }
        val missing = defaultHomeSections().filter { item -> bounded.none { it.id == item.id } }
        val best = (data?.get("bestSellerIds") as? List<*>)?.filterIsInstance<String>()?.distinct()?.take(500).orEmpty()
        return HomeSectionConfig(bounded + missing, best)
    }

    fun encode(config: HomeSectionConfig): Map<String, Any> {
        require(config.sections.map { it.id }.distinct().size == config.sections.size)
        require(defaultHomeSections().all { standard -> config.sections.any { it.id == standard.id } })
        require(config.sections.count { it.section == HomeSection.CUSTOM } <= MAX_CUSTOM_HOME_SECTIONS)
        require(config.sections.all { s ->
            s.selected.size <= MAX_HOME_SELECTION && s.selected.all { it.isValid() } &&
                (s.section != HomeSection.CUSTOM || (s.customId.matches(Regex("custom_[a-f0-9-]{36}")) && s.customTitle.isNotBlank() && s.customTitle.length <= 60))
        })
        return mapOf("sections" to config.sections.map { s ->
            mapOf("id" to s.id, "kind" to s.section.name, "title" to s.customTitle, "enabled" to s.enabled,
                "limit" to s.limit.coerceIn(2, 12), "manual" to s.isManual,
                "mode" to if (s.isManual) "MANUAL" else "AUTOMATIC", "endsAt" to s.endsAt,
                "selected" to s.selected.distinctBy { it.productId }.map { item ->
                    mapOf("productId" to item.productId, "startsAt" to item.startsAt, "endsAt" to item.endsAt)
                })
        }, "bestSellerIds" to config.bestSellerIds.distinct().take(500))
    }
}
