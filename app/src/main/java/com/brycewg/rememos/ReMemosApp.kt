package com.brycewg.rememos

import android.app.Application
import com.brycewg.rememos.di.appModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class ReMemosApp : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@ReMemosApp)
            modules(appModule)
        }
    }
}
