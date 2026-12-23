package dev.landen.env.handle

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.content.edit
import dev.landen.env.core.SafeModeStore
import dev.landen.env.core.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The optional pull-down for the Feed, over any app. By default it's a strip across the top, just
 * under the status bar: drag it down to peek at the Feed, keep going for all of it, or tap it. A
 * drag from the very top still opens Samsung's own panel, so where you start picks which one comes
 * down. It can also sit on a side edge instead.
 *
 * It needs "Display over other apps". Without that permission, with the setting off, in safe mode,
 * with the phone on its side (games and videos) or while Phone Env itself is on screen, nothing is
 * drawn. Apps opened from that Feed go through the same path as Home, so Lock Party still sees
 * (and blocks) them.
 */
class EdgeHandle(
    context: Context,
    private val settings: SettingsStore,
    private val safeMode: SafeModeStore,
    scope: CoroutineScope,
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val wm = app.getSystemService(WindowManager::class.java)
    private var view: HandleView? = null
    /** Where the handle we added sits, so a settings change re-adds it. */
    private var attached: List<Any>? = null
    private val visibleScreens = mutableSetOf<String>()

    /** Where your finger is while you drag the strip; the Feed follows it. */
    val pull = FeedPull()

    init {
        // Holding the handle used to hide it for an hour, and it could stay gone. Anything still hidden comes back.
        app.getSharedPreferences("edge_handle", Context.MODE_PRIVATE).edit { remove("snoozed_until") }
        // Turning the phone moves the strip, or takes it away.
        app.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = sync()
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {}
        })
        scope.launch {
            combine(settings.state, safeMode.on) { s, safe -> listOf(s.feedHandle && !safe, placement(s)) }
                .collect { sync() }
        }
    }

    fun canDraw(): Boolean = Settings.canDrawOverlays(app)

    /** Phone Env's own screens hide the handle while they're showing. */
    fun screenVisible(name: String, visible: Boolean) {
        main.post {
            if (visible) visibleScreens += name else visibleScreens -= name
            syncNow()
        }
    }

    fun sync() {
        main.post { syncNow() }
    }

    private fun syncNow() {
        val s = settings.current
        val upright = app.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val want = s.feedHandle && !safeMode.isOn && canDraw() && visibleScreens.isEmpty() && upright
        // Taking the strip away mid-drag would drop your finger; it goes when you let go.
        if (view?.dragging == true) return
        if (!want) {
            remove()
            return
        }
        val where = placement(s)
        if (view != null && attached == where) return
        remove()
        runCatching {
            val v = HandleView(app, s.feedHandleTop, s.feedHandleRight, pull, ::openFeed) { sync() }
            wm.addView(v, if (s.feedHandleTop) topParams(s.feedHandleX) else sideParams(s.feedHandleRight, s.feedHandleY))
            view = v
            attached = where
        }
    }

    private fun placement(s: dev.landen.env.core.EnvSettings): List<Any> =
        app.resources.displayMetrics.let { d -> listOf(d.widthPixels, d.heightPixels, d.densityDpi) } +
            if (s.feedHandleTop) listOf("top", s.feedHandleX) else listOf("side", s.feedHandleRight, s.feedHandleY)

    private fun remove() {
        view?.let { v -> runCatching { wm.removeView(v) } }
        view = null
        attached = null
    }

    /**
     * Across the top, just under the status bar (the window keeps clear of the status bar by itself,
     * so Samsung's own pull-down and status bar taps still work). Small, so it covers as little of
     * the app below as it can.
     */
    private fun topParams(xFraction: Float): WindowManager.LayoutParams {
        val d = app.resources.displayMetrics
        val w = (TOP_WIDTH_DP * d.density).toInt()
        return WindowManager.LayoutParams(
            w,
            (TOP_HEIGHT_DP * d.density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((d.widthPixels - w) * xFraction.coerceIn(0f, 1f)).toInt()
            y = 0
            fitInsetsTypes = WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
            title = "Phone Env Feed handle"
        }
    }

    private fun sideParams(right: Boolean, yFraction: Float): WindowManager.LayoutParams {
        val d = app.resources.displayMetrics
        val height = (d.heightPixels * yFraction.coerceIn(0.05f, 0.9f)).toInt()
        return WindowManager.LayoutParams(
            (22 * d.density).toInt(),
            (128 * d.density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or if (right) Gravity.END else Gravity.START
            y = height
            title = "Phone Env Feed handle"
        }
    }

    /** @param following your finger is still down, so the Feed comes down with it. */
    private fun openFeed(following: Boolean) {
        val keyguard = app.getSystemService(KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked == true) return
        runCatching {
            app.startActivity(
                Intent(app, FeedOverlayActivity::class.java)
                    .putExtra(FeedOverlayActivity.EXTRA_FOLLOW, following)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        }
    }

    private companion object {
        const val TOP_WIDTH_DP = 168
        const val TOP_HEIGHT_DP = 24
    }
}

/**
 * The handle itself: a soft pill you can see but that stays out of the way. The strip at the top
 * follows your finger down; on a side edge a short pull opens the whole Feed. A tap opens it too
 * (it can't reach the app underneath anyway).
 */
@SuppressLint("ViewConstructor")
internal class HandleView(
    context: Context,
    private val top: Boolean,
    private val right: Boolean,
    private val pull: FeedPull,
    private val onOpen: (following: Boolean) -> Unit,
    private val onLetGo: () -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x8CFFFFFF.toInt() }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
    private val rect = RectF()
    private var downX = 0f
    private var downY = 0f
    private var opened = false
    private var pressed = false
    private var speed: VelocityTracker? = null

    /** Your finger is pulling the Feed down right now. */
    var dragging = false
        private set

    override fun onDraw(canvas: Canvas) {
        if (top) {
            // A short horizontal pill near the top of the strip, like a sheet's grab handle.
            val len = (if (pressed) 64f else 52f) * density
            val thick = (if (pressed) 6f else 5f) * density
            val cx = width / 2f
            val y = 5f * density
            rect.set(cx - len / 2 - density, y - density, cx + len / 2 + density, y + thick + density)
            canvas.drawRoundRect(rect, thick, thick, shade)
            rect.set(cx - len / 2, y, cx + len / 2, y + thick)
            canvas.drawRoundRect(rect, thick, thick, paint)
            return
        }
        val w = (if (pressed) 6f else 4f) * density
        val margin = 3f * density
        val left = if (right) width - w - margin else margin
        rect.set(left - density, 0f, left + w + density, height.toFloat())
        canvas.drawRoundRect(rect, w, w, shade)
        rect.set(left, 2 * density, left + w, height - 2 * density)
        canvas.drawRoundRect(rect, w, w, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                opened = false
                pressed = true
                speed?.recycle()
                speed = VelocityTracker.obtain()
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                track(event)
                val dy = event.rawY - downY
                val dx = abs(event.rawX - downX)
                if (!opened && dy > (if (top) 8 else 40) * density && dy > dx) {
                    opened = true
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    dragging = top
                    if (top) pull.drag(event.rawY)
                    onOpen(top)
                } else if (dragging) {
                    pull.drag(event.rawY)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                track(event)
                if (dragging) {
                    dragging = false
                    // If Android takes the touch away, the Feed settles where it is.
                    val v = if (event.actionMasked == MotionEvent.ACTION_UP) speed?.run { computeCurrentVelocity(1_000); yVelocity } ?: 0f else 0f
                    pull.letGo(event.rawY, v)
                    onLetGo()
                }
                val still = abs(event.rawY - downY) < 10 * density && abs(event.rawX - downX) < 10 * density
                if (top && !opened && still && event.actionMasked == MotionEvent.ACTION_UP) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onOpen(false)
                }
                pressed = false
                speed?.recycle()
                speed = null
                invalidate()
            }
        }
        return true
    }

    /** Measured on the screen, not in the strip. */
    private fun track(event: MotionEvent) {
        val e = MotionEvent.obtain(event)
        e.offsetLocation(event.rawX - event.x, event.rawY - event.y)
        speed?.addMovement(e)
        e.recycle()
    }
}
