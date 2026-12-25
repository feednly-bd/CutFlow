package com.example.ui.editor

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.model.DetailRegion
import com.example.model.DetailShader

fun Modifier.detailEffect(d: DetailRegion?): Modifier = composed {
    if (d == null || Build.VERSION.SDK_INT < 33) return@composed Modifier
    val shader = remember { RuntimeShader(DetailShader.AGSL) }
    Modifier.graphicsLayer {
        // Same rule as the look effects: the shader's output stays inside its own layer, never spilling out.
        clip = true
        shader.setFloatUniform("uRes", size.width, size.height)
        shader.setFloatUniform("uCenter", d.x * size.width, d.y * size.height)
        shader.setFloatUniform("uR", d.size * size.width, d.size * d.aspect * size.width)
        d.rgba().let { shader.setFloatUniform("uColor", it[0], it[1], it[2], it[3]) }
        shader.setFloatUniform("uB", d.border)
        shader.setFloatUniform("uK", d.strength)
        shader.setFloatUniform("uA", d.opacity)
        shader.setFloatUniform("uType", d.type.toFloat())
        shader.setFloatUniform("uShape", d.shape.toFloat())
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}

fun Modifier.detailsEffect(list: List<DetailRegion>, timeMs: Long): Modifier =
    list.filter { it.visibleAt(timeMs) }.fold(this) { m, d ->
        m.detailEffect(d.copy(opacity = d.opacityAt(timeMs)))
    }

@Composable
private fun Modifier.onDrag(action: (Float, Float) -> Unit): Modifier {
    val current by rememberUpdatedState(action)
    return pointerInput(Unit) { detectDragGestures { c, d -> c.consume(); current(d.x, d.y) } }
}

/**
 * Selection box of the active region (the selected one, otherwise the last). Eight handles - four sides and four
 * corners - resize it independently: the opposite side / corner stays fixed, so a side handle only changes that
 * one dimension (thinner / wider / taller / shorter) and a corner changes both. Dragging inside moves it.
 * Other regions are tapped to select them.
 */
@Composable
fun DetailHandles(
    list: List<DetailRegion>,
    selectedId: String?,
    onChange: (List<DetailRegion>) -> Unit,
    onSelect: (String) -> Unit = {}
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val density = LocalDensity.current
        val activeId = list.firstOrNull { it.id == selectedId }?.id ?: list.lastOrNull()?.id
        list.forEach { d ->
            key(d.id) {
                val active = d.id == activeId
                fun set(n: DetailRegion) = onChange(list.map { if (it.id == n.id) n else it })
                val bw = with(density) { (d.size * w * 2).toDp() }
                val bh = with(density) { (d.size * d.aspect * w * 2).toDp() }
                Box(
                    Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                        .offset { IntOffset((d.x * w - d.size * w).toInt(), (d.y * h - d.size * d.aspect * w).toInt()) }
                        .size(bw, bh)
                        .then(
                            if (active) Modifier.border(1.dp, Color.White)
                                .onDrag { dx, dy -> set(d.copy(x = (d.x + dx / w).coerceIn(0f, 1f), y = (d.y + dy / h).coerceIn(0f, 1f))) }
                            else Modifier.clickable { onSelect(d.id) }
                        )
                ) {
                    if (active) {
                        // hx / hy: -1 = left / top edge, 1 = right / bottom edge, 0 = that axis is not touched.
                        @Composable fun grip(at: Alignment, hx: Int, hy: Int) = Box(
                            Modifier.align(at).offset((hx * 11).dp, (hy * 11).dp).size(22.dp)
                                .onDrag { dx, dy -> set(resizeDetail(d, hx, hy, dx, dy, w, h)) },
                            contentAlignment = Alignment.Center
                        ) {
                            val side = hx == 0 || hy == 0
                            Box(
                                Modifier.size(if (side) 12.dp else 14.dp)
                                    .background(Color.White, if (side) RoundedCornerShape(3.dp) else CircleShape)
                                    .border(1.dp, Color.Black.copy(alpha = 0.5f), if (side) RoundedCornerShape(3.dp) else CircleShape)
                            )
                        }
                        grip(Alignment.TopStart, -1, -1)
                        grip(Alignment.TopCenter, 0, -1)
                        grip(Alignment.TopEnd, 1, -1)
                        grip(Alignment.CenterStart, -1, 0)
                        grip(Alignment.CenterEnd, 1, 0)
                        grip(Alignment.BottomStart, -1, 1)
                        grip(Alignment.BottomCenter, 0, 1)
                        grip(Alignment.BottomEnd, 1, 1)
                        // Remove button, above the box so it never overlaps a resize handle.
                        Box(
                            Modifier.align(Alignment.TopCenter).offset(0.dp, (-36).dp).size(24.dp)
                                .background(Color.Red, CircleShape)
                                .clickable { onChange(list.filter { it.id != d.id }) },
                            contentAlignment = Alignment.Center
                        ) { Text("✕", color = Color.White) }
                    }
                }
            }
        }
    }
}

