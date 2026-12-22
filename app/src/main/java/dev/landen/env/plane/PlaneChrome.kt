package dev.landen.env.plane

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * M11 wayfinding, fixed on screen above the rooms:
 *  - at rest, each edge with a room behind it shows a 2 dp line of light (the doors);
 *  - the moment a drag starts, the next room's name fades in at that edge;
 *  - while moving, a tiny mini-map of dots shows where you are, for about half a second after.
 */
@Composable
fun BoxScope.PlaneChrome(camera: PlaneCamera, accent: Color) {
    var lingering by remember { mutableStateOf(false) }
    LaunchedEffect(camera.moving) {
        if (camera.moving) lingering = true else { delay(500); lingering = false }
    }
    val doors by animateFloatAsState(if (camera.moving) 0f else 1f, tween(260), label = "doors")
    val map by animateFloatAsState(if (camera.moving || lingering) 1f else 0f, tween(220), label = "minimap")
    val settled = camera.settled
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
    val navBottom = WindowInsets.navigationBars.getBottom(density).toFloat()

    // Doors: a short line of light at each edge that leads somewhere.
    if (doors > 0.01f) {
        val up = PlaneMap.neighbor(settled, 0, -1) != null
        val down = PlaneMap.neighbor(settled, 0, 1) != null
        val left = PlaneMap.neighbor(settled, -1, 0) != null
        val right = PlaneMap.neighbor(settled, 1, 0) != null
        Canvas(Modifier.fillMaxSize().alpha(doors)) {
            val t = 2.dp.toPx()
            val c = accent.copy(alpha = 0.55f)
            fun hLine(y: Float) = drawRect(
                Brush.horizontalGradient(0f to Color.Transparent, 0.5f to c, 1f to Color.Transparent, startX = size.width * 0.3f, endX = size.width * 0.7f),
                topLeft = Offset(size.width * 0.3f, y), size = androidx.compose.ui.geometry.Size(size.width * 0.4f, t),
            )
            fun vLine(x: Float) = drawRect(
                Brush.verticalGradient(0f to Color.Transparent, 0.5f to c, 1f to Color.Transparent, startY = size.height * 0.35f, endY = size.height * 0.65f),
                topLeft = Offset(x, size.height * 0.35f), size = androidx.compose.ui.geometry.Size(t, size.height * 0.3f),
            )
            if (up) hLine(statusTop)
            if (down) hLine(size.height - navBottom - t)
            if (left) vLine(0f)
            if (right) vLine(size.width - t)
        }
    }

    // The next room's name, at the edge it's coming from.
    val heading = camera.heading
    val nameAlpha by animateFloatAsState(if (camera.moving && heading != null && heading != settled) 1f else 0f, tween(180), label = "roomName")
    if (heading != null && nameAlpha > 0.01f) {
        val align = when {
            heading.row < settled.row -> Alignment.TopCenter
            heading.row > settled.row -> Alignment.BottomCenter
            heading.col < settled.col -> Alignment.CenterStart
            else -> Alignment.CenterEnd
        }
        Text(
            heading.title,
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Medium,
            fontSize = 20.sp,
            modifier = Modifier
                .align(align)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(20.dp)
                .alpha(nameAlpha),
        )
    }

    // Mini-map: a dot per room, and a bright dot for the camera.
    if (map > 0.01f) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 10.dp)
                .size(width = 54.dp, height = 40.dp)
                .graphicsLayer { alpha = map },
        ) {
            Canvas(Modifier.fillMaxWidth().height(40.dp)) {
                val cell = 12.dp.toPx()
                // Columns -1..1 and rows -1..1 around the middle of this little box.
                fun at(col: Float, row: Float) = Offset(size.width / 2 + col * cell, size.height / 2 + row * cell)
                for (r in Room.entries) {
                    drawCircle(Color.White.copy(alpha = 0.35f), radius = 2.5.dp.toPx(), center = at(r.col.toFloat(), r.row.toFloat()))
                }
                drawCircle(accent, radius = 4.dp.toPx(), center = at(camera.x, camera.y))
            }
        }
    }
}
