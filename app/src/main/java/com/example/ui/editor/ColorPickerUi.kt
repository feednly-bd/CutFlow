package com.example.ui.editor

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.model.ColorMath
import com.example.ui.theme.*
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Eyedropper state shared by every colour row and the canvas: a colour row arms it
 * with the callback that applies the picked colour to that tool (Text, Shape, Brush,
 * Sticker, Background, ...); the overlay on the preview then takes the next tap.
 */
object EyedropperState {
    var armed by mutableStateOf(false)
        private set
    private var onPick: ((Long) -> Unit)? = null

    fun arm(onPick: (Long) -> Unit) {
        this.onPick = onPick
        armed = true
    }

    fun cancel() {
        armed = false
        onPick = null
    }

    /** Hides the touch overlay while the tapped pixel is captured; the callback stays. */
    fun hideOverlay() {
        armed = false
    }

    fun deliver(argb: Long) {
        val callback = onPick
        cancel()
        callback?.invoke(argb)
    }
}

/**
 * The two colour tools that sit at the very start of every colour row, in this order:
 * Eyedropper first, then Color Wheel; the existing swatches follow unchanged. The
 * buttons take the row's own swatch size, shape and spacing, so they match the
 * current UI design of whichever tool shows them.
 */
@Composable
fun ColorToolButtons(
    selected: Long,
    onSelect: (Long) -> Unit,
    width: Dp = 30.dp,
    height: Dp = 30.dp,
    shape: Shape = CircleShape,
    spacing: Dp = 8.dp,
    tagPrefix: String = "color"
) {
    var showWheel by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically) {
        // 1. Eyedropper: tap anywhere on the canvas / video preview / image to pick its colour.
        Box(
            modifier = Modifier
                .size(width, height)
                .clip(shape)
                .background(StudioPanelElevated)
                .border(1.dp, StudioBorder, shape)
                .clickable { EyedropperState.arm(onSelect) }
                .testTag("${tagPrefix}_eyedropper"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Colorize, contentDescription = "Eyedropper",
                tint = StudioTextPrimary, modifier = Modifier.size(height * 0.55f)
            )
        }
        // 2. Color Wheel: full HSV palette with Hex / RGB readout.
        Box(
            modifier = Modifier
                .size(width, height)
                .clip(shape)
                .background(
                    Brush.sweepGradient(
                        listOf(
                            Color.Red, Color.Yellow, Color.Green, Color.Cyan,
                            Color.Blue, Color.Magenta, Color.Red
                        )
                    )
                )
                .border(1.dp, StudioBorder, shape)
                .clickable { showWheel = true }
                .testTag("${tagPrefix}_wheel"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.ColorLens, contentDescription = "Color Wheel",
                tint = Color.White, modifier = Modifier.size(height * 0.55f)
            )
        }
    }
    if (showWheel) {
        ColorWheelDialog(
            initial = selected,
            onDismiss = { showWheel = false },
            onSelect = { argb ->
                onSelect(argb)
                showWheel = false
            }
        )
    }
}

/** Full Color Wheel: hue around the wheel, saturation towards the rim, plus H/S/B sliders. */
@Composable
fun ColorWheelDialog(initial: Long, onDismiss: () -> Unit, onSelect: (Long) -> Unit) {
    var hsv by remember(initial) { mutableStateOf(ColorMath.argbToHsv(initial)) }
    val argb = ColorMath.hsvToArgb(hsv.first, hsv.second, hsv.third)
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(18.dp), color = StudioPanel) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Color Wheel", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                Spacer(Modifier.height(12.dp))
                Canvas(
                    modifier = Modifier
                        .size(220.dp)
                        .testTag("color_wheel")
                        .pointerInput(Unit) {
                            fun update(position: Offset) {
                                val center = Offset(size.width / 2f, size.height / 2f)
                                val radius = minOf(size.width, size.height) / 2f
                                val dx = position.x - center.x
                                val dy = position.y - center.y
                                val distance = sqrt(dx * dx + dy * dy)
                                var hue = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                                if (hue < 0f) hue += 360f
                                hsv = Triple(hue, (distance / radius).coerceIn(0f, 1f), hsv.third)
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                update(down.position)
                                down.consume()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull() ?: break
                                    if (!change.pressed) break
                                    if (change.positionChange() != Offset.Zero) update(change.position)
                                    change.consume()
                                }
                            }
                        }
                ) {
                    val radius = size.minDimension / 2f
                    drawCircle(
                        brush = Brush.sweepGradient(
                            listOf(
                                Color.Red, Color.Yellow, Color.Green, Color.Cyan,
                                Color.Blue, Color.Magenta, Color.Red
                            )
                        ),
                        radius = radius
                    )
                    // Saturation: white (unsaturated) in the middle, full colour at the rim.
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color.White, Color.White.copy(alpha = 0f)),
                            radius = radius
                        ),
                        radius = radius
                    )
                    // Brightness dims the whole wheel.
                    if (hsv.third < 1f) {
                        drawCircle(Color.Black.copy(alpha = (1f - hsv.third) * 0.85f), radius = radius)
                    }
                    val angle = Math.toRadians(hsv.first.toDouble())
                    val marker = center + Offset(
                        (cos(angle) * hsv.second * radius).toFloat(),
                        (sin(angle) * hsv.second * radius).toFloat()
                    )
                    drawCircle(Color(argb), radius = 11.dp.toPx(), center = marker)
                    drawCircle(Color.White, radius = 11.dp.toPx(), center = marker, style = Stroke(2.dp.toPx()))
                    drawCircle(Color.Black.copy(alpha = 0.5f), radius = 13.dp.toPx(), center = marker, style = Stroke(1.dp.toPx()))
                }
                Spacer(Modifier.height(10.dp))
                HsvSlider("Hue", hsv.first, 0f..360f, "${hsv.first.roundToInt()}°") {
                    hsv = hsv.copy(first = it)
                }
                HsvSlider("Saturation", hsv.second, 0f..1f, "${(hsv.second * 100).roundToInt()}%") {
                    hsv = hsv.copy(second = it)
                }
                HsvSlider("Brightness", hsv.third, 0f..1f, "${(hsv.third * 100).roundToInt()}%") {
                    hsv = hsv.copy(third = it)
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Color(argb))
                            .border(1.dp, StudioBorder, CircleShape)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(ColorMath.hex(argb), color = StudioTextPrimary, style = MaterialTheme.typography.labelLarge)
                        Text(ColorMath.rgb(argb), color = StudioTextSecondary, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = StudioTextSecondary) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onSelect(argb) },
                        colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = StudioBg),
                        modifier = Modifier.testTag("color_wheel_select")
                    ) { Text("Select") }
                }
            }
        }
    }
}

