package dev.landen.env.looks

import android.content.Context
import android.graphics.Bitmap
import android.os.Process
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** A face, and how far it leans, in degrees: 0 is upright, 90 either way is lying on its side. */
data class FoundFace(val box: FaceBox, val lean: Float = 0f)

/** Finds faces in a picture, only to know where they are. */
interface FaceFinder {
    /** The faces, or null if it couldn't look (try again another time). Off the main thread. */
    fun find(picture: Bitmap): List<FoundFace>?

    /** Nothing more to look at for now: give the memory back. */
    fun rest() = Unit
}

/**
 * Google's ML Kit with its model inside the app: it runs on the phone and needs no connection. It knows
 * that there's a face, not whose. The manifest takes out the part that would report usage to Google.
 */
class MlKitFaceFinder(private val context: Context) : FaceFinder {
    private var detector: FaceDetector? = null

    /** Behind whatever you're doing: an album of 60 takes a while the first time, and swipes shouldn't feel it. */
    private val quiet = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "face finder").apply { isDaemon = true }
    }

    @Synchronized
    override fun find(picture: Bitmap): List<FoundFace>? = try {
        val d = detector ?: start().also { detector = it }
        Tasks.await(d.process(InputImage.fromBitmap(picture, 0)), 30, TimeUnit.SECONDS).map { f ->
            val b = f.boundingBox
            val box = FaceBox(b.left.toFloat() / picture.width, b.top.toFloat() / picture.height, b.right.toFloat() / picture.width, b.bottom.toFloat() / picture.height)
            FoundFace(box, abs(f.headEulerAngleZ))
        }
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        null
    } catch (e: Throwable) { // no native library for this processor counts too
        Log.w("EnvFaces", "couldn't look: ${e.javaClass.simpleName}")
        null
    }

    private fun start(): FaceDetector {
        // Not at app start (see the manifest), so Home opens as fast as before.
        runCatching { MlKit.initialize(context) }
        return FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(0.05f)
                .setExecutor(quiet)
                .build(),
        )
    }

    @Synchronized
    override fun rest() {
        runCatching { detector?.close() }
        detector = null
    }
}
