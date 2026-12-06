package com.example.admin.backup

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.JsonWriter
import com.example.data.firebase.FirebaseConfig
import com.google.firebase.Timestamp
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.GeoPoint
import com.google.firebase.firestore.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStreamWriter
import java.util.UUID

/** Manual, non-atomic export of explicitly selected top-level Firestore collections.
 * No authentication accounts, storage objects or subcollections are exported.
 */
object DatabaseBackup {
    private val collections = listOf("products", "categories", "orders", "repairBookings",
        "customers", "productCosts", "orderCosts", "oldPhoneRequests", "settings",
        "repair_services", "reviews", "reels", "notifications")
    private const val owner = "skmobileshoppyandelectronics@gmail.com"
    private const val maxPlainBytes = 16L * 1024 * 1024

    private fun checkOwner(uid: String) {
        val user = FirebaseConfig.getAuth().currentUser
        check(user != null && user.uid == uid && user.isEmailVerified &&
            user.email == owner) { "Verified store owner required" }
    }

    private fun value(writer: JsonWriter, v: Any?) {
        writer.beginObject()
        when (v) {
            null -> writer.name("null").nullValue()
            is String -> writer.name("string").value(v)
            is Boolean -> writer.name("boolean").value(v)
            is Long -> writer.name("integer").value(v.toString())
            is Int -> writer.name("integer").value(v.toString())
            is Double -> writer.name("double").value(v.toString())
            is Timestamp -> {
                writer.name("timestamp").beginArray()
                writer.value(v.seconds.toString()).value(v.nanoseconds.toLong()).endArray()
            }
            is GeoPoint -> {
                writer.name("geo").beginArray()
                writer.value(v.latitude).value(v.longitude).endArray()
            }
            is Blob -> writer.name("bytes").value(Base64.encodeToString(v.toBytes(), Base64.NO_WRAP))
            is DocumentReference -> writer.name("reference").value(v.path)
            is List<*> -> {
                writer.name("array").beginArray()
                v.forEach { value(writer, it) }
                writer.endArray()
            }
            is Map<*, *> -> {
                writer.name("map").beginObject()
                v.forEach { (k, item) -> writer.name(k as String); value(writer, item) }
                writer.endObject()
            }
            else -> error("Unsupported Firestore field type")
        }
        writer.endObject()
    }

    suspend fun export(context: Context, destination: Uri, password: CharArray): Int =
        withContext(Dispatchers.IO) {
            val uid = FirebaseConfig.getAuth().currentUser?.uid ?: error("Sign in required")
            checkOwner(uid)
            val db = FirebaseConfig.getFirestore(context)
            val temp = File(context.cacheDir, "backup-" + UUID.randomUUID() + ".enc")
            var total = 0
            try {
                // Collect one bounded page at a time. Only ciphertext touches the temporary file.
                // The coroutine performs server reads outside the non-suspending encryption callback.
                val saltData = java.io.ByteArrayOutputStream()
                val bounded = object : java.io.OutputStream() {
                    private var count = 0L
                    override fun write(b: Int) {
                        check(++count <= maxPlainBytes) { "Backup exceeds size limit" }
                        saltData.write(b)
                    }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        check(count + len <= maxPlainBytes) { "Backup exceeds size limit" }
                        count += len
                        saltData.write(b, off, len)
                    }
                }
                val writer = JsonWriter(OutputStreamWriter(bounded, Charsets.UTF_8))
                writer.serializeNulls = true
                writer.beginObject()
                writer.name("format").value(1L)
                writer.name("project").value(com.google.firebase.FirebaseApp.getInstance().options.projectId)
                writer.name("database").value(context.getString(com.example.R.string.firestore_database_id))
                writer.name("createdAtMillis").value(System.currentTimeMillis())
                writer.name("documents").beginArray()
                for (collection in collections) {
                    var last: com.google.firebase.firestore.DocumentSnapshot? = null
                    while (true) {
                        checkOwner(uid)
                        val query = db.collection(collection).orderBy(FieldPath.documentId()).limit(25)
                        val cursor = last
                        val page = (if (cursor == null) query else query.startAfter(cursor))
                            .get(Source.SERVER).await().documents
                        checkOwner(uid)
                        if (page.isEmpty()) break
                        for (doc in page) {
                            writer.beginObject()
                            writer.name("path").value(doc.reference.path)
                            writer.name("data")
                            val fields = doc.data ?: error("Missing document data")
                            // Device registration is not portable backup data.
                            value(writer, if (collection == "customers") fields - "pushToken" else fields)
                            writer.endObject()
                            total++
                        }
                        writer.flush()
                        last = page.last()
                        if (page.size < 25) break
                    }
                }
                writer.endArray()
                writer.name("documentCount").value(total.toLong())
                writer.endObject()
                writer.close()
                val plaintext = saltData.toByteArray()
                try {
                    checkOwner(uid)
                    temp.outputStream().use { out ->
                        BackupCipher.encrypt(out, password) { it.write(plaintext) }
                    }
                } finally {
                    plaintext.fill(0)
                    saltData.reset()
                }
                checkOwner(uid)
                context.contentResolver.openOutputStream(destination, "wt")?.use { output ->
                    temp.inputStream().use { input -> input.copyTo(output) }
                } ?: error("Could not open backup destination")
                total
            } finally {
                password.fill('\u0000')
                temp.delete()
            }
        }
}
