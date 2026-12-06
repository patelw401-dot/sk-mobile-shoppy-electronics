package com.example.notification

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.data.firebase.FirebaseConfig
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging

object PushRegistration {
    fun sync(context: Context) {
        val app = context.applicationContext
        if (!FirebaseConfig.isConfigured(app)) return
        val messaging = FirebaseMessaging.getInstance()
        val user = FirebaseConfig.getAuth().currentUser
        val allowed = (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(app).areNotificationsEnabled()
        if (!allowed || user == null) {
            messaging.isAutoInitEnabled = false
            return
        }
        messaging.isAutoInitEnabled = true
        val uid = user.uid
        messaging.token.addOnSuccessListener { token ->
            save(app, uid, token)
        }
    }

    fun onToken(context: Context, token: String) {
        val uid = FirebaseConfig.getAuth().currentUser?.uid ?: return
        save(context.applicationContext, uid, token)
    }

    private fun save(context: Context, uid: String, token: String) {
        if (FirebaseConfig.getAuth().currentUser?.uid != uid) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (token.isBlank()) return
        val prefs = context.getSharedPreferences("push_registration", Context.MODE_PRIVATE)
        if (prefs.getString("uid", null) == uid && prefs.getString("token", null) == token) return
        FirebaseConfig.getFirestore(context).collection("customers").document(uid)
            .set(mapOf("pushToken" to token), SetOptions.merge())
            .addOnSuccessListener {
                if (FirebaseConfig.getAuth().currentUser?.uid == uid) {
                    prefs.edit().putString("uid", uid).putString("token", token).apply()
                }
            }
    }
}
