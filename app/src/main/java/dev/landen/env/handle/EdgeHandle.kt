package dev.landen.env.handle

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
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
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.edit
import dev.landen.env.core.SafeModeStore
import dev.landen.env.core.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The optional Feed handle, over any app. By default it's a short pill across the top, just under
 * the status bar, where your thumb already goes for Samsung's panel: pull it down (or tap it) and
 * the Feed slides in on top of whatever you're doing. It can also sit on a side edge instead.
 * Long-press hides it for an hour.
 *
 * It needs "Display over other apps". Without that permission, with the setting off, in safe mode
 * or while Phone Env itself is on screen, nothing is drawn. Apps opened from that Feed go through
 * the same path as Home, so Lock Party still sees (and blocks) them.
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
    private val prefs = app.getSharedPreferences("edge_handle", Context.MODE_PRIVATE)
    private var view: HandleView? = null
    /** Where the handle we added sits, so a settings change re-adds it. */
    private var attached: List<Any>? = null
    private val visibleScreens = mutableSetOf<String>()

    private val snoozeEnd = Runnable { syncNow() }

    init {
        scope.launch {
            combine(settings.state, safeMode.on) { s, safe -> listOf(s.feedHandle && !safe, placement(s)) }
                .collect { sync() }
        }
    }

    fun canDraw(): Boolean = Settings.canDrawOverlays(app)

    val snoozedUntil: Long get() = prefs.getLong("snoozed_until", 0)

    /** Phone Env's own screens hide the handle while they're showing. */
    fun screenVisible(name: String, visible: Boolean) {
        main.post {
            if (visible) visibleScreens += name else visibleScreens -= name
            syncNow()
        }
    }

    fun snooze(ms: Long = 60 * 60_000L) {
        prefs.edit { putLong("snoozed_until", System.currentTimeMillis() + ms) }
        sync()
    }

    fun unsnooze() {
        prefs.edit { remove("snoozed_until") }
        sync()
    }

    fun sync() {
        main.post { syncNow() }
    }

    private fun syncNow() {
        val s = settings.current
        val now = System.currentTimeMillis()
        val snoozed = now < snoozedUntil
        val want = s.feedHandle && !safeMode.isOn && canDraw() && visibleScreens.isEmpty() && !snoozed
        main.removeCallbacks(snoozeEnd)
        if (snoozed) main.postDelayed(snoozeEnd, snoozedUntil - now + 500)
        if (!want) {
            remove()
            return
        }
        val where = placement(s)
        if (view != null && attached == where) return
        remove()
        runCatching {
            val v = HandleView(app, s.feedHandleTop, s.feedHandleRight, ::openFeed, ::onLongPress)
            wm.addView(v, if (s.feedHandleTop) topParams(s.feedHandleX) else sideParams(s.feedHandleRight, s.feedHandleY))
            view = v
            attached = where
        }
    }

    private fun placement(s: dev.landen.env.core.EnvSettings): List<Any> =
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

    private fun openFeed() {
        val keyguard = app.getSystemService(KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked == true) return
        runCatching {
            app.startActivity(
                Intent(app, FeedOverlayActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        }
    }

    private fun onLongPress() {
        snooze()
        runCatching { Toast.makeText(app, "Feed handle hidden for 1 hour", Toast.LENGTH_SHORT).show() }
    }

    private companion object {
        const val TOP_WIDTH_DP = 112
        const val TOP_HEIGHT_DP = 24
    }
}

/**
 * The handle itself: a soft pill you can see but that stays out of the way. Pull down to open.
 * Across the top, a tap opens it too (the tap can't reach the app underneath anyway).
 */
@SuppressLint("ViewConstructor")
private class HandleView(
    context: Context,
    private val top: Boolean,
    private val right: Boolean,
    private val onPull: () -> Unit,
    private val onHold: () -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x8CFFFFFF.toInt() }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
    private val rect = RectF()
    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private var pressed = false
    private val hold = Runnable {
        if (!fired) {
            fired = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onHold()
        }
    }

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
                fired = false
                pressed = true
                invalidate()
                postDelayed(hold, 600)
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - downY
                val dx = abs(event.rawX - downX)
                if (dy > 10 * density || dx > 10 * density) removeCallbacks(hold)
                if (!fired && dy > (if (top) 24 else 40) * density && dy > dx) {
                    fired = true
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onPull()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                val moved = abs(event.rawY - downY) > 10 * density || abs(event.rawX - downX) > 10 * density
                if (top && !fired && !moved && event.actionMasked == MotionEvent.ACTION_UP) {
                    fired = true
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onPull()
                }
                pressed = false
                invalidate()
            }
        }
        return true
    }
}
