package com.brycewg.rememos

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.brycewg.rememos.data.images.ImageAuthStore
import com.brycewg.rememos.data.images.buildReMemosImageLoader
import com.brycewg.rememos.di.appModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class ReMemosApp : Application(), SingletonImageLoader.Factory {
    val imageAuthStore = ImageAuthStore()

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@ReMemosApp)
            modules(appModule)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        buildReMemosImageLoader(context, imageAuthStore)
}
