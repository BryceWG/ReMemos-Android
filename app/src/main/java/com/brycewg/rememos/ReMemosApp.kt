package com.brycewg.rememos

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.brycewg.rememos.data.images.ImageAuthStore
import com.brycewg.rememos.data.images.buildReMemosImageLoader
import com.brycewg.rememos.data.share.SHARE_EXPORT_DIR_NAME
import com.brycewg.rememos.data.share.ShareExportCache
import com.brycewg.rememos.di.appModule
import java.io.File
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
        Thread(
            {
                runCatching {
                    ShareExportCache(File(cacheDir, SHARE_EXPORT_DIR_NAME))
                        .pruneOlderThan(System.currentTimeMillis())
                }
            },
            "share-export-cleanup",
        ).start()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        buildReMemosImageLoader(context, imageAuthStore)
}
