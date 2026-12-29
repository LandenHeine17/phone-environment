package dev.landen.env.looks

import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.view.Window
import android.view.WindowManager
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.theme.Contrast
import dev.landen.env.plane.Room
import kotlin.math.pow
import kotlin.math.roundToInt

/** Every screen besides Home that can have a picture behind it. [id] is where a photo of its own is kept (never reuse one). */
enum class PictureScreen(val title: String, val id: Long, val room: Room? = null, /** It sits on top of other apps, so Android can't show the phone's wallpaper there. */ val overApps: Boolean = false) {
    Feed("Feed", -10, Room.Feed),
    PulledFeed("Feed pulled down in other apps", -11, overApps = true),
    Search("Search", -12, Room.Search),
    Plans("Plans", -13, Room.Todo),
    Notes("Notes", -14, Room.Notes),
    Review("Review", -15, Room.Review),
    Feedback("Feedback", -16, Room.Feedback),
    Apps("Apps", -17, Room.Apps),
    Alarms("Alarms", -20, Room.Alarms),
    Settings("Settings", -18),
    Voice("Twist and shake pop-ups", -19, overApps = true);

    companion object {
        fun of(room: Room): PictureScreen? = entries.firstOrNull { it.room == room }
    }
}

enum class PicturePick { Shared, Own, Black }

/**
 * Which screens besides Home have a picture behind them. Off until you turn it on; then every screen
 * shares one picture (Home's, or another), and any of them can have its own photo or stay black.
 */
data class ScreenPictures(
    val on: Boolean = false,
    /** The shared picture isn't Home's but the one kept under [ModeLooksStore.OTHERS]. */
    val another: Boolean = false,
    val picks: Map<PictureScreen, PicturePick> = emptyMap(),
) {
    fun pick(s: PictureScreen): PicturePick = if (!on) PicturePick.Black else picks[s] ?: PicturePick.Shared

    fun with(s: PictureScreen, pick: PicturePick) = copy(picks = if (pick == PicturePick.Shared) picks - s else picks + (s to pick))

    /** Where [s]'s picture is kept, or null when it's black. */
    fun source(s: PictureScreen): Long? = when (pick(s)) {
        PicturePick.Black -> null
        PicturePick.Own -> s.id
        PicturePick.Shared -> if (another) ModeLooksStore.OTHERS else ModeLooksStore.BACKGROUND
    }

    fun encode(): String = (listOf("on=$on", "another=$another") + picks.map { (s, p) -> "${s.name}=${p.name}" }).joinToString(";")

    companion object {
        fun decode(s: String?): ScreenPictures? {
            if (s.isNullOrBlank()) return null
            val parts = s.split(';').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            return ScreenPictures(
                on = parts["on"] == "true",
                another = parts["another"] == "true",
                picks = PictureScreen.entries.mapNotNull { sc -> PicturePick.entries.firstOrNull { it.name == parts[sc.name] }?.let { sc to it } }.toMap(),
            )
        }
    }
}

/** What to draw behind a screen: a photo, or (null) the window onto your phone's wallpaper, under this much shade. */
class ScreenPicture(val image: ImageBitmap?, val shade: Float) {
    val isWallpaper: Boolean get() = image == null
}

/** Set while a picture is behind the current screen, so panels don't paint over it and cards let some of it through. */
val LocalScreenPicture = staticCompositionLocalOf<ScreenPicture?> { null }

object PictureShade {
    /** Under the shade, the light parts of a picture are at most this light: a dark gray that text reads on. */
    val BEHIND_TEXT = Color(0xFF424242)
    private const val LEAST = 0.30f

    /** How much black a picture this bright (0 to 1) needs, plus [extra] (0 to 1) of what's left. */
    fun of(brightness: Float, extra: Float = 0f): Float {
        val light = brightness.coerceIn(0f, 1f).pow(1 / 2.2f)
        val need = if (light <= BEHIND_TEXT.red) 0f else 1f - BEHIND_TEXT.red / light
        val a = maxOf(need, LEAST)
        return (a + (1f - a) * extra.coerceIn(0f, 1f)).coerceAtMost(0.95f)
    }
}

