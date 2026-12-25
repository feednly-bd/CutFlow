package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.DoodleDraw
import com.example.model.DoodleShape
import com.example.model.DoodleStroke
import com.example.viewmodel.EditorViewModel.DoodleSession
import kotlin.math.hypot

/**
 * The drawing surface of Doodle mode. It covers the whole canvas (stage) and takes EVERY touch, so the layers
 * under it never move while the user draws. Points are reported in layout units (dp of the canvas), the unit the
 * finished layer and the export use, so what is drawn here is exactly what ends up in the video.
 *
 * Must sit inside the stage's canvas-density scope (LocalDensity = canvas units).
 */
@Composable
fun DoodleDrawOverlay(
    session: DoodleSession,
    onStroke: (DoodleStroke) -> Unit,
    onErase: (x: Float, y: Float, radiusDp: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val unit = LocalDensity.current.density           // pixels per layout unit
    val latest by rememberUpdatedState(session)
    val latestUnit by rememberUpdatedState(unit)
    val onStrokeNow by rememberUpdatedState(onStroke)
    val onEraseNow by rememberUpdatedState(onErase)

    // The stroke being drawn right now (layout units) and where the eraser circle is.
    val live = remember { mutableStateListOf<Float>() }
    var eraserAt by remember { mutableStateOf<Offset?>(null) }

    fun eraserRadius(s: DoodleSession) = s.widthDp + 4f

    Box(
        modifier
            .fillMaxSize()
            .testTag("doodle_surface")
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val s = latest
                    val u = latestUnit
                    val start = down.position

                    if (s.eraser) {
                        eraserAt = start
                        onEraseNow(start.x / u, start.y / u, eraserRadius(s))
                        drag(down.id) { change ->
                            change.consume()
                            eraserAt = change.position
                            onEraseNow(change.position.x / u, change.position.y / u, eraserRadius(s))
                        }
                        eraserAt = null
                        return@awaitEachGesture
                    }

                    live.clear()
                    live.add(start.x / u); live.add(start.y / u)
                    val isShape = s.shape != DoodleShape.FREE
                    drag(down.id) { change ->
                        change.consume()
                        val x = change.position.x / u
                        val y = change.position.y / u
                        if (isShape) {
                            // A shape only needs where it starts and where the finger is now.
                            if (live.size > 2) { live[2] = x; live[3] = y } else { live.add(x); live.add(y) }
                        } else {
                            val lx = live[live.size - 2]; val ly = live[live.size - 1]
                            // Skip points that are almost on top of the last one: smaller strokes, smoother curve.
                            if (hypot(x - lx, y - ly) >= 0.7f) { live.add(x); live.add(y) }
                        }
                    }
                    if (live.isNotEmpty()) {
                        onStrokeNow(
                            DoodleStroke(
                                brush = s.brush, shape = s.shape, color = s.color,
                                widthDp = s.widthDp, opacity = s.opacity, pts = live.toList()
                            )
                        )
                    }
                    live.clear()
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { c ->
                val n = c.nativeCanvas
                n.save()
                n.scale(unit, unit)
                DoodleDraw.draw(n, session.strokes)
                if (live.size >= 2) {
                    DoodleDraw.drawStroke(
                        n,
                        DoodleStroke(
                            brush = session.brush, shape = session.shape, color = session.color,
                            widthDp = session.widthDp, opacity = session.opacity, pts = live.toList()
                        )
                    )
                }
                n.restore()
            }
            eraserAt?.let { p ->
                drawCircle(Color.White.copy(alpha = 0.85f), radius = (session.widthDp + 4f) * unit, center = p, style = Stroke(width = 1.5f * unit))
            }
        }
        if (session.strokes.isEmpty() && live.isEmpty()) {
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
            ) {
                Text(
                    if (session.eraser) "Touch a drawing to erase it" else "Draw anywhere on the canvas",
                    color = Color.White, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}
