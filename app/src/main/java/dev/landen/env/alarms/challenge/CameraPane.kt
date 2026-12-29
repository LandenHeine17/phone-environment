package dev.landen.env.alarms.challenge

import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import kotlinx.coroutines.delay

/** What the camera is looking at right now, besides what was found: how light it is (0 to 1) and the picture's size, right way up. */
data class Light(val brightness: Float, val width: Int, val height: Int)

/**
 * The camera's picture, with [eyes] looking at it as fast as they can. Says so through [onProblem] when
 * the camera doesn't open or goes quiet, so a challenge can offer something else instead of hanging.
 */
@Composable
fun <T> CameraPane(
    eyes: Eyes<T>,
    front: Boolean,
    torch: Boolean,
    sharp: Boolean,
    modifier: Modifier = Modifier,
    onTorchThere: (Boolean) -> Unit = {},
    onLight: (Light) -> Unit = {},
    onProblem: (String) -> Unit,
    onFound: (Long, T) -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val found by rememberUpdatedState(onFound)
    val light by rememberUpdatedState(onLight)
    val problem by rememberUpdatedState(onProblem)
    val torchThere by rememberUpdatedState(onTorchThere)
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FILL_CENTER } }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val lastPicture = remember { LongArray(1) }
    val looking = remember { BooleanArray(1) }

    AndroidView(factory = { view }, modifier = modifier)

    DisposableEffect(front, eyes) {
        val thread = Executors.newSingleThreadExecutor()
        var gone = false
        var provider: ProcessCameraProvider? = null
        lastPicture[0] = SystemClock.elapsedRealtime()
        looking[0] = false
        val getting = ProcessCameraProvider.getInstance(context)
        getting.addListener({
            if (gone) return@addListener
            try {
                val p = getting.get()
                provider = p
                val wanted = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val other = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                val pick = if (p.hasCamera(wanted)) wanted else other
                val size = if (sharp) Size(1280, 720) else Size(640, 480)
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(thread) { picture ->
                    lastPicture[0] = SystemClock.elapsedRealtime()
                    looking[0] = true
                    look(eyes, picture, { light(it) }, { lastPicture[0] = SystemClock.elapsedRealtime(); looking[0] = false }) { at, t -> found(at, t) }
                }
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                p.unbindAll()
                camera = p.bindToLifecycle(owner, pick, preview, analysis).also { torchThere(it.cameraInfo.hasFlashUnit()) }
            } catch (e: Exception) {
                Log.w("EnvAlarms", "camera: ${e.javaClass.simpleName}")
                problem("The camera didn't open.")
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            gone = true
            camera = null
            runCatching { provider?.unbindAll() }
            thread.shutdown()
        }
    }
    LaunchedEffect(camera, torch) { runCatching { camera?.cameraControl?.enableTorch(torch) } }
    LaunchedEffect(front) {
        while (true) {
            delay(1_000)
            // The first look loads the tracker, which can take a while on a phone that just woke up.
            if (SystemClock.elapsedRealtime() - lastPicture[0] > if (looking[0]) 25_000 else 7_000) { problem("The camera isn't sending a picture."); break }
        }
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun <T> look(eyes: Eyes<T>, picture: ImageProxy, onLight: (Light) -> Unit, onDone: () -> Unit, onFound: (Long, T) -> Unit) {
    val image = picture.image
    if (image == null) {
        picture.close()
        onDone()
        return
    }
    val turn = picture.imageInfo.rotationDegrees
    val at = System.currentTimeMillis()
    onLight(Light(brightness(picture), if (turn % 180 == 0) picture.width else picture.height, if (turn % 180 == 0) picture.height else picture.width))
    try {
        eyes.look(InputImage.fromMediaImage(image, turn), { onFound(at, it) }) { picture.close(); onDone() }
    } catch (e: Throwable) { // no native library for this processor counts too
        Log.w("EnvAlarms", "couldn't look: ${e.javaClass.simpleName}")
        picture.close()
        onDone()
    }
}

/** From a few hundred of the picture's pixels. */
private fun brightness(picture: ImageProxy): Float = runCatching {
    val plane = picture.planes[0]
    val b = plane.buffer
    var sum = 0L
    var n = 0
    val step = (b.limit() / 500).coerceAtLeast(1)
    var i = 0
    while (i < b.limit()) { sum += b.get(i).toInt() and 0xFF; n++; i += step }
    sum / (255f * n.coerceAtLeast(1))
}.getOrDefault(1f)
