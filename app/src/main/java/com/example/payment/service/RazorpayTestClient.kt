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
import java.util.UUID

/** Staging-only checkout transport. No merchant secrets or client-side paid status. */
class RazorpayTestClient(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("razorpay_test_pending", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    private fun uid(): String {
        check(BuildConfig.STAGING_ORDER_API == "https://sk-mobile-shoppy-electronics.patelw401.workers.dev")
        check(FirebaseApp.getInstance().options.projectId == "sk-mobile-staging")
        return checkNotNull(FirebaseAuth.getInstance().currentUser).uid
    }
    fun pendingId(): String? = prefs.getString(uid(), null)
    fun newSession(): String {
        val user = uid()
        check(prefs.getString(user, null) == null) { "Recover your existing payment first." }
        val id = UUID.randomUUID().toString()
        check(prefs.edit().putString(user, id).commit())
        return id
    }
    suspend fun call(path: String, payload: JSONObject): JSONObject {
        val user = uid()
        check(path in listOf("start", "verify", "recover"))
        val token = checkNotNull(FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token)
        check(uid() == user)
        return withContext(Dispatchers.IO) {
            val request = Request.Builder().url(BuildConfig.STAGING_ORDER_API + "/payments/test/" + path)
                .header("Authorization", "Bearer " + token)
                .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
            http.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "Payment service unavailable (" + response.code + "). Recover existing session." }
                JSONObject(checkNotNull(response.body).string()).getJSONObject("data")
            }
        }
    }
    fun clearFulfilled(id: String, result: JSONObject) {
        check(result.optBoolean("testMode") && result.optString("sessionId") == id && result.optString("status") == "fulfilled")
        val user = uid()
        check(prefs.getString(user, null) == id)
        check(prefs.edit().remove(user).commit())
    }
}
