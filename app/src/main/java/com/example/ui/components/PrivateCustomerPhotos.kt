package com.example.ui.components

import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.example.data.firebase.FirebaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

object PrivateCustomerPhotos {
    private const val MAX = 2L * 1024 * 1024
    private fun ref(path: String) = FirebaseStorage.getInstance().reference.child(path)
    suspend fun save(context: Context, uid: String, path: String, uri: Uri) {
        check(FirebaseConfig.getAuth().currentUser?.uid == uid)
        val bytes = withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            require(options.outWidth > 0 && options.outHeight > 0)
            var sample = 1
            while (maxOf(options.outWidth, options.outHeight) / sample > 1600) sample *= 2
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: error("Unreadable photo")
            try {
                ByteArrayOutputStream().use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out))
                    out.toByteArray().also { require(it.size <= MAX) }
                }
            } finally { bitmap.recycle() }
        }
        check(FirebaseConfig.getAuth().currentUser?.uid == uid)
        ref(path).putBytes(bytes, StorageMetadata.Builder().setContentType("image/jpeg").build()).await()
        check(FirebaseConfig.getAuth().currentUser?.uid == uid)
    }
    suspend fun read(path: String): ByteArray = ref(path).getBytes(MAX).await()
    suspend fun list(path: String): List<String> = ref(path).list(4).await().items.map { it.path.trimStart('/') }
}
