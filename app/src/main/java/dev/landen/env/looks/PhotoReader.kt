package dev.landen.env.looks

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Trace
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.edit
import dev.landen.env.core.theme.Contrast
import java.io.File
import kotlin.math.roundToInt

/** A picture ready to draw. [brightness] is how light its light parts are, 0 to 1. */
class Picture(val image: ImageBitmap, val brightness: Float)

/**
 * Turns a photo into exactly what the screen shows: the right way up, cut to the screen's shape around
 * the faces in it, no bigger than the screen, and already with the graphics chip. A whole photo is
 * three times that, and handing one over in the middle of a move is what made Home stutter.
 *
 * Each photo is looked at for faces once; where they are is kept in a small file of its own.
 */
class PhotoReader(private val context: Context, private val finder: FaceFinder) {
    private val found = context.getSharedPreferences("photo_faces", Context.MODE_PRIVATE)

    /** Everything off the main thread. Null when the photo can't be read. */
    fun read(uri: Uri, screenW: Int, screenH: Int): Picture? = runCatching { trace("photo opened") { open(uri, screenW, screenH) } }
        .onFailure { Log.w("EnvPhotos", "couldn't open a photo: ${it.javaClass.simpleName}") }.getOrNull()

    internal fun open(uri: Uri, screenW: Int, screenH: Int): Picture {
        val upright = cut(uri, screenW, screenH)
        val brightness = brightness(upright)
        // On its way to the graphics chip here, not on the first frame that draws it.
        val quick = runCatching { trace("photo sent ahead") { upright.copy(Bitmap.Config.HARDWARE, false) } }.getOrNull()
        return Picture((quick ?: upright).asImageBitmap(), brightness)
    }

