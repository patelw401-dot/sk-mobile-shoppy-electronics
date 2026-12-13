package com.example.admin.ui

import org.junit.Assert.*
import org.junit.Test

class ProductPhotoPolicyTest {
    @Test fun permitsOneToFourUniquePhotosOnly() {
        assertFalse(ProductPhotoPolicy.canSave(emptyList()))
        assertFalse(ProductPhotoPolicy.canSave(listOf(" ")))
        val photos = (1..4).map { "https://example.com/$it.jpg" }
        for (n in 1..4) assertTrue(ProductPhotoPolicy.canSave(photos.take(n)))
        assertFalse(ProductPhotoPolicy.canSave(photos + "https://example.com/5.jpg"))
        assertEquals(photos, ProductPhotoPolicy.append(photos, listOf(photos.first())))
        assertNull(ProductPhotoPolicy.append(photos, listOf("https://example.com/5.jpg")))
        assertEquals(listOf("a", "b"), ProductPhotoPolicy.normalize(listOf(" a ", "", "a", "b")))
    }

    @Test fun imageBudgetIncludesCoverDuplicationAndSpinFrames() {
        val data = (1..4).map { "data:image/jpeg;base64," + "$it".repeat(160000) }
        assertTrue(ProductPhotoPolicy.canSave(data))
        assertFalse(ProductPhotoPolicy.canSave(data, listOf("x".repeat(100000))))
        assertFalse(ProductPhotoPolicy.canSave(listOf("x".repeat(440000))))
    }
}
