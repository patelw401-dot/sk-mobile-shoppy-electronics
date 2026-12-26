package com.example

import android.app.Application
import com.example.data.service.DataServiceLocator
import com.example.data.storage.LocalStorageManager

class SKMobileApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.STAGING_ORDER_API.isNotEmpty()) {
            val app = checkNotNull(com.google.firebase.FirebaseApp.initializeApp(this))
            check(app.options.projectId == "sk-mobile-staging" &&
                app.options.applicationId == "1:624079731549:android:aa726c5a93a943526786b4") {
                "Staging requires the sk-mobile-staging Android Firebase configuration."
            }
        }
        LocalStorageManager.getInstance(applicationContext)
        DataServiceLocator.initialize(applicationContext)
    }
}