/** [screen]'s picture, or null when it's black (or can't show one: see [PictureScreen.overApps]). */
@Composable
fun rememberScreenPicture(looks: ModeLooksStore, screen: PictureScreen): ScreenPicture? {
    val screens by looks.screens.collectAsStateWithLifecycle()
    val all by looks.looks.collectAsStateWithLifecycle()
    val source = screens.source(screen) ?: return null
    val look = all[source] ?: ModeLook()
    val extra = all[ModeLooksStore.OTHERS]?.dim ?: 0f
    if (look.showsPicture) {
        val p = rememberPicture(looks, source) ?: return null
        return remember(p, extra) { ScreenPicture(p.image, PictureShade.of(p.brightness, extra)) }
    }
    if (screen.overApps) return null
    val light = rememberWallpaperIsLight()
    // Android says whether a wallpaper is light, not how light its lightest parts are, so a dark one gets a fair amount too.
    return remember(light, extra) { ScreenPicture(null, PictureShade.of(if (light) 1f else 0.4f, extra)) }
}

/** Puts [picture] behind a screen's content: text colors get lifted where they'd be hard to read, cards turn to glass. */
@Composable
fun WithPicture(picture: ScreenPicture?, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // The same shape with and without a picture, so turning one on doesn't start the screen over.
    val lifted = if (picture == null) scheme else remember(scheme) {
        fun lift(c: Color) = Color(Contrast.ensure(c.toArgb(), PictureShade.BEHIND_TEXT.toArgb()))
        val primary = lift(scheme.primary)
        scheme.copy(
            primary = primary,
            onPrimary = Color(Contrast.onColor(primary.toArgb())),
            onSurface = lift(scheme.onSurface),
            onSurfaceVariant = lift(scheme.onSurfaceVariant),
            error = lift(scheme.error),
        )
    }
    MaterialTheme(colorScheme = lifted) {
        CompositionLocalProvider(LocalScreenPicture provides picture, LocalContentColor provides lifted.onSurface, content = content)
    }
}

/** Draws the picture (or just its shade, when the wallpaper shows through the window) and nothing when there's none. */
fun Modifier.picture(p: ScreenPicture?): Modifier = if (p == null) this else drawBehind { drawPicture(p) }

fun DrawScope.drawPicture(p: ScreenPicture) {
    p.image?.let { drawFilling(it) }
    drawRect(Color.Black.copy(alpha = p.shade))
}

/** Fills the space with [img], cut off evenly at the sides or at the top and bottom. */
internal fun DrawScope.drawFilling(img: ImageBitmap, alpha: Float = 1f, filter: ColorFilter? = null) {
    val scale = maxOf(size.width / img.width, size.height / img.height)
    val w = (size.width / scale).roundToInt().coerceIn(1, img.width)
    val h = (size.height / scale).roundToInt().coerceIn(1, img.height)
    drawImage(
        img,
        srcOffset = IntOffset((img.width - w) / 2, (img.height - h) / 2),
        srcSize = IntSize(w, h),
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = alpha,
        colorFilter = filter,
    )
}

/** Cuts through everything drawn so far, down to the wallpaper behind the window. For a sheet on top of the rooms. */
fun Modifier.throughToWallpaper(p: ScreenPicture?): Modifier =
    if (p?.isWallpaper != true) this else drawBehind { drawRect(Color.Transparent, blendMode = BlendMode.Clear) }

/**
 * Makes a window the phone's wallpaper can show through. Android decides this when the window opens, so
 * call it in onCreate; [showWallpaper] then turns the wallpaper itself on and off.
 */
fun Window.canShowWallpaper() {
    setFormat(PixelFormat.TRANSLUCENT)
    setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
}

fun Window.showWallpaper(on: Boolean) {
    if (on) addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) else clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
}
