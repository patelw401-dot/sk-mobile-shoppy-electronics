package com.example.admin.ui

internal object ProductPhotoPolicy {
    const val MAX_PHOTOS = 4
    const val MAX_DIMENSION = 1100
    const val JPEG_QUALITY = 85
    const val MAX_JPEG_BYTES = 120_000
    // Primary photo is also stored in imageUrl; leave room for other Firestore fields.
    const val MAX_IMAGE_FIELD_BYTES = 850_000

    fun normalize(photos: List<String>) = photos.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun canSave(photos: List<String>, spinPhotos: List<String> = emptyList()): Boolean {
        val normalized = normalize(photos)
        if (normalized.size !in 1..MAX_PHOTOS) return false
        val fields = normalized + normalized.first() + spinPhotos
        return fields.sumOf { it.toByteArray(Charsets.UTF_8).size.toLong() } <= MAX_IMAGE_FIELD_BYTES
    }

    fun append(current: List<String>, added: List<String>): List<String>? {
        val result = normalize(current + added)
        return result.takeIf { it.size <= MAX_PHOTOS }
    }
}
