package com.brycewg.rememos.data.images

import android.content.Context
import coil3.SingletonImageLoader

fun interface ImageCacheCleaner {
    fun clear()
}

/** Clears Coil's memory and disk caches when the signed-in account changes or logs out. */
class ImageCacheManager(
    private val context: Context,
) : ImageCacheCleaner {
    override fun clear() {
        val loader = SingletonImageLoader.get(context)
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }
}
