package com.auraline.app

import android.app.Application
import com.auraline.app.di.AuraLineModule

class AuraLineApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        AuraLineModule.warmUp(this)
    }
}
