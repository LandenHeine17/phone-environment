package dev.landen.env.plane

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import dev.landen.env.looks.Backdrop
import dev.landen.env.looks.FieldStyle
import dev.landen.env.looks.ModeLook
import kotlin.random.Random

private val Amber = Color(0xFFFFA25C)
private val Base = Color(0xFF020304)
private val Deep = Color(0xFF070912)

/** One star: where it sits in its tile (0..1), how big and bright, and which depth layer. */
private class Star(val x: Float, val y: Float, val r: Float, val a: Float, val depth: Int)

/**
 * The space the bubbles float in. Deep near-black with soft clouds of the mode's color and three
 * layers of stars that slide at different speeds as the camera moves, so you feel the depth.
 *
 * It leaves a window exactly where the Home bubble is, so your phone's wallpaper (the window shows
 * it behind the app) appears inside Home and nowhere else. When Home fills the screen, so does the
 * wallpaper; when Home floats away as a bubble, the wallpaper goes with it.
 *
 * Your mode's Look colors the space: Tinted and Color wash it with the mode's color (Color more
 * strongly); Wallpaper and Photo keep it dark. Everything moves in the draw phase only.
 */
@Composable
fun Field(
    camera: PlaneCamera,
    look: ModeLook,
    accent: Color,
    style: FieldStyle,
    modifier: Modifier = Modifier,
    /** Rooms besides Home that show your phone's wallpaper: they get a window onto it too. */
    windows: Set<Room> = emptySet(),
) {
    val insets = roomInsets()
    val direction = LocalLayoutDirection.current
    val target = if (style.warm) lerp(accent, Amber, 0.55f) else accent
    val tint by animateColorAsState(target, tween(600), label = "fieldTint")
    val glow by animateFloatAsState(style.glow, tween(600), label = "fieldGlow")
    val stars by animateFloatAsState(if (style.dotGrid) 1f else 0.35f, tween(600), label = "fieldStars")
    val drift by animateFloatAsState(if (style.parallax) 1f else 0.25f, tween(600), label = "fieldDrift")
    val wash by animateFloatAsState(
        when (look.backdrop) {
            Backdrop.Gradient -> 0.30f
            Backdrop.Tinted -> 0.18f
            else -> 0.08f
        },
        tween(600),
        label = "fieldWash",
    )
    // Same stars every time: seeded, spread over a tile that repeats.
    val field = remember {
        val rnd = Random(20261222)
        List(140) {
            val depth = when {
                it < 80 -> 0
                it < 120 -> 1
                else -> 2
            }
            Star(rnd.nextFloat(), rnd.nextFloat(), 0.5f + depth * 0.45f + rnd.nextFloat() * 0.4f, 0.25f + rnd.nextFloat() * 0.5f, depth)
        }
    }

    Canvas(modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val w = size.width
        val h = size.height
        val cx = camera.x
        val cy = camera.y

        // The deep background, washed with the mode's color toward the top.
        drawRect(
            Brush.verticalGradient(
                0f to lerp(Deep, tint, wash),
                0.6f to lerp(Base, tint, wash * 0.35f),
                1f to Base,
            ),
        )

        // Two soft clouds of color, far away (they barely move).
        if (glow > 0.01f) {
            val c1 = Offset(w * 0.2f - cx * w * 0.08f * drift, h * 0.22f - cy * h * 0.08f * drift)
            drawCircle(
                Brush.radialGradient(0f to tint.copy(alpha = 0.22f * glow), 1f to Color.Transparent, center = c1, radius = w),
                radius = w,
                center = c1,
            )
            val c2 = Offset(w * 0.85f - cx * w * 0.12f * drift, h * 0.78f - cy * h * 0.12f * drift)
            val other = lerp(tint, Color(0xFF6A5CFF), 0.5f)
            drawCircle(
                Brush.radialGradient(0f to other.copy(alpha = 0.14f * glow), 1f to Color.Transparent, center = c2, radius = w * 0.9f),
                radius = w * 0.9f,
                center = c2,
            )
        }

        // Stars: three layers, the nearer ones slide faster. The tile is a bit bigger than the screen.
        if (stars > 0.01f) {
            val tileW = w * 1.3f
            val tileH = h * 1.3f
            val speeds = floatArrayOf(0.06f, 0.14f, 0.26f)
            val dp = 1.dp.toPx()
            for (s in field) {
                val speed = speeds[s.depth] * drift
                var x = (s.x * tileW - cx * w * speed) % tileW
                var y = (s.y * tileH - cy * h * speed) % tileH
                if (x < 0) x += tileW
                if (y < 0) y += tileH
                if (x > w || y > h) continue
                drawCircle(Color.White.copy(alpha = s.a * stars), radius = s.r * dp, center = Offset(x, y))
            }
        }

        // A soft halo of the mode's color behind each bubble while you move.
        val v = camera.view
        val b = v.bubble
        if (b > 0.01f) {
            for (r in camera.layout.rooms) {
                if (!Bubbles.onScreen(r, camera.layout, v, w, h)) continue
                val at = camera.center(r, v)
                val center = Offset(w / 2f + at.x, h / 2f + at.y)
                val radius = maxOf(w, h) * 0.55f * v.zoom
                drawCircle(
                    Brush.radialGradient(0f to tint.copy(alpha = 0.20f * b), 1f to Color.Transparent, center = center, radius = radius),
                    radius = radius,
                    center = center,
                )
            }
        }

        // Windows for the rooms that show the wallpaper too, right where [HomePlane] draws them.
        for (r in camera.composed) {
            if (r !in windows || r == Room.Home) continue
            val lift = if (camera.onTop == r) camera.lift else 0f
            val at = camera.center(r, v)
            val (bx, by) = Bubbles.bob(r, camera.seconds, v.sway * (1f - lift).coerceIn(0f, 1f))
            val l = insets.getLeft(this, direction) + ROOM_SIDE.toPx()
            val e = insets.getRight(this, direction) + ROOM_SIDE.toPx()
            val t = insets.getTop(this) + ROOM_TOP.toPx()
            val m = insets.getBottom(this) + ROOM_TOP.toPx()
            val z = v.zoom * (1f + 0.12f * lift)
            val rw = (w - l - e) * z
            val rh = (h - t - m) * z
            val round = Bubbles.radiusDp(r, b).dp.toPx() * z
            drawRoundRect(
                color = Color.Black,
                topLeft = Offset((l + w - e) / 2f + at.x + bx.dp.toPx() - rw / 2f, (t + h - m) / 2f + at.y + by.dp.toPx() - rh / 2f),
                size = Size(rw, rh),
                cornerRadius = CornerRadius(round, round),
                blendMode = BlendMode.DstOut,
            )
        }

        // The window for Home: cut the space away where the Home bubble is, so the wallpaper shows there.
        if (Bubbles.onScreen(Room.Home, camera.layout, v, w, h)) {
            val (ox, oy) = Bubbles.offset(Room.Home, camera.layout, v, w, h)
            val (bx, by) = Bubbles.bob(Room.Home, camera.seconds, v.sway)
            val hw = w * v.zoom
            val hh = h * v.zoom
            val left = w / 2f + ox + bx.dp.toPx() - hw / 2f
            val top = h / 2f + oy + by.dp.toPx() - hh / 2f
            val radius = Bubbles.radiusDp(Room.Home, b).dp.toPx() * v.zoom
            drawRoundRect(
                color = Color.Black,
                topLeft = Offset(left, top),
                size = Size(hw, hh),
                cornerRadius = CornerRadius(radius, radius),
                blendMode = BlendMode.DstOut,
            )
        }
    }
}
