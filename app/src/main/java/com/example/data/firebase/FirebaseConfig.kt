package com.example.data.firebase

import android.content.Context
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

object FirebaseConfig {

    @Volatile
    private var firestoreInstance: FirebaseFirestore? = null

    fun isConfigured(context: Context): Boolean {
        return try {
            val dbId = context.getString(R.string.firestore_database_id)
            if (dbId.isBlank()) return false
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            FirebaseApp.getApps(context).isNotEmpty()
        } catch (e: Exception) {
            false
        }
    }

    fun databaseFor(app: FirebaseApp, productionDatabase: String): FirebaseFirestore {
        return if (com.example.BuildConfig.STAGING_ORDER_API.isNotEmpty()) {
            check(app.options.projectId == "sk-mobile-staging")
            FirebaseFirestore.getInstance(app)
        } else FirebaseFirestore.getInstance(app, productionDatabase)
    }

    fun getFirestore(context: Context): FirebaseFirestore {
        return firestoreInstance ?: synchronized(this) {
            firestoreInstance ?: databaseFor(
                FirebaseApp.getInstance(), context.getString(R.string.firestore_database_id)
            ).also { firestoreInstance = it }
        }
    }

    fun getAuth(): FirebaseAuth {
        return FirebaseAuth.getInstance()
    }
}
