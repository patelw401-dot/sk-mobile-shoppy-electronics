package com.example.admin.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.firebase.FirebaseConfig
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import org.json.JSONArray

private const val CAMPAIGN = "sk-new-year-2027"

/** Shared draft is deliberately distinct from any live campaign configuration. */
@Composable
internal fun SharedRewardDraftPanel(enabled: Boolean, onImport: (Triple<String, String, String>) -> Unit) {
    val owner = FirebaseConfig.getAuth().currentUser ?: return
    if (!owner.isEmailVerified || owner.email != "skmobileshoppyandelectronics@gmail.com") return
    val context = LocalContext.current
    val uid = owner.uid
    val db = remember(context) { FirebaseConfig.getFirestore(context) }
    val ref = remember(db) { db.collection("rewardDrafts").document(CAMPAIGN) }
    val scope = rememberCoroutineScope()
    var revision by remember(uid) { mutableStateOf<Long?>(null) }
    var shared by remember(uid) { mutableStateOf("") }
    var busy by remember(uid) { mutableStateOf(false) }
    var message by remember(uid) { mutableStateOf("") }
    var confirm by remember(uid) { mutableStateOf(false) }
    var confirmImport by remember(uid) { mutableStateOf(false) }
    fun sameOwner(): Boolean {
        val user = FirebaseConfig.getAuth().currentUser
        return user != null && user.uid == uid && user.isEmailVerified && user.email == owner.email
    }
    fun load() {
        busy = true
        scope.launch {
            try {
                check(sameOwner())
                val snap = ref.get(Source.SERVER).await()
                check(sameOwner())
                if (snap.exists()) {
                    check(snap.getBoolean("active") == false)
                    val rev = snap.getLong("revision") ?: error("Invalid revision")
                    val payload = snap.getString("payload") ?: error("Missing payload")
                    val data = JSONObject(payload)
                    check(data.getJSONObject("reward").getJSONArray("tiers").length() == 4)
                    check(data.getJSONArray("wheels").length() == 4)
                    revision = rev
                    shared = payload
                } else { revision = 0L; shared = "" }
                message = "Shared draft loaded. Campaign remains inactive."
            } catch (_: Exception) {
                revision = null; shared = ""; message = "Shared draft unavailable. Reload after checking access."
            } finally { busy = false }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Website + APK shared reward draft", style = MaterialTheme.typography.titleMedium)
            Text("INACTIVE • Manual sync only. Save the local reward and wheel drafts before uploading.")
            Text("Shared revision: " + (revision?.toString() ?: "Not loaded"))
            OutlinedButton(onClick = { load() }, enabled = enabled && !busy) { Text("Load shared draft") }
            if (shared.isNotBlank()) {
                val description = remember(shared) {
                    runCatching {
                        val data = JSONObject(shared)
                        val tiers = data.getJSONObject("reward").getJSONArray("tiers")
                        val wheels = data.getJSONArray("wheels")
                        (0..3).joinToString("\n") { i ->
                            val prizes = wheels.getJSONArray(i)
                            "Level ${i+1}: ₹" + tiers.getJSONObject(i).getString("minimum") +
                                " • " + (0 until prizes.length()).count { j -> prizes.getJSONArray(j).getString(0).isNotBlank() } + "/7 prizes"
                        }
                    }.getOrDefault("Invalid shared draft")
                }
                Text(description)
                OutlinedButton(onClick = { confirmImport = true }, enabled = enabled && !busy) { Text("Import into APK editors") }
            }
            Button(onClick = { confirm = true }, enabled = enabled && !busy && revision != null) {
                Text("Upload saved local drafts")
            }
            if (message.isNotBlank()) Text(message)
        }
    }
    if (confirmImport) AlertDialog(
        onDismissRequest = { confirmImport = false }, title = { Text("Import shared draft for editing?") },
        text = { Text("Unsaved local edits will be replaced. Saved local drafts stay unchanged until you press their Save buttons.") },
        dismissButton = { TextButton(onClick = { confirmImport = false }) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = {
            confirmImport = false
            try {
                check(sameOwner())
                val data = JSONObject(shared)
                val reward = data.getJSONObject("reward").apply { put("planned", false) }
                val wheels = data.getJSONArray("wheels")
                check(reward.getJSONArray("tiers").length() == 4 && wheels.length() == 4 && (0..3).all { wheels.getJSONArray(it).length() == 7 })
                onImport(Triple(uid, reward.toString(), wheels.toString()))
                message = "Imported for editing. Save both local drafts before uploading."
            } catch (_: Exception) { message = "Import failed. Reload shared draft." }
        }) { Text("Import") } }
    )
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, title = { Text("Replace shared inactive draft?") },
        text = { Text("This uploads saved APK drafts, not unsaved edits. Website edits at a newer revision will block this write. Local drafts are not replaced unless you explicitly import.") },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = {
            confirm = false
            val baseline = revision
            if (baseline != null && !busy) {
                busy = true
                scope.launch {
                    try {
                        check(sameOwner())
                        val reward = context.getSharedPreferences("new_year_reward_local_draft", Context.MODE_PRIVATE)
                            .getString("campaign_2027_" + uid, null) ?: error("Save reward draft first")
                        val wheels = context.getSharedPreferences("new_year_spin_draft", Context.MODE_PRIVATE)
                            .getString("wheels_2027_" + uid, null) ?: error("Save wheel draft first")
                        val r = JSONObject(reward).apply { put("planned", false) }
                        val w = JSONArray(wheels)
                        check(r.getJSONArray("tiers").length() == 4 && w.length() == 4 &&
                            (0..3).all { w.getJSONArray(it).length() == 7 })
                        val payload = JSONObject().put("reward",r).put("wheels",w).toString()
                        check(payload.length <= 16000)
                        val next = db.runTransaction { tx ->
                            check(sameOwner())
                            val snap = tx.get(ref)
                            val current = if (snap.exists()) snap.getLong("revision") ?: error("Invalid revision") else 0L
                            check(current == baseline) { "Shared draft changed; reload first" }
                            check(!snap.exists() || snap.getBoolean("active") == false)
                            if (snap.exists() && snap.getString("payload") == payload) return@runTransaction current
                            val n = current + 1
                            tx.set(ref, mapOf("payload" to payload, "revision" to n, "active" to false,
                                "updatedBy" to uid, "updatedAt" to FieldValue.serverTimestamp()))
                            n
                        }.await()
                        check(sameOwner())
                        revision = next; shared = payload
                        message = "Shared inactive draft saved."
                    } catch (e: Exception) {
                        revision = null; message = "Save failed. Reload shared draft; ensure both local drafts are saved."
                    } finally { busy = false }
                }
            }
        }) { Text("Upload draft") } }
    )
}
