package dev.landen.env.feedback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * The pictures that go with feedback notes, copied into the app's own storage. They're drawn anew on
 * the way in, so what a photo says about where and when it was taken never comes along.
 */
class FeedbackPictures(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "feedback")
    private val last = AtomicLong()

    fun file(name: String) = File(dir, name)

    /** Copies a picture in and gives its name, or null when it can't be read. */
    suspend fun keep(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val picture = decode(ImageDecoder.createSource(app.contentResolver, uri), LONGEST)
            // Two pictures in the same millisecond still get names of their own.
            val name = "${last.updateAndGet { maxOf(it + 1, System.currentTimeMillis()) }}.jpg"
            dir.mkdirs()
            file(name).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            name
        }.onFailure { Log.w("EnvFeedback", "couldn't copy a picture: ${it.javaClass.simpleName}") }.getOrNull()
    }

    /** One of them, no longer than [longest] pixels a side. */
    suspend fun read(name: String, longest: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { decode(ImageDecoder.createSource(file(name)), longest) }.getOrNull()
    }

    private fun decode(source: ImageDecoder.Source, longest: Int): Bitmap = ImageDecoder.decodeBitmap(source) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = longest / maxOf(info.size.width, info.size.height).toFloat()
        if (scale < 1f) d.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
    }

    /** Pictures no note has go. New ones stay a day: the note they're for may not be saved yet. */
    fun tidy(used: Set<String>, now: Long = System.currentTimeMillis()) {
        dir.listFiles()?.forEach { if (it.name !in used && now - it.lastModified() > 24 * 60 * 60_000L) it.delete() }
    }

    private companion object {
        /** A whole screenshot of the phone fits in this, so its small text stays sharp. */
        const val LONGEST = 2400
    }
}
