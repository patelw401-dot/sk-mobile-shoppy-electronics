package com.example.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.firebase.FirebaseConfig
import com.example.ui.theme.LightTextPrimary
import com.example.ui.theme.LightTextSecondary
import com.example.ui.theme.ShopPrimaryBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private val reportClient by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
}

private suspend fun loadDownloads() = withContext(Dispatchers.IO) {
    check(com.google.firebase.FirebaseApp.getInstance().options.projectId == "gen-lang-client-0232823199")
    val auth = FirebaseConfig.getAuth()
    val user = checkNotNull(auth.currentUser)
    val token = checkNotNull(user.getIdToken(false).await().token)
    val request = Request.Builder()
        .url("https://sk-mobile-photos.patelw401.workers.dev/downloads/report")
        .header("Authorization", "Bearer $token").build()
    reportClient.newCall(request).execute().use { response ->
        check(response.isSuccessful && auth.currentUser?.uid == user.uid)
        val days = JSONObject(response.body?.string().orEmpty()).getJSONArray("days")
        check(days.length() == 7)
        List(days.length()) { i ->
            val row = days.getJSONObject(i)
            row.getString("date") to if (row.isNull("count")) "—" else row.getInt("count").toString()
        }
    }
}

@Composable
internal fun DownloadReportCard() {
    var refresh by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(refresh) {
        loading = true
        try { rows = loadDownloads() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { rows = null }
        finally { loading = false }
    }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Website APK downloads · 7 days (IST)", color = LightTextPrimary, fontWeight = FontWeight.Bold)
            Text("One download start per browser each day. Excludes direct links and app updates. Installs are not measured.", color = LightTextSecondary, style = MaterialTheme.typography.bodySmall)
            if (loading) Text("Loading…", color = LightTextSecondary)
            else if (rows == null) Text("Download report unavailable.", color = LightTextSecondary)
            else rows?.forEachIndexed { i, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(when(i) { 0 -> "Today · "; 1 -> "Yesterday · "; else -> "" } + row.first, color = LightTextPrimary)
                    Text(row.second, color = ShopPrimaryBlue, fontWeight = FontWeight.Bold)
                }
            }
            Text("—  No data before tracking began", color = LightTextSecondary, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { refresh++ }, enabled = !loading) { Text("Refresh downloads") }
        }
    }
}