    /** Saves what the screen would show of a photo, for the lock screen. False when the photo can't be read. */
    fun saveCut(uri: Uri, file: File, screenW: Int, screenH: Int): Boolean = runCatching {
        file.outputStream().use { cut(uri, screenW, screenH).compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }.getOrDefault(false)

    /** The part of a photo that fills the screen, the right way up. */
    private fun cut(uri: Uri, screenW: Int, screenH: Int): Bitmap {
        val known = facesIn(uri)
        val turn = known?.turn ?: 0
        val cut = decode(uri) { w, h ->
            val (uw, uh) = if (turn % 180 == 0) w to h else h to w // its size once it's turned
            // A photo cropped since then has another size: its old faces say nothing, so it's looked at again next time.
            val same = known?.width == w && known.height == h
            if (known != null && !same) found.edit { remove(key(uri)) }
            val faces = if (same) known?.faces.orEmpty() else emptyList()
            val win = FaceCrop.window(uw, uh, faces, screenW, screenH)
            val scale = maxOf(screenW / (uw * win.width), screenH / (uh * win.height)).coerceAtMost(1f)
            val full = (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
            full to unturned(win, turn).let { c ->
                val left = (c.left * full.first).roundToInt().coerceIn(0, full.first - 1)
                val top = (c.top * full.second).roundToInt().coerceIn(0, full.second - 1)
                Rect(left, top, (left + (c.width * full.first).roundToInt()).coerceIn(left + 1, full.first), (top + (c.height * full.second).roundToInt()).coerceIn(top + 1, full.second))
            }
        }
        return turned(cut, turn)
    }

    /** True once [uri] has been looked at. */
    fun knows(uri: Uri): Boolean = found.contains(key(uri))

    fun rest() = finder.rest()

    /** The faces in a photo: from the file if it was looked at before, else it looks now. Null if it can't. */
    fun facesIn(uri: Uri): PhotoFaces? {
        val key = key(uri)
        PhotoFaces.decode(found.getString(key, null))?.let { return it }
        var size = 0 to 0
        val small = runCatching {
            decode(uri) { w, h ->
                size = w to h
                val scale = (LOOK_AT / maxOf(w, h).toFloat()).coerceAtMost(1f)
                val s = (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
                s to null
            }
        }.getOrNull() ?: return null
        // ML Kit wants at least 32 pixels each way.
        val straight = if (small.width < 32 || small.height < 32) emptyList() else finder.find(small) ?: return null
        fun faces(l: List<FoundFace>) = l.map { it.box }
        fun lean(l: List<FoundFace>) = if (l.isEmpty()) 180f else l.map { it.lean }.average().toFloat()
        var result = PhotoFaces(size.first, size.second, 0, faces(straight))
        if (small.width > small.height && lean(straight) > ON_ITS_SIDE && lostItsWayUp(uri)) {
            // A copy from build 106 or before: an upright photo lies on its side in there. The faces say which way is up.
            val (turn, best) = listOf(90, 270).map { t -> t to finder.find(turned(small, t)).orEmpty() }.minBy { (_, l) -> lean(l) }
            if (lean(best) < 90f - ON_ITS_SIDE) result = result.copy(turn = turn, faces = faces(best))
        }
        found.edit {
            if (found.all.size > MOST_KEPT) clear()
            putString(key, result.encode())
        }
        return result
    }

    /** Copies a photo in, the right way up and just big enough to fill the screen however it's cut. */
    fun copy(uri: Uri, file: File, screenW: Int, screenH: Int): Boolean = runCatching {
        val b = decode(uri) { w, h ->
            val scale = minOf(maxOf(screenW / w.toFloat(), screenH / h.toFloat()), LONGEST_COPY / maxOf(w, h).toFloat(), 1f)
            ((w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)) to null
        }
        file.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        // Says it's upright, so it's never taken for one of the older copies.
        ExifInterface(file.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "1") }.saveAttributes()
        true
    }.getOrDefault(false)

    /** [plan] gets the photo's size (the right way up) and says how big to make it and which part to keep (null = all). */
    private fun decode(uri: Uri, plan: (Int, Int) -> Pair<Pair<Int, Int>, Rect?>): Bitmap {
        val source = if (uri.scheme == "file") ImageDecoder.createSource(File(uri.path!!)) else ImageDecoder.createSource(context.contentResolver, uri)
        // ImageDecoder follows the photo's own "this way up" note; BitmapFactory doesn't.
        val b = ImageDecoder.decodeBitmap(source) { d, info, _ ->
            val (size, crop) = plan(info.size.width, info.size.height)
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            d.setTargetSize(size.first, size.second)
            if (crop != null) d.crop = crop
        }
        runCatching { b.gainmap = null } // the extra brightness Samsung saves for HDR screens
        return b
    }

    /** Names a piece of work in a system trace, for scripts/pictures-test.sh. */
    private inline fun <T> trace(name: String, block: () -> T): T {
        Trace.beginSection(name)
        try {
            return block()
        } finally {
            Trace.endSection()
        }
    }

    private fun turned(b: Bitmap, turn: Int): Bitmap =
        if (turn == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turn.toFloat()) }, true)

    /** Only copies made here can have lost it, and copies made since build 106 carry it. */
    private fun lostItsWayUp(uri: Uri): Boolean = uri.scheme == "file" && runCatching {
        ExifInterface(uri.path!!).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) == 0
    }.getOrDefault(false)

    private fun key(uri: Uri): String = if (uri.scheme == "file") "$uri@${File(uri.path!!).lastModified()}" else uri.toString()

    /** How light the light parts are, 0 to 1: nine tenths of the picture is darker than this. */
    private fun brightness(b: Bitmap): Float {
        val small = Bitmap.createScaledBitmap(b, 24, 48, true)
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        return px.map { Contrast.luminance(it) }.sorted()[px.size * 9 / 10].toFloat()
    }

    companion object {
        /** Faces are looked for in a copy with this long a side. */
        private const val LOOK_AT = 1600
        private const val LONGEST_COPY = 5000
        private const val MOST_KEPT = 3000
        /** Faces leaning more than this many degrees mean the photo does, not the people in it. */
        private const val ON_ITS_SIDE = 60f

        /** Where a part of the turned photo is in the photo as it's stored. */
        fun unturned(w: FaceCrop.Window, turn: Int): FaceCrop.Window = when (turn) {
            90 -> FaceCrop.Window(w.top, 1f - w.left - w.width, w.height, w.width)
            270 -> FaceCrop.Window(1f - w.top - w.height, w.left, w.height, w.width)
            else -> w
        }
    }
}
