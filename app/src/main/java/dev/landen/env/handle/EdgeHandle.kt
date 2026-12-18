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
 * The optional Feed handle: a thin strip on the screen edge, over any app. Pull down on it and the
 * Feed slides in on top of whatever you're doing. Long-press hides it for an hour.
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
    private var attachedSide: Boolean? = null
    private var attachedY: Float? = null
    private val visibleScreens = mutableSetOf<String>()

    private val snoozeEnd = Runnable { syncNow() }

    init {
        scope.launch {
            combine(settings.state, safeMode.on) { s, safe -> Triple(s.feedHandle && !safe, s.feedHandleRight, s.feedHandleY) }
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
        if (view != null && attachedSide == s.feedHandleRight && attachedY == s.feedHandleY) return
        remove()
        runCatching {
            val v = HandleView(app, s.feedHandleRight, ::openFeed, ::onLongPress)
            wm.addView(v, layoutParams(s.feedHandleRight, s.feedHandleY))
            view = v
            attachedSide = s.feedHandleRight
            attachedY = s.feedHandleY
        }
    }

    private fun remove() {
        view?.let { v -> runCatching { wm.removeView(v) } }
        view = null
        attachedSide = null
        attachedY = null
    }

    private fun layoutParams(right: Boolean, yFraction: Float): WindowManager.LayoutParams {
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
}

/** The strip itself: a soft pill you can see but that stays out of the way. Pull down to open. */
@SuppressLint("ViewConstructor")
private class HandleView(
    context: Context,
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
                if (!fired && dy > 40 * density && dy > dx) {
                    fired = true
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onPull()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                pressed = false
                invalidate()
            }
        }
        return true
    }
}
