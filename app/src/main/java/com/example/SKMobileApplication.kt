package com.example

import android.app.Application
import com.example.data.service.DataServiceLocator
import com.example.data.storage.LocalStorageManager

class SKMobileApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.STAGING_ORDER_API.isNotEmpty()) {
            check(com.google.firebase.FirebaseApp.getInstance().options.projectId == "sk-mobile-staging") {
                "Staging requires the sk-mobile-staging Android Firebase configuration."
            }
        }
        LocalStorageManager.getInstance(applicationContext)
        DataServiceLocator.initialize(applicationContext)
    }
}
