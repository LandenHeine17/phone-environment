package dev.landen.env.looks

import kotlin.math.abs

/** Where a face is in a photo, as parts of its width and height (0 to 1). */
data class FaceBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * What was found in a photo: its size, a quarter turn it still needs ([turn] degrees to the right,
 * for copies that lost their "this way up" note), and the faces once it's turned.
 */
data class PhotoFaces(val width: Int, val height: Int, val turn: Int = 0, val faces: List<FaceBox> = emptyList()) {
    fun encode(): String = "$width,$height,$turn;" + faces.joinToString(";") { "${it.left},${it.top},${it.right},${it.bottom}" }

    companion object {
        fun decode(s: String?): PhotoFaces? = runCatching {
            val parts = s!!.split(';')
            val (w, h, turn) = parts[0].split(',').map { it.toInt() }
            PhotoFaces(w, h, turn, parts.drop(1).filter { it.isNotEmpty() }.map { f -> f.split(',').map { it.toFloat() }.let { FaceBox(it[0], it[1], it[2], it[3]) } })
        }.getOrNull()
    }
}

/**
 * Picks which part of a photo a tall screen shows. A photo is wider than the screen, so most of it has
 * to go; this keeps the part with the faces in it: as many whole ones as fit, bigger ones first, and
 * none sliced at the edge if that can be helped. No faces: the middle. Plain math, unit tested.
 */
object FaceCrop {
    /** A part of the photo, as parts of its width and height. */
    data class Window(val left: Float, val top: Float, val width: Float, val height: Float)

    private class Span(val from: Float, val to: Float, val weight: Float)

    fun window(width: Int, height: Int, faces: List<FaceBox>, screenW: Int, screenH: Int): Window {
        val photo = width.toFloat() / height
        val screen = screenW.toFloat() / screenH
        // Bigger faces are closer to the camera, so they count for more.
        fun weight(f: FaceBox) = (f.bottom - f.top).coerceAtLeast(0.001f)
        return if (photo >= screen) {
            val w = screen / photo
            // A little room on both sides, for ears and hair.
            val spans = faces.map { f -> ((f.right - f.left) * 0.2f).let { Span(f.left - it, f.right + it, weight(f)) } }
            Window(slide(w, spans, 0.5f), 0f, w, 1f)
        } else {
            val h = photo / screen
            val spans = faces.map { f -> (f.bottom - f.top).let { Span(f.top - it * 0.4f, f.bottom + it * 0.15f, weight(f)) } }
            // Faces a bit above the middle, where they'd be in a portrait.
            Window(0f, slide(h, spans, 0.42f), 1f, h)
        }
    }

    /** Where a window of [size] starts (0 to 1 - size) to show the most of [spans], with them at [at] in it. */
    private fun slide(size: Float, spans: List<Span>, at: Float): Float {
        val room = 1f - size
        if (room <= 0f) return 0f
        if (spans.isEmpty()) return room / 2f
        val all = spans.sumOf { it.weight.toDouble() }.toFloat()
        var best = room / 2f
        var most = Float.NEGATIVE_INFINITY
        for (i in 0..STEPS) {
            val start = room * i / STEPS
            var score = 0f
            var middle = 0f
            var shown = 0f
            for (s in spans) {
                val from = s.from.coerceIn(0f, 1f)
                val to = s.to.coerceIn(0f, 1f)
                val seen = ((minOf(to, start + size) - maxOf(from, start)) / (to - from).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
                val part = s.weight / all
                // Half a face looks worse than no face, unless there's nothing better.
                score += part * if (seen > 0.999f) 1f else if (seen > 0f) seen * 0.5f - 0.25f else 0f
                middle += part * seen * (from + to) / 2f
                shown += part * seen
            }
            if (shown > 0f) score -= 0.2f * abs(middle / shown - (start + size * at)) / size
            score -= 0.001f * abs(start - room / 2f)
            if (score > most) {
                most = score
                best = start
            }
        }
        return best
    }

    private const val STEPS = 400
}
