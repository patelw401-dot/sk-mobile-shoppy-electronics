package com.example.payment.service

import android.content.Context
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONArray
import com.example.model.CartItem
import java.util.UUID

/** Mode-isolated checkout transport. No merchant secrets or client-side paid status. */
class RazorpayTestClient(context: Context) {
    val testMode = BuildConfig.STAGING_ORDER_API.isNotBlank()
    private val prefs = context.applicationContext.getSharedPreferences(if (testMode) "razorpay_test_pending" else "razorpay_live_pending", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(75, java.util.concurrent.TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    private fun uid(): String {
        if (testMode) {
            check(BuildConfig.ORDER_API == "https://sk-mobile-shoppy-electronics.patelw401.workers.dev")
            check(FirebaseApp.getInstance().options.projectId == "sk-mobile-staging")
        } else {
            check(BuildConfig.ORDER_API == "https://sk-mobile-production.patelw401.workers.dev")
            check(FirebaseApp.getInstance().options.projectId == "gen-lang-client-0232823199")
        }
        return checkNotNull(FirebaseAuth.getInstance().currentUser).uid
    }
    fun pendingId(): String? = prefs.getString(uid(), null)
    private fun quoteFingerprint(payload: JSONObject): String = java.security.MessageDigest.getInstance("SHA-256").digest(payload.toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    // Bind a server-matched checkout even after app data was cleared or the device changed.
    fun rememberMatchedQuote(id: String, payload: JSONObject) {
        val user = uid()
        check(prefs.getString(user, null) == id)
        check(prefs.edit().putString(user + "_quote", quoteFingerprint(payload))
            .putString(user + "_items", payload.getJSONArray("items").toString()).commit())
    }
    fun sessionFor(payload: JSONObject): String {
        val user = uid()
        val fingerprint = quoteFingerprint(payload)
        prefs.getString(user, null)?.let { existing ->
            check(prefs.getString(user + "_quote", null) == fingerprint) { "Recover your previous checkout before changing your cart." }
            return existing
        }
        val id = UUID.randomUUID().toString()
        check(prefs.edit().putString(user, id).putString(user + "_quote", fingerprint).putString(user + "_items", payload.getJSONArray("items").toString()).commit())
        return id
    }
    suspend fun call(path: String, payload: JSONObject): JSONObject {
        val user = uid()
        check(path in listOf("start", "verify", "recover", "availability", "refund", "refund-status", "pending"))
        val token = checkNotNull(FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token)
        check(uid() == user)
        return withContext(Dispatchers.IO) {
            val request = Request.Builder().url(BuildConfig.ORDER_API + "/payments/" + (if (testMode) "test" else "live") + "/" + path)
                .header("Authorization", "Bearer " + token)
                .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
            http.newCall(request).execute().use { response ->
                val raw = checkNotNull(response.body).string()
                if (!response.isSuccessful) {
                    val code = runCatching { JSONObject(raw).optString("code") }.getOrDefault("")
                    if (code == "CUSTOMER_BLOCKED") {
                        if (path == "start" && uid() == user && prefs.getString(user, null) == payload.optString("sessionId")) {
                            prefs.edit().remove(user).remove(user + "_quote").remove(user + "_items").commit()
                        }
                        error("This account is blocked from new purchases. Contact SK Mobile.")
                    }
                    if (response.code == 429 || (response.code == 503 && code == "PAYMENT_DATABASE_LIMIT")) {
                        error("Payment database temporarily unavailable. Wait at least 60 seconds and recover your existing session. Do not pay twice.")
                    }
                    error("Payment service unavailable (" + response.code + "). Recover existing session.")
                }
                JSONObject(raw).getJSONObject("data")
            }
        }
    }
    suspend fun discoverPending(): String? {
        val user = uid()
        val result = call("pending", JSONObject())
        check(uid() == user && result.has("testMode") && result.optBoolean("testMode") == testMode)
        val remote = result.optString("sessionId").takeIf { it.isNotBlank() }
        if (remote != null) {
            check(UUID.fromString(remote).toString() == remote)
            if (prefs.getString(user, null) != remote) check(prefs.edit().putString(user, remote).remove(user + "_quote").remove(user + "_items").commit())
        }
        return remote ?: pendingId()
    }
    // Only clear the exact local cart used to create this verified payment.
    // Recovered sessions from another device have no local item snapshot.
    fun matchesPaidCart(id: String, items: List<CartItem>): Boolean {
        val user = uid()
        if (prefs.getString(user, null) != id || items.isEmpty()) return false
        val saved = prefs.getString(user + "_items", null) ?: return false
        val current = JSONArray()
        items.forEach { item ->
            current.put(JSONObject().put("id", item.product.id).put("quantity", item.quantity).put("color", item.selectedColor))
        }
        return saved == current.toString()
    }

    fun clearClosedSession(id: String, result: JSONObject) {
        check(result.get("testMode") == testMode && result.optString("sessionId") == id &&
            result.optString("status") in listOf("fulfilled", "refund_processed", "abandoned", "superseded"))
        val user = uid()
        check(prefs.getString(user, null) == id)
        check(prefs.edit().remove(user).remove(user + "_quote").remove(user + "_items").commit())
    }
}
