package com.example.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.firebase.AndroidHomeVisibility
import com.example.data.firebase.AndroidHomeVisibilityStore
import com.example.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch

@Composable
fun AdminAndroidVisibilityPanel() {
    val context = LocalContext.current
    val store = remember(context) { AndroidHomeVisibilityStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var confirmed by remember { mutableStateOf<AndroidHomeVisibility?>(null) }
    var draft by remember { mutableStateOf<AndroidHomeVisibility?>(null) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    DisposableEffect(store) {
        val registration = runCatching {
            store.listen({ value ->
                if (draft == confirmed && !saving) draft = value
                confirmed = value
            }, { message = "Unable to sync display settings." })
        }.onFailure { message = "Unable to connect to settings." }.getOrNull()
        onDispose { registration?.remove() }
    }
    Card(
        modifier = Modifier.fillMaxWidth().testTag("android_home_visibility_controls"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = BlackSurface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Android Home Feature Visibility", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("Switches show or hide Coming Soon tiles only. Buying, exchange and selling remain disabled.",
                color = TextSecondary, fontSize = 12.sp)
            val value = draft
            if (value == null) Text("Waiting for confirmed settings...", color = TextSecondary, fontSize = 12.sp)
            else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("New Mobile", Modifier.weight(1f), color = TextMain)
                    Switch(value.newMobile, onCheckedChange = { draft = value.copy(newMobile = it) }, enabled = !saving)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Old Mobile Exchange", Modifier.weight(1f), color = TextMain)
                    Switch(value.exchange, onCheckedChange = { draft = value.copy(exchange = it) }, enabled = !saving)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Old Mobile Selling", Modifier.weight(1f), color = TextMain)
                    Switch(value.selling, onCheckedChange = { draft = value.copy(selling = it) }, enabled = !saving)
                }
                Button(enabled = !saving && value != confirmed, onClick = {
                    saving = true
                    scope.launch {
                        try {
                            val saved = store.save(value)
                            confirmed = saved
                            draft = saved
                            message = "Android display settings saved and verified."
                        } catch (e: TimeoutCancellationException) { message = "Save unconfirmed. Retry online." }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { message = "Save not confirmed. Check access and retry." }
                        finally { saving = false }
                    }
                }) { Text(if (saving) "Saving..." else "Save Android visibility") }
                TextButton(enabled = !saving && confirmed != null && value != confirmed, onClick = { draft = confirmed }) { Text("Discard changes") }
            }
            if (message.isNotBlank()) Text(message, color = TextSecondary, fontSize = 12.sp)
        }
    }
}
