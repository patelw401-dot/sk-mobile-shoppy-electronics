package com.example.data.service

internal fun gallery(cover: String, images: List<String>) =
    (listOf(cover) + images).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

internal suspend fun <T> readCataloguePages(size: Int, fetch: suspend (String?, Int) -> List<Pair<String,T>>): List<T> {
    require(size > 0)
    val result = linkedMapOf<String,T>()
    var cursor: String? = null
    while (true) {
        val page = fetch(cursor, size)
        for ((id, item) in page) {
            check(id !in result) { "Repeated catalogue page" }
            result[id] = item
        }
        if (page.size < size) return result.values.toList()
        cursor = page.last().first
    }
}
