package com.example.admin.backup

import android.content.Context
import android.net.Uri
import com.example.data.firebase.FirebaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class BackupSummary(val documentCount: Int, val createdAtMillis: Long, val collections: Map<String, Int>)

object BackupPreview {
    private val allowed = setOf("products", "categories", "orders", "repairBookings", "customers",
        "productCosts", "orderCosts", "financeEntries", "oldPhoneRequests", "settings", "repair_services", "reviews", "reels", "notifications")

    private fun checkOwner() {
        val user = FirebaseConfig.getAuth().currentUser
        check(user?.isEmailVerified == true && user.email == "skmobileshoppyandelectronics@gmail.com")
    }

    suspend fun inspect(context: Context, source: Uri, password: CharArray): BackupSummary =
        withContext(Dispatchers.IO) {
            try {
                checkOwner()
                val bytes = context.contentResolver.openInputStream(source)?.use {
                    BackupCipher.decryptVerified(it, password)
                } ?: error("Cannot read backup")
                try {
                    val root = JSONObject(bytes.toString(Charsets.UTF_8))
                    require(root.getInt("format") == 1)
                    require(root.getString("project") == com.google.firebase.FirebaseApp.getInstance().options.projectId)
                    require(root.getString("database") == context.getString(com.example.R.string.firestore_database_id))
                    val docs = root.getJSONArray("documents")
                    require(docs.length() == root.getInt("documentCount"))
                    require(docs.length() <= 20000)
                    val counts = linkedMapOf<String, Int>()
                    val paths = hashSetOf<String>()
                    for (i in 0 until docs.length()) {
                        val doc = docs.getJSONObject(i)
                        val path = doc.getString("path")
                        val parts = path.split('/')
                        require(parts.size == 2 && parts[0] in allowed && parts[1].isNotBlank() &&
                            parts[1] != "." && parts[1] != "..")
                        require(paths.add(path))
                        require(doc.getJSONObject("data").getJSONObject("map") != null)
                        counts[parts[0]] = (counts[parts[0]] ?: 0) + 1
                    }
                    checkOwner()
                    BackupSummary(docs.length(), root.getLong("createdAtMillis"), counts.toMap())
                } finally {
                    bytes.fill(0)
                }
            } finally {
                password.fill(0.toChar())
            }
        }
}
