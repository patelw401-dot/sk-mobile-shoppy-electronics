package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun rememberImageModel(src: String): Any? {
    val trimmed = remember(src) { src.trim() }
    val inline = trimmed.startsWith("data:image/", ignoreCase = true) &&
        trimmed.contains("base64,", ignoreCase = true)
    // Decode embedded photos off the UI thread; reset when a recycled card changes image.
    val decoded = remember(trimmed) { androidx.compose.runtime.mutableStateOf<Any?>(null) }
    androidx.compose.runtime.LaunchedEffect(trimmed) {
        if (inline) decoded.value = withContext(Dispatchers.Default) { resolveImageModel(trimmed) }
    }
    return if (inline) decoded.value else trimmed
}

fun resolveImageModel(src: String): Any {
    val trimmed = src.trim()
    return if (trimmed.startsWith("data:image/", ignoreCase = true) && trimmed.contains("base64,", ignoreCase = true)) {
        try {
            val base64Part = trimmed.substringAfter("base64,")
            Base64.decode(base64Part, Base64.DEFAULT)
        } catch (_: Exception) {
            trimmed
        }
    } else {
        trimmed
    }
}

suspend fun compressUriToDataUri(
    context: Context,
    uri: Uri,
    maxDimension: Int = 512,
    jpegQuality: Int = 80,
    strictByteLimit: Int? = null
): String? = withContext(Dispatchers.IO) {
    try {
        val resolver = context.contentResolver

        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        }

        val rawWidth = boundsOptions.outWidth
        val rawHeight = boundsOptions.outHeight
        if (rawWidth <= 0 || rawHeight <= 0) {
            return@withContext null
        }

        var inSampleSize = 1
        while (if (strictByteLimit != null) max(rawWidth, rawHeight) / inSampleSize >= maxDimension * 2 else (rawWidth / inSampleSize) >= maxDimension * 2 && (rawHeight / inSampleSize) >= maxDimension * 2) {
            inSampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
        }
        val decodedBitmap = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return@withContext null

        val currentMax = max(decodedBitmap.width, decodedBitmap.height)
        val finalBitmap = if (currentMax > maxDimension) {
            val scale = maxDimension.toFloat() / currentMax.toFloat()
            val targetWidth = max(1, (decodedBitmap.width * scale).roundToInt())
            val targetHeight = max(1, (decodedBitmap.height * scale).roundToInt())
            Bitmap.createScaledBitmap(decodedBitmap, targetWidth, targetHeight, true).also {
                if (it !== decodedBitmap) {
                    decodedBitmap.recycle()
                }
            }
        } else {
            decodedBitmap
        }

        if (strictByteLimit != null) {
            var bitmap = finalBitmap
            try {
                while (true) {
                    for (quality in jpegQuality downTo 70 step 5) {
                        val out = ByteArrayOutputStream()
                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) return@withContext null
                        val bytes = out.toByteArray()
                        if (bytes.size <= strictByteLimit) return@withContext "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }
                    if (max(bitmap.width, bitmap.height) <= 480) return@withContext null
                    val smaller = Bitmap.createScaledBitmap(bitmap, max(1, (bitmap.width * 0.85f).roundToInt()), max(1, (bitmap.height * 0.85f).roundToInt()), true)
                    if (smaller === bitmap) return@withContext null
                    bitmap.recycle()
                    bitmap = smaller
                }
            } finally { bitmap.recycle() }
        }

        val outputStream = ByteArrayOutputStream()
        var quality = jpegQuality
        finalBitmap.compress(Bitmap.CompressFormat.JPEG, quality, outputStream)
        var compressedBytes = outputStream.toByteArray()
        while (compressedBytes.size > 220_000 && quality > 45) {
            quality -= 15
            outputStream.reset()
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, quality, outputStream)
            compressedBytes = outputStream.toByteArray()
        }
        finalBitmap.recycle()

        val base64 = Base64.encodeToString(compressedBytes, Base64.NO_WRAP)
        "data:image/jpeg;base64,$base64"
    } catch (_: Exception) {
        null
    }
}
