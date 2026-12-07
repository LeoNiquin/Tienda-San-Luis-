package com.tiendasl.app

import android.app.Application
import com.onesignal.OneSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class TiendaSanLuisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        OneSignal.initWithContext(this, "f2dede6c-6d7c-4349-b9f1-0a0374caa288")
        CoroutineScope(Dispatchers.IO).launch {
            OneSignal.Notifications.requestPermission(true)
        }
    }
}
