package com.tiendasl.app

import android.app.Application
import android.content.Context
import com.onesignal.OneSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Centraliza el acceso a OneSignal. Solo la cuenta administradora se identifica
 * para recibir avisos de pedidos; los clientes públicos no se suscriben como admin.
 */
object OneSignalManager {
    private const val APP_ID = "f2dede6c-6d7c-4349-b9f1-0a0374caa288"
    private const val ADMIN_EXTERNAL_ID = "bicenta-admin"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var initialized = false

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            OneSignal.initWithContext(context.applicationContext, APP_ID)
            initialized = true
        }
    }

    fun loginAdmin() {
        if (!initialized) return
        scope.launch {
            runCatching {
                OneSignal.login(ADMIN_EXTERNAL_ID)
                OneSignal.Notifications.requestPermission(false)
            }
        }
    }

    fun logout() {
        if (!initialized) return
        scope.launch { runCatching { OneSignal.logout() } }
    }
}

class TiendaSanLuisApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        OneSignalManager.initialize(this)
    }
}