/**
 * Drags the handle at ([hx], [hy]) by ([dx], [dy]) pixels. Only the dragged edge(s) move; the opposite edge stays
 * where it is, so every side and corner works on its own. Width / height are kept above a small minimum.
 */
internal fun resizeDetail(d: DetailRegion, hx: Int, hy: Int, dx: Float, dy: Float, w: Float, h: Float): DetailRegion {
    val minPx = 24f
    var left = d.x * w - d.size * w
    var right = d.x * w + d.size * w
    var top = d.y * h - d.size * d.aspect * w
    var bottom = d.y * h + d.size * d.aspect * w
    if (hx < 0) left = minOf(left + dx, right - minPx)
    if (hx > 0) right = maxOf(right + dx, left + minPx)
    if (hy < 0) top = minOf(top + dy, bottom - minPx)
    if (hy > 0) bottom = maxOf(bottom + dy, top + minPx)
    val halfW = (right - left) / 2f
    val halfH = (bottom - top) / 2f
    return d.copy(
        x = ((left + right) / 2f / w),
        y = ((top + bottom) / 2f / h),
        size = halfW / w,
        aspect = halfH / halfW
    )
}

@Composable
private fun Thumb(type: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.padding(end = 4.dp).border(2.dp, if (selected) Color.White else Color.Transparent).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(Modifier.size(52.dp).background(Color(0xFFA8895F))) {
            val c = size.width / 5
            val tones = listOf(Color(0xFFD9A577), Color(0xFF5A3A2A), Color(0xFF2F4A50), Color(0xFFC98E62))
            for (x in 1..3) for (y in 0..4) {
                val col = tones[(x * 3 + y) % 4]
                val o = Offset(x * c, y * c)
                val mid = o + Offset(c / 2, c / 2)
                when (type) {
                    0 -> drawRect(col, o, Size(c, c))
                    1 -> drawPath(Path().apply { moveTo(o.x, o.y); lineTo(o.x + c, o.y); lineTo(o.x, o.y + c); close() }, col)
                    2 -> drawCircle(col, c / 2, mid)
                    3 -> drawCircle(col.copy(alpha = 0.3f), c, mid)
                    4 -> repeat(5) { drawCircle(col, c / 6, mid + Offset((it * 7 % 5 - 2) * c / 4, (it * 3 % 5 - 2) * c / 4)) }
                    else -> drawCircle(col, c / 2, mid)
                }
            }
            if (type == 5) drawCircle(Color.White, size.width * 0.4f, style = Stroke(2.dp.toPx()))
        }
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun DetailControls(d: DetailRegion, onChange: (DetailRegion) -> Unit, onRemove: () -> Unit, playheadMs: Long) {
    Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
        @Composable fun bar(label: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.width(64.dp), style = MaterialTheme.typography.labelSmall)
                Slider(value, set, Modifier.height(32.dp), valueRange = range)
            }
        }
        bar("Strength", d.strength, 0f..1f) { onChange(d.copy(strength = it)) }
        // Opacity lives in the clip toolbar (keyframe-linked), not in Adjust.
        bar("Size", d.size, 0.05f..0.6f) { onChange(d.copy(size = it)) }
        if (d.type == 5) {
            bar("Border", d.border, 0f..0.2f) { onChange(d.copy(border = it)) }
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                // Eyedropper, then Color Wheel, before the existing colour swatches.
                Box(Modifier.padding(3.dp)) {
                    ColorToolButtons(
                        selected = d.color,
                        onSelect = { onChange(d.copy(color = it)) },
                        width = 28.dp, height = 28.dp, spacing = 6.dp, tagPrefix = "detail_color"
                    )
                }
                listOf(0xFFFFFFFF, 0xFFF8F0E3, 0xFF9E9E9E, 0xFF000000, 0xFFF2B8C6, 0xFFE53935, 0xFFFFC107, 0xFF43A047, 0xFF1E88E5, 0xFF8E24AA).forEach { c ->
                    Box(Modifier.padding(3.dp).size(28.dp).background(Color(c), CircleShape)
                        .border(if (d.color == c) 3.dp else 1.dp, Color.Gray, CircleShape).clickable { onChange(d.copy(color = c)) })
                }
            }
        }
        Row {
            TextButton({ onChange(d.copy(startMs = playheadMs, endMs = if (d.endMs in 1..playheadMs) 0L else d.endMs)) }) { Text("Start here") }
            TextButton({ if (playheadMs > d.startMs) onChange(d.copy(endMs = playheadMs)) }) { Text("End here") }
            TextButton({ onChange(d.copy(startMs = 0L, endMs = 0L)) }) { Text("Full video") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            DetailShader.shapes.forEachIndexed { i, s ->
                FilterChip(d.shape == i, { onChange(d.copy(shape = i)) }, { Text(s) })
                Spacer(Modifier.width(6.dp))
            }
            TextButton(onRemove) { Text("+ Add") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            DetailShader.types.forEachIndexed { i, s -> Thumb(i, s, d.type == i) { onChange(d.copy(type = i)) } }
        }
    }
}
