package dev.landen.env.looks

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** What sits behind Home while a mode is on. */
enum class Backdrop(val title: String, val blurb: String) {
    Wallpaper("Wallpaper", "Your wallpaper on Home, dark space around the other rooms"),
    Tinted("Tinted", "Your wallpaper on Home, space tinted with the mode's color"),
    Gradient("Color", "Your wallpaper on Home, space glowing in the mode's color"),
    Photo("Photo", "A picture you pick, on Home only"),
}

/**
 * How a mode looks: the backdrop behind Home, how dark it is, and (with the Shizuku extras turned
 * on) grayscale and a quieter status bar. Kept in a small prefs file, not the database, so a
 * storage problem never changes how Home looks.
 */
data class ModeLook(
    val backdrop: Backdrop = Backdrop.Tinted,
    /** 0 = no shade, 0.8 = very dark. */
    val dim: Float = 0.3f,
    /** Needs the Shizuku extras. Turns the whole screen gray while this mode is on. */
    val grayscale: Boolean = false,
    /** Needs the Shizuku extras. Hides most status bar icons while this mode is on (Samsung may ignore it). */
    val quietStatusBar: Boolean = false,
)

object ModeLookCodec {
    fun encode(l: ModeLook): String = listOf(l.backdrop.name, "%.2f".format(java.util.Locale.US, l.dim), l.grayscale, l.quietStatusBar).joinToString("|")

    fun decode(s: String?): ModeLook? {
        val parts = s?.split('|') ?: return null
        if (parts.size < 2) return null
        val backdrop = Backdrop.entries.firstOrNull { it.name == parts[0] } ?: return null
        return ModeLook(
            backdrop = backdrop,
            dim = parts[1].toFloatOrNull()?.coerceIn(0f, 0.85f) ?: 0.3f,
            grayscale = parts.getOrNull(2) == "true",
            quietStatusBar = parts.getOrNull(3) == "true",
        )
    }
}

class ModeLooksStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("mode_looks", Context.MODE_PRIVATE)
    private val _looks = MutableStateFlow(readAll())
    val looks: StateFlow<Map<Long, ModeLook>> = _looks.asStateFlow()

    /** Bumped when a photo changes, so Home reloads it. */
    private val _photoVersion = MutableStateFlow(prefs.getInt("photo_version", 0))
    val photoVersion: StateFlow<Int> = _photoVersion.asStateFlow()

    fun get(modeId: Long): ModeLook = _looks.value[modeId] ?: ModeLook()

    fun set(modeId: Long, look: ModeLook) {
        prefs.edit { putString("look_$modeId", ModeLookCodec.encode(look)) }
        _looks.value = _looks.value + (modeId to look)
    }

    private fun readAll(): Map<Long, ModeLook> = prefs.all.mapNotNull { (k, v) ->
        val id = k.removePrefix("look_").takeIf { k.startsWith("look_") }?.toLongOrNull() ?: return@mapNotNull null
        ModeLookCodec.decode(v as? String)?.let { id to it }
    }.toMap()

    fun photoFile(modeId: Long): File = File(File(context.filesDir, "looks"), "mode-$modeId.jpg")

    /** Copies a picked image in, scaled down to screen size. Returns false if it couldn't be read. */
    suspend fun savePhoto(modeId: Long, uri: Uri, resolver: ContentResolver): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            if (longest <= 0) return@runCatching false
            var sample = 1
            while (longest / (sample * 2) >= 2000) sample *= 2
            val bitmap = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching false
            val file = photoFile(modeId)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            bitmap.recycle()
            tmp.renameTo(file)
            bumpPhoto()
            true
        }.getOrDefault(false)
    }

    fun deletePhoto(modeId: Long) {
        runCatching { photoFile(modeId).delete() }
        bumpPhoto()
    }

    /** Decodes this mode's photo at roughly screen size, or null. Call off the main thread. */
    fun loadPhoto(modeId: Long, maxPx: Int): Bitmap? = runCatching {
        val file = photoFile(modeId)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private fun bumpPhoto() {
        val next = _photoVersion.value + 1
        prefs.edit { putInt("photo_version", next) }
        _photoVersion.value = next
    }
}
