package com.example.admin.backup

import android.content.Context
import android.net.Uri
import com.example.data.firebase.FirebaseConfig
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

object CatalogRestore {
    data class Result(val created: Int, val skipped: Int)
    private val allowed = setOf("products", "categories", "orders", "repairBookings", "customers",
        "productCosts", "orderCosts", "oldPhoneRequests", "settings", "repair_services", "reviews", "reels", "notifications")

    private fun checkOwner(uid: String) {
        val user = FirebaseConfig.getAuth().currentUser
        check(user != null && user.uid == uid && user.isEmailVerified &&
            user.email == "skmobileshoppyandelectronics@gmail.com")
    }

    private fun decode(v: JSONObject, depth: Int = 0): Any? {
        require(depth <= 20 && v.length() == 1)
        return when (val kind = v.keys().next()) {
            "null" -> { require(v.isNull(kind)); null }
            "string" -> v.getString(kind)
            "boolean" -> v.getBoolean(kind)
            "integer" -> v.getString(kind).toLong()
            "double" -> v.getString(kind).toDouble().also { require(it.isFinite()) }
            "timestamp" -> v.getJSONArray(kind).let { Timestamp(it.getString(0).toLong(), it.getInt(1)) }
            "array" -> v.getJSONArray(kind).let { arr ->
                (0 until arr.length()).map { decode(arr.getJSONObject(it), depth + 1) }
            }
            "map" -> v.getJSONObject(kind).let { map ->
                map.keys().asSequence().associateWith { decode(map.getJSONObject(it), depth + 1) }
            }
            else -> error("Unsupported catalog field type")
        }
    }

    // Deliberately limited to catalog recovery; never replays historical stock or transactions.
    suspend fun restoreMissing(context: Context, source: Uri, password: CharArray): Result =
        withContext(Dispatchers.IO) {
            try {
                val uid = FirebaseConfig.getAuth().currentUser?.uid ?: error("Sign in required")
                checkOwner(uid)
                val bytes = context.contentResolver.openInputStream(source)?.use {
                    BackupCipher.decryptVerified(it, password)
                } ?: error("Cannot read backup")
                try {
                    val root = JSONObject(bytes.toString(Charsets.UTF_8))
                    require(root.getInt("format") == 1)
                    require(root.getString("project") == com.google.firebase.FirebaseApp.getInstance().options.projectId)
                    require(root.getString("database") == context.getString(com.example.R.string.firestore_database_id))
                    val docs = root.getJSONArray("documents")
                    require(docs.length() == root.getInt("documentCount") && docs.length() <= 20000)
                    val paths = hashSetOf<String>()
                    val candidates = mutableListOf<Pair<String, Map<String, Any?>>>()
                    for (i in 0 until docs.length()) {
                        val entry = docs.getJSONObject(i)
                        val path = entry.getString("path")
                        val parts = path.split('/')
                        require(parts.size == 2 && parts[0] in allowed && parts[1].isNotBlank() &&
                            parts[1] != "." && parts[1] != ".." && paths.add(path))
                        val data = entry.getJSONObject("data")
                        require(data.has("map"))
                        if (parts[0] != "products" && parts[0] != "categories") continue
                        @Suppress("UNCHECKED_CAST")
                        val fields = (decode(data) as Map<String, Any?>).toMutableMap()
                        require((fields["name"] as? String)?.isNotBlank() == true)
                        fields["id"] = parts[1]
                        fields["active"] = false
                        fields["isActive"] = false
                        fields["updatedAt"] = FieldValue.serverTimestamp()
                        if (parts[0] == "products") {
                            fields["stock"] = 0L
                            fields["inStock"] = false
                            fields["stockStatus"] = "Out of Stock"
                            fields["stockUpdatedAt"] = FieldValue.serverTimestamp()
                        }
                        candidates.add(path to fields)
                    }
                    // One atomic transaction; reject larger restores instead of partially applying them.
                    require(candidates.size <= 100) { "Restore limited to 100 catalog records per file" }
                    if (candidates.isEmpty()) return@withContext Result(0, 0)
                    val db = FirebaseConfig.getFirestore(context)
                    checkOwner(uid)
                    db.runTransaction { transaction ->
                        checkOwner(uid)
                        val missing = candidates.filter { (path, _) ->
                            !transaction.get(db.document(path)).exists()
                        }
                        checkOwner(uid)
                        for ((path, fields) in missing) transaction.set(db.document(path), fields)
                        Result(missing.size, candidates.size - missing.size)
                    }.await()
                } finally {
                    bytes.fill(0)
                }
            } finally {
                password.fill(0.toChar())
            }
        }
}
