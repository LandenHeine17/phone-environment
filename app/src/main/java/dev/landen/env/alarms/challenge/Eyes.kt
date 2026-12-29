package dev.landen.env.alarms.challenge

import android.content.Context
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions

/**
 * What looks at the camera's pictures: Google's ML Kit, with its models inside the app. It runs on the
 * phone without a connection, and the manifest takes out the part that would report usage. Pictures are
 * looked at one by one in memory and thrown away; none is ever saved or sent.
 */
sealed class Eyes<T>(context: Context) {
    init { runCatching { MlKit.initialize(context.applicationContext) } }

    /** [found] gets what's in the picture (nothing when it can't look); [done] always runs, last. */
    abstract fun look(picture: InputImage, found: (T) -> Unit, done: () -> Unit)
    abstract fun close()
}

class CodeEyes(context: Context) : Eyes<List<String>>(context) {
    private val scanner: BarcodeScanner = BarcodeScanning.getClient()

    override fun look(picture: InputImage, found: (List<String>) -> Unit, done: () -> Unit) {
        scanner.process(picture)
            .addOnSuccessListener { codes -> found(codes.mapNotNull { it.rawValue?.takeIf { v -> v.isNotBlank() } }) }
            .addOnCompleteListener { done() }
    }

    override fun close() { runCatching { scanner.close() } }
}

/** Your arms, and a few more points to draw. */
data class Body(val left: Arm?, val right: Arm?, val lines: List<Pair<Spot, Spot>>)

class BodyEyes(context: Context) : Eyes<Body>(context) {
    private val detector: PoseDetector = PoseDetection.getClient(PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build())

    override fun look(picture: InputImage, found: (Body) -> Unit, done: () -> Unit) {
        detector.process(picture)
            .addOnSuccessListener { found(body(it)) }
            .addOnCompleteListener { done() }
    }

    override fun close() { runCatching { detector.close() } }

    private fun body(p: Pose): Body {
        fun at(i: Int) = p.getPoseLandmark(i)
        fun arm(s: Int, e: Int, w: Int): Arm? {
            val a = at(s) ?: return null
            val b = at(e) ?: return null
            val c = at(w) ?: return null
            return Arm(a.spot(), b.spot(), c.spot(), minOf(a.inFrameLikelihood, b.inFrameLikelihood, c.inFrameLikelihood))
        }
        val lines = LINES.mapNotNull { (a, b) ->
            val x = at(a); val y = at(b)
            if (x == null || y == null || minOf(x.inFrameLikelihood, y.inFrameLikelihood) < PushUpCounter.SURE) null else x.spot() to y.spot()
        }
        return Body(
            arm(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST),
            arm(PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST),
            lines,
        )
    }

    private fun PoseLandmark.spot() = Spot(position.x, position.y)

    private companion object {
        val LINES = listOf(
            PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_ELBOW to PoseLandmark.LEFT_WRIST,
            PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_ELBOW to PoseLandmark.RIGHT_WRIST,
            PoseLandmark.LEFT_SHOULDER to PoseLandmark.RIGHT_SHOULDER,
            PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_HIP, PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_HIP,
            PoseLandmark.LEFT_HIP to PoseLandmark.LEFT_ANKLE, PoseLandmark.RIGHT_HIP to PoseLandmark.RIGHT_ANKLE,
        )
    }
}
