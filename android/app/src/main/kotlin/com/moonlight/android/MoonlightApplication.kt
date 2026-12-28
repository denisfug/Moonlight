package com.moonlight.android

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.moonlight.android.data.addon.AddonSourceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Um carregador de capas só, com memória e disco, para rolar listas sem baixar nem decodificar de novo. */
class MoonlightApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        com.moonlight.android.data.Falls.watch(this)
        runCatching { com.moonlight.android.data.Films.scheduleClean(this) }
        CoroutineScope(Dispatchers.IO).launch { runCatching { AddonSourceManager.get(this@MoonlightApplication).seed(this@MoonlightApplication) } }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.2).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("covers")).maxSizeBytes(150L * 1024 * 1024).build() }
        .respectCacheHeaders(false)
        .build()
}
