package com.example.admin.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.admin.backup.DatabaseBackup
import com.example.data.firebase.FirebaseConfig
import com.example.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AdminBackupCard() {
    val context = LocalContext.current
    val owner = FirebaseConfig.getAuth().currentUser
    if (owner?.isEmailVerified != true || owner.email != "skmobileshoppyandelectronics@gmail.com") return
    val scope = rememberCoroutineScope()
    var show by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val secret = password.toCharArray()
        password = ""
        confirmation = ""
        pending = false
        show = false
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    require(secret.size >= 12) { "Backup password lost during file selection" }
                    val count = DatabaseBackup.export(context.applicationContext, uri, secret)
                    result = "Backup saved: $count documents."
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    result = "Backup failed: " + backupErrorReason(error) + ". Do not use the incomplete file."
                } finally {
                    secret.fill(0.toChar())
                    busy = false
                }
            }
        } else {
            secret.fill(0.toChar())
            result = "Backup cancelled."
        }
    }
    var previewUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var previewPassword by remember { mutableStateOf("") }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        previewPassword = ""
        previewUri = uri
    }
    if (previewUri != null) {
        AlertDialog(
            onDismissRequest = { previewUri = null; previewPassword = "" },
            title = { Text("Verify backup file") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Read-only preview. Nothing will be restored or overwritten.")
                    OutlinedTextField(previewPassword, { previewPassword = it },
                        label = { Text("Backup password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
            },
            confirmButton = {
                TextButton(enabled = previewPassword.length >= 12 && !busy, onClick = {
                    val uri = previewUri ?: return@TextButton
                    val secret = previewPassword.toCharArray()
                    previewPassword = ""
                    previewUri = null
                    busy = true
                    scope.launch {
                        try {
                            val summary = com.example.admin.backup.BackupPreview.inspect(context.applicationContext, uri, secret)
                            result = "Backup verified: ${summary.documentCount} documents. " +
                                summary.collections.entries.joinToString(", ") { "${it.key}: ${it.value}" } +
                                ". No database changes."
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Exception) {
                            result = "Verification failed: " + backupErrorReason(error)
                        } finally {
                            secret.fill(0.toChar())
                            busy = false
                        }
                    }
                }) { Text("Verify only") }
            },
            dismissButton = { TextButton(onClick = { previewUri = null; previewPassword = "" }) { Text("Cancel") } }
        )
    }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var restorePassword by remember { mutableStateOf("") }
    var restoreConfirmed by remember { mutableStateOf(false) }
    val selectRestore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        restorePassword = ""
        restoreConfirmed = false
        restoreUri = uri
    }
    if (restoreUri != null) {
        AlertDialog(
            onDismissRequest = { restoreUri = null; restorePassword = "" },
            title = { Text("Recover all missing catalog records") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).then(Modifier), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Verify the backup first. Product and category IDs are read automatically from the file. Existing records are skipped. Recovered products start inactive with zero stock. Orders, payments and other collections are excluded. Recovery can be partial if interrupted; retry safely with the same file.")
                    OutlinedTextField(restorePassword, { restorePassword = it }, label = { Text("Backup password") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    Row {
                        Checkbox(checked = restoreConfirmed, onCheckedChange = { restoreConfirmed = it })
                        Text("I confirm recovery of all missing products and categories only.")
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && restoreConfirmed && restorePassword.length >= 12, onClick = {
                    val uri = restoreUri ?: return@TextButton
                    val secret = restorePassword.toCharArray()
                    restoreUri = null
                    restorePassword = ""
                    busy = true
                    scope.launch {
                        try {
                            val recovered = com.example.admin.backup.CatalogRestore.restoreMissing(context.applicationContext, uri, secret)
                            result = "Recovery finished: ${recovered.created} created, ${recovered.skipped} existing skipped."
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Exception) {
                            result = "Recovery failed: " + backupErrorReason(error) + ". Some records may already be recovered; refresh inventory before retrying."
                        } finally {
                            secret.fill(0.toChar())
                            busy = false
                        }
                    }
                }) { Text("Recover missing catalog") }
            },
            dismissButton = { TextButton(onClick = { restoreUri = null; restorePassword = "" }) { Text("Cancel") } }
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth().testTag("admin_backup_card"),
        colors = CardDefaults.cardColors(containerColor = BlackSurface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Database Backup", color = TextMain)
            Text("Manual encrypted export of selected Firestore records, including the private financial journal. Uses server reads. Not a complete database snapshot. Payment sessions, receipts, Auth and Storage require separate managed backups.", color = TextSecondary)
            Button(enabled = !busy && !pending, onClick = {
                password = ""
                confirmation = ""
                show = true
            }) { Text("Download Backup") }
            OutlinedButton(enabled = !busy && !pending && !show, onClick = {
                openBackup.launch(arrayOf("application/octet-stream", "*/*"))
            }) { Text("Verify Backup File") }
            OutlinedButton(enabled = !busy && !pending && !show, onClick = { selectRestore.launch(arrayOf("*/*")) }) { Text("Restore All Missing Products / Categories") }
            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("Processing backup. Keep this screen open.", color = TextSecondary)
            }
            if (result.isNotEmpty()) Text(result, color = TextMain)
        }
    }
    if (show) {
        AlertDialog(
            onDismissRequest = { if (!pending) { show = false; password = ""; confirmation = "" } },
            title = { Text("Protect your backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Use a unique password of at least 12 characters. Keep it separately; it cannot be recovered. Excludes Auth accounts, Storage files, private gateway state and subcollections. Maximum export size: 16 MB.")
                    OutlinedTextField(password, { password = it }, label = { Text("Backup password") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    OutlinedTextField(confirmation, { confirmation = it }, label = { Text("Confirm password") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
            },
            confirmButton = {
                TextButton(enabled = !pending && password.length >= 12 && password == confirmation, onClick = {
                    pending = true
                    launcher.launch("sk-mobile-backup-${System.currentTimeMillis()}.skbackup")
                }) { Text("Choose save location") }
            },
            dismissButton = {
                TextButton(enabled = !pending, onClick = { show = false; password = ""; confirmation = "" }) { Text("Cancel") }
            }
        )
    }
}


// Safe diagnostics: never display raw exception messages, paths, document data or credentials.
private fun backupErrorReason(error: Exception): String {
    val causes = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
    val firestore = causes.filterIsInstance<com.google.firebase.firestore.FirebaseFirestoreException>().firstOrNull()
    if (firestore != null) return when (firestore.code) {
        com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> "Firebase quota or resource limit reached (RESOURCE_EXHAUSTED)"
        com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED -> "Firebase permission denied (PERMISSION_DENIED)"
        com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAUTHENTICATED -> "Shop owner sign-in expired (UNAUTHENTICATED)"
        com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE -> "Firebase unavailable or network interrupted (UNAVAILABLE)"
        else -> "Firebase request failed (" + firestore.code.name + ")"
    }
    if (causes.any { it is javax.crypto.AEADBadTagException || it is javax.crypto.BadPaddingException }) return "Wrong password or damaged encrypted file (AUTH_TAG)"
    if (causes.any { it is java.io.EOFException }) return "Incomplete backup file (TRUNCATED)"
    if (causes.any { it is java.io.FileNotFoundException || it is SecurityException }) return "File access denied or file unavailable (FILE_ACCESS)"
    if (causes.any { it.message == "Backup password lost during file selection" }) return "Password was cleared during file selection; reopen backup and try again (PASSWORD_STATE)"
    if (causes.any { it.message == "Backup exceeds size limit" || it.message == "Backup exceeds preview size limit" }) return "Backup exceeds 16 MB limit (SIZE_LIMIT)"
    if (causes.any { it.message == "Unsupported Firestore field type" || it.message == "Unsupported catalog field type" }) return "Unsupported database field type (FIELD_TYPE)"
    if (causes.any { it.message == "Unsupported backup format" }) return "Wrong or unsupported backup file format (FORMAT)"
    if (causes.any { it.message == "Verified store owner required" || it.message == "Sign in required" }) return "Verified shop owner sign-in required (OWNER)"
    if (causes.any { it is org.json.JSONException }) return "Invalid backup record structure (JSON)"
    if (causes.any { it is java.io.IOException }) return "File read or write failed (IO)"
    if (causes.any { it is java.security.GeneralSecurityException }) return "Encryption or decryption error (CRYPTO)"
    if (causes.any { it is IllegalArgumentException || it is IllegalStateException }) return "Backup validation failed (VALIDATION)"
    return "Unexpected backup operation error (UNKNOWN)"
}
