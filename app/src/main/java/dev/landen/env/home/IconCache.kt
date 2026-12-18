package dev.landen.env.home

import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Real app icons, loaded off the main thread and kept in a memory cache (about 24 MB max). */
class IconCache(
    private val apps: LauncherAppRepository,
    private val sizePx: Int,
) {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun peek(key: String): ImageBitmap? = cache.get(key)

    suspend fun load(key: String): ImageBitmap? {
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                apps.info(key)?.getBadgedIcon(0)?.toBitmap(sizePx, sizePx)?.asImageBitmap()
            }.getOrNull()
        }?.also { cache.put(key, it) }
    }

    fun clear() = cache.evictAll()
}
