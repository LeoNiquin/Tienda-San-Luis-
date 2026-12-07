package com.tiendasl.app

import android.app.Application

class TiendaSanLuisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        OneSignalManager.initialize(this)
    }
}