@Composable
private fun HsvSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    readout: String,
    onValue: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            label, style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary,
            maxLines = 1, modifier = Modifier.width(76.dp)
        )
        ThinSlider(value = value, onValueChange = onValue, valueRange = range, modifier = Modifier.weight(1f))
        Text(
            readout, style = MaterialTheme.typography.labelSmall, color = StudioTextPrimary,
            modifier = Modifier.width(44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}

/**
 * Eyedropper overlay over the canvas / video preview: while armed, the next tap
 * anywhere on the preview picks the exact colour of that spot (the real displayed
 * pixel, video included, via PixelCopy) and applies it through the armed callback.
 */
@Composable
fun EyedropperOverlay(modifier: Modifier = Modifier) {
    if (!EyedropperState.armed) return
    val context = LocalContext.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.boundsInWindow().topLeft }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val point = origin + offset
                    // Hide the overlay first so the hint chip is never sampled, then
                    // capture the tapped pixel once it has left the screen.
                    EyedropperState.hideOverlay()
                    Handler(Looper.getMainLooper()).postDelayed({
                        pickColorAt(context, point) { argb ->
                            if (argb != null) EyedropperState.deliver(argb)
                            else EyedropperState.cancel()
                        }
                    }, 60L)
                }
            }
            .testTag("eyedropper_overlay")
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.75f),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            ) {
                Icon(
                    Icons.Rounded.Colorize, contentDescription = null,
                    tint = CyanPrimary, modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Tap anywhere to pick a color",
                    color = Color.White, style = MaterialTheme.typography.labelMedium
                )
                IconButton(onClick = { EyedropperState.cancel() }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Cancel eyedropper", tint = Color.White)
                }
            }
        }
    }
}

/** Reads the displayed pixel at window point [point]; null when it cannot be read. */
private fun pickColorAt(context: Context, point: Offset, onResult: (Long?) -> Unit) {
    val activity = context.findActivity() ?: return onResult(null)
    val decor = activity.window.decorView
    val x = point.x.roundToInt().coerceIn(0, (decor.width - 1).coerceAtLeast(0))
    val y = point.y.roundToInt().coerceIn(0, (decor.height - 1).coerceAtLeast(0))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        // A small patch around the tap; its centre pixel is the picked colour.
        val left = (x - 2).coerceAtLeast(0)
        val top = (y - 2).coerceAtLeast(0)
        val right = (x + 3).coerceAtMost(decor.width)
        val bottom = (y + 3).coerceAtMost(decor.height)
        if (right <= left || bottom <= top) return onResult(null)
        val bitmap = Bitmap.createBitmap(right - left, bottom - top, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(
                activity.window, Rect(left, top, right, bottom), bitmap,
                { result ->
                    if (result == PixelCopy.SUCCESS) {
                        val pixel = bitmap.getPixel(x - left, y - top)
                        onResult(0xFF000000L or (pixel.toLong() and 0xFFFFFFL))
                    } else onResult(null)
                    bitmap.recycle()
                },
                Handler(Looper.getMainLooper())
            )
        } catch (e: Exception) {
            bitmap.recycle()
            onResult(null)
        }
    } else {
        // Older Android: draw the window (still images / canvas; video may be missing).
        runCatching {
            val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            decor.draw(android.graphics.Canvas(bitmap))
            val pixel = bitmap.getPixel(x, y)
            bitmap.recycle()
            onResult(0xFF000000L or (pixel.toLong() and 0xFFFFFFL))
        }.onFailure { onResult(null) }
    }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
