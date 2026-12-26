package com.example.data.service

import android.util.Base64
import java.security.MessageDigest
import com.example.BuildConfig
import com.example.data.firebase.FirebaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

private const val endpoint = "https://sk-mobile-photos.patelw401.workers.dev/photos"
private val uploader by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
}

internal suspend fun storeGallery(photos: List<String>): List<String> {
    if (BuildConfig.STAGING_ORDER_API.isNotBlank() || com.google.firebase.FirebaseApp.getInstance().options.projectId != "gen-lang-client-0232823199") return photos
    return withContext(Dispatchers.IO) {
        photos.map { photo ->
            if (!Regex("^data:image/(jpeg|png|webp);base64,", RegexOption.IGNORE_CASE).containsMatchIn(photo)) return@map photo
            val user = FirebaseConfig.getAuth().currentUser ?: error("Login required")
            val token = user.getIdToken(false).await().token ?: error("Authentication unavailable")
            val bytes = Base64.decode(photo.substringAfter(','), Base64.DEFAULT)
            val req = Request.Builder().url(endpoint).header("Authorization", "Bearer $token")
                .post(bytes.toRequestBody("application/octet-stream".toMediaType())).build()
            uploader.newCall(req).execute().use { response ->
                check(response.isSuccessful) { "Photo upload failed. Product unchanged." }
                val key = JSONObject(response.body?.string().orEmpty()).getString("key")
                check(key.matches(Regex("[0-9a-f]{64}")))
                val expected = MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it) }
                check(key == expected) { "Photo verification failed. Product unchanged." }
                "$endpoint/$key"
            }
        }
    }
}
