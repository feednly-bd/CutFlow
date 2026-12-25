package com.example.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Monitor
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MovieFilter
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Empty-home artwork, drawn 100% in code (Compose Canvas + vector icons).
 * No PNG / JPG / drawable image is used anywhere in this file.
 *
 * The "3D" feel comes from three things working together:
 *  1. the whole mascot tilts in real 3D (graphicsLayer rotationX / rotationY
 *     with a camera distance),
 *  2. parallax — backdrop, side cards and the character drift by different
 *     amounts as it tilts, and
 *  3. layered shading (offset shadow copies, highlights, a ground shadow
 *     that shrinks as the character bobs up).
 */

private data class Doodle(
    val icon: ImageVector,
    val x: Float,
    val y: Float,
    val sizeDp: Float,
    val color: Color,
    val rotation: Float,
    val phase: Float
)

private val PastelBlue = Color(0xFF9CC8E8)
private val PastelPink = Color(0xFFF2B8C6)
private val PastelYellow = Color(0xFFF2D38A)
private val PastelGreen = Color(0xFFA9DCC0)
private val PastelPurple = Color(0xFFC9BCE8)
private val PastelPeach = Color(0xFFF5C6A5)

// Positions follow the reference screenshot: a loose pastel pattern of
// editing doodles scattered over the whole screen.
private fun doodles(): List<Doodle> = listOf(
    Doodle(Icons.Outlined.Schedule, 0.04f, 0.015f, 34f, PastelBlue, -8f, 0.0f),
    Doodle(Icons.Outlined.Videocam, 0.24f, 0.02f, 36f, PastelPink, 6f, 0.7f),
    Doodle(Icons.Outlined.ContentCut, 0.43f, 0.018f, 34f, PastelYellow, 12f, 1.4f),
    Doodle(Icons.Outlined.MovieFilter, 0.62f, 0.015f, 34f, PastelGreen, -6f, 2.1f),
    Doodle(Icons.Outlined.Headphones, 0.10f, 0.105f, 38f, PastelBlue, -10f, 0.4f),
    Doodle(Icons.Outlined.PhotoLibrary, 0.31f, 0.10f, 40f, PastelPink, 10f, 1.1f),
    Doodle(Icons.Outlined.TextFields, 0.50f, 0.105f, 36f, PastelYellow, -8f, 1.8f),
    Doodle(Icons.Outlined.CropFree, 0.67f, 0.10f, 38f, PastelGreen, 0f, 2.5f),
    Doodle(Icons.Outlined.Upload, 0.85f, 0.10f, 38f, PastelPeach, 8f, 0.2f),
    Doodle(Icons.Outlined.Layers, 0.05f, 0.20f, 36f, PastelPurple, 0f, 0.9f),
    Doodle(Icons.Outlined.StarBorder, 0.22f, 0.20f, 38f, PastelBlue, 8f, 1.6f),
    Doodle(Icons.Outlined.Share, 0.42f, 0.20f, 36f, PastelPink, -6f, 2.3f),
    Doodle(Icons.Outlined.Tv, 0.60f, 0.20f, 38f, PastelYellow, 0f, 0.5f),
    Doodle(Icons.Outlined.Movie, 0.77f, 0.20f, 36f, PastelGreen, 6f, 1.2f),
    Doodle(Icons.Outlined.MusicNote, 0.92f, 0.20f, 38f, PastelPeach, 10f, 1.9f),
    Doodle(Icons.Outlined.AutoAwesome, 0.12f, 0.29f, 36f, PastelPurple, -14f, 0.3f),
    Doodle(Icons.Outlined.FavoriteBorder, 0.05f, 0.39f, 34f, PastelYellow, -8f, 1.0f),
    Doodle(Icons.AutoMirrored.Outlined.VolumeUp, 0.86f, 0.29f, 36f, PastelPink, 0f, 1.7f),
    Doodle(Icons.Outlined.Crop, 0.07f, 0.56f, 34f, PastelPeach, 14f, 0.6f),
    Doodle(Icons.Outlined.Schedule, 0.09f, 0.65f, 36f, PastelBlue, 0f, 1.3f),
    Doodle(Icons.Outlined.Refresh, 0.05f, 0.735f, 38f, PastelYellow, -20f, 2.0f),
    Doodle(Icons.Outlined.Tune, 0.22f, 0.74f, 38f, PastelGreen, 0f, 0.1f),
    Doodle(Icons.Outlined.Speed, 0.41f, 0.735f, 38f, PastelPeach, 0f, 0.8f),
    Doodle(Icons.Outlined.Visibility, 0.58f, 0.74f, 36f, PastelPurple, 0f, 1.5f),
    Doodle(Icons.Outlined.Smartphone, 0.75f, 0.73f, 38f, PastelBlue, 10f, 2.2f),
    Doodle(Icons.Outlined.Image, 0.86f, 0.65f, 36f, PastelPink, 8f, 0.4f),
    Doodle(Icons.Outlined.Videocam, 0.10f, 0.82f, 36f, PastelPeach, 0f, 1.1f),
    Doodle(Icons.Outlined.Flag, 0.28f, 0.82f, 36f, PastelPink, 6f, 1.8f),
    Doodle(Icons.Outlined.Monitor, 0.47f, 0.82f, 40f, PastelYellow, -6f, 2.5f),
    Doodle(Icons.Outlined.FastForward, 0.66f, 0.82f, 38f, PastelPurple, 0f, 0.7f),
    Doodle(Icons.Outlined.Campaign, 0.84f, 0.82f, 38f, PastelBlue, -12f, 1.4f),
    Doodle(Icons.Outlined.Layers, 0.04f, 0.91f, 36f, PastelPink, 0f, 2.1f),
    Doodle(Icons.Outlined.PhotoCamera, 0.22f, 0.91f, 38f, PastelYellow, 0f, 0.2f),
    Doodle(Icons.Outlined.Audiotrack, 0.40f, 0.91f, 36f, PastelGreen, 8f, 0.9f),
    Doodle(Icons.Outlined.Movie, 0.72f, 0.91f, 38f, PastelPurple, 0f, 1.6f),
    Doodle(Icons.Outlined.Mic, 0.90f, 0.91f, 36f, PastelBlue, 0f, 2.3f)
)

/** Pastel doodle pattern behind the empty state; every doodle drifts and sways. */
@Composable
fun HomeDoodleBackground(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "doodles")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "doodleTime"
    )
    val items = remember { doodles() }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        items.forEach { d ->
            val driftX = sin(t + d.phase) * 4f
            val driftY = cos(t * 0.9f + d.phase * 1.7f) * 5f
            Icon(
                imageVector = d.icon,
                contentDescription = null,
                tint = d.color.copy(alpha = 0.45f),
                modifier = Modifier
                    .offset(
                        x = maxWidth * d.x + driftX.dp,
                        y = maxHeight * d.y + driftY.dp
                    )
                    .size(d.sizeDp.dp)
                    .graphicsLayer {
                        rotationZ = d.rotation + sin(t + d.phase) * 5f
                    }
            )
        }
    }
}

/**
 * The picture-frame mascot. Tapping it starts a new project, so the empty
 * state is never a dead end.
 */
@Composable
fun HomeEmptyMascot(
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "mascot")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "mascotTime"
    )

    val bob = sin(t)               // -1..1, main float
    val sway = sin(t * 0.5f)       // slower side-to-side for the 3D tilt
    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .semantics { contentDescription = "No projects yet. Tap to create your first project." }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .graphicsLayer {
                // Real 3D tilt of the whole drawing.
                rotationY = sway * 8f
                rotationX = cos(t * 0.5f) * 4f
                cameraDistance = 14f * density
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawMascot(t = t, bob = bob, sway = sway)
        }
    }
}

private fun DrawScope.drawMascot(t: Float, bob: Float, sway: Float) {
    val w = size.width
    val h = size.height
    val u = minOf(w, h) // unit square the artwork is designed in
    val cx = w / 2f
    val cy = h / 2f

    // Parallax amounts: far layers move least, the character moves most.
    val farX = sway * u * 0.012f
    val midX = sway * u * 0.028f
    val nearX = sway * u * 0.045f
    val lift = bob * u * 0.022f

    // ---- ground shadow (shrinks / fades as the character floats up) ----
    val shadowScale = 1f - (bob * 0.5f + 0.5f) * 0.16f
    drawOval(
        color = Color(0xFF9AA0A6).copy(alpha = 0.35f - (bob * 0.5f + 0.5f) * 0.10f),
        topLeft = Offset(cx - u * 0.34f * shadowScale, cy + u * 0.40f),
        size = Size(u * 0.68f * shadowScale, u * 0.075f)
    )

    // ---- grey backdrop disc, with an offset darker copy for depth ----
    val discR = u * 0.415f
    val discC = Offset(cx + farX, cy - u * 0.02f + lift * 0.35f)
    drawCircle(Color(0xFFB9BDC2), discR, discC + Offset(u * 0.012f, u * 0.018f))
    drawCircle(Color(0xFFC9CDD1), discR, discC)
    // soft top-left highlight
    drawArc(
        color = Color.White.copy(alpha = 0.35f),
        startAngle = 150f,
        sweepAngle = 90f,
        useCenter = false,
        topLeft = Offset(discC.x - discR * 0.92f, discC.y - discR * 0.92f),
        size = Size(discR * 1.84f, discR * 1.84f),
        style = Stroke(width = u * 0.016f, cap = StrokeCap.Round)
    )

    // floating dots on the disc
    drawCircle(Color(0xFF5FA8D3), u * 0.014f,
        Offset(discC.x - u * 0.20f, discC.y - u * 0.34f + sin(t * 1.3f) * u * 0.012f))
    drawCircle(Color(0xFFF28BA8), u * 0.018f,
        Offset(discC.x + u * 0.02f, discC.y - u * 0.36f + cos(t * 1.1f) * u * 0.012f))
    drawCircle(Color(0xFFF28BA8), u * 0.015f,
        Offset(discC.x - u * 0.38f, discC.y + u * 0.16f + sin(t + 1f) * u * 0.010f))
    drawCircle(Color(0xFF5FA8D3), u * 0.020f,
        Offset(discC.x + u * 0.40f, discC.y + u * 0.20f + cos(t + 2f) * u * 0.010f))

    // ---- side picture cards (blue left, green right), gently rocking ----
    drawSideCard(
        center = Offset(cx - u * 0.235f + midX, cy + u * 0.015f - lift * 0.6f),
        cardW = u * 0.34f, cardH = u * 0.46f,
        rotation = -9f + sin(t * 0.8f) * 2.5f,
        frame = Color(0xFF5FA8D3), inner = Color(0xFFD6EBFA), hill = Color(0xFF9CC8E8)
    )
    drawSideCard(
        center = Offset(cx + u * 0.245f + midX, cy + u * 0.005f - lift * 0.6f),
        cardW = u * 0.34f, cardH = u * 0.46f,
        rotation = 8f + cos(t * 0.8f) * 2.5f,
        frame = Color(0xFF6FCF97), inner = Color(0xFFDFF5E6), hill = Color(0xFFA9DCC0)
    )

    // ---- sparkles ----
    drawSparkle(
        center = Offset(cx - u * 0.36f + nearX, cy - u * 0.20f + sin(t * 1.4f) * u * 0.014f),
        radius = u * 0.055f * (0.85f + 0.25f * sin(t * 2f)),
        color = Color(0xFFF7C948)
    )
    drawSparkle(
        center = Offset(cx + u * 0.38f + nearX, cy - u * 0.27f + cos(t * 1.6f) * u * 0.014f),
        radius = u * 0.042f * (0.85f + 0.25f * cos(t * 2.3f)),
        color = Color(0xFFF7C948)
    )

    // ---- the character ----
    val bodyW = u * 0.46f
    val bodyH = u * 0.56f
    val bodyCx = cx + nearX
    val bodyCy = cy + u * 0.02f - lift
    val bodyLeft = bodyCx - bodyW / 2f
    val bodyTop = bodyCy - bodyH / 2f
    val corner = CornerRadius(u * 0.055f, u * 0.055f)
    val orange = Color(0xFFF5A623)
    val orangeDark = Color(0xFFE08E0B)

    // legs (swing a little, opposite phases)
    val legSwingL = sin(t) * u * 0.016f
    val legSwingR = sin(t + PI.toFloat()) * u * 0.016f
    drawLine(
        orangeDark,
        Offset(bodyCx - bodyW * 0.24f, bodyTop + bodyH - u * 0.01f),
        Offset(bodyCx - bodyW * 0.30f + legSwingL, bodyTop + bodyH + u * 0.085f),
        strokeWidth = u * 0.034f, cap = StrokeCap.Round
    )
    drawLine(
        orangeDark,
        Offset(bodyCx + bodyW * 0.24f, bodyTop + bodyH - u * 0.01f),
        Offset(bodyCx + bodyW * 0.30f + legSwingR, bodyTop + bodyH + u * 0.085f),
        strokeWidth = u * 0.034f, cap = StrokeCap.Round
    )

    // left arm, waving
    val wave = sin(t * 2f) * 14f
    val shoulderL = Offset(bodyLeft + u * 0.01f, bodyCy + u * 0.02f)
    rotate(degrees = wave, pivot = shoulderL) {
        drawArc(
            color = orange,
            startAngle = 95f, sweepAngle = 105f, useCenter = false,
            topLeft = Offset(shoulderL.x - u * 0.115f, shoulderL.y - u * 0.115f),
            size = Size(u * 0.23f, u * 0.23f),
            style = Stroke(width = u * 0.036f, cap = StrokeCap.Round)
        )
    }

    // right arm holding the brush (brush drawn after the body so the hand
    // appears to grip it)
    val shoulderR = Offset(bodyLeft + bodyW - u * 0.01f, bodyCy + u * 0.02f)
    val brushWave = sin(t * 2f + 0.6f) * 9f
    rotate(degrees = brushWave, pivot = shoulderR) {
        drawArc(
            color = orange,
            startAngle = -20f, sweepAngle = 105f, useCenter = false,
            topLeft = Offset(shoulderR.x - u * 0.115f, shoulderR.y - u * 0.115f),
            size = Size(u * 0.23f, u * 0.23f),
            style = Stroke(width = u * 0.036f, cap = StrokeCap.Round)
        )
    }

    // body: offset shadow copy first (3D thickness), then the frame
    drawRoundRect(
        color = orangeDark,
        topLeft = Offset(bodyLeft + u * 0.014f, bodyTop + u * 0.020f),
        size = Size(bodyW, bodyH),
        cornerRadius = corner
    )
    drawRoundRect(
        color = orange,
        topLeft = Offset(bodyLeft, bodyTop),
        size = Size(bodyW, bodyH),
        cornerRadius = corner
    )
    // frame highlight down the left edge
    drawLine(
        Color.White.copy(alpha = 0.45f),
        Offset(bodyLeft + u * 0.020f, bodyTop + u * 0.07f),
        Offset(bodyLeft + u * 0.020f, bodyTop + bodyH - u * 0.07f),
        strokeWidth = u * 0.012f, cap = StrokeCap.Round
    )

    // inner picture
    val inset = u * 0.048f
    val innerLeft = bodyLeft + inset
    val innerTop = bodyTop + inset
    val innerW = bodyW - inset * 2f
    val innerH = bodyH - inset * 2.6f
    val innerCorner = CornerRadius(u * 0.035f, u * 0.035f)
    drawRoundRect(
        color = Color(0xFFFFF6E3),
        topLeft = Offset(innerLeft, innerTop),
        size = Size(innerW, innerH),
        cornerRadius = innerCorner
    )

    val innerPath = Path().apply {
        addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                left = innerLeft, top = innerTop,
                right = innerLeft + innerW, bottom = innerTop + innerH,
                cornerRadius = innerCorner
            )
        )
    }
    clipPath(innerPath) {
        // sun
        drawCircle(
            Color(0xFFF7C948), u * 0.034f,
            Offset(innerLeft + innerW * 0.80f, innerTop + innerH * 0.16f)
        )
        // green mountains along the bottom of the picture
        val baseY = innerTop + innerH
        val hills = Path().apply {
            moveTo(innerLeft, baseY)
            lineTo(innerLeft, innerTop + innerH * 0.78f)
            lineTo(innerLeft + innerW * 0.30f, innerTop + innerH * 0.56f)
            lineTo(innerLeft + innerW * 0.52f, innerTop + innerH * 0.74f)
            lineTo(innerLeft + innerW * 0.72f, innerTop + innerH * 0.58f)
            lineTo(innerLeft + innerW, innerTop + innerH * 0.80f)
            lineTo(innerLeft + innerW, baseY)
            close()
        }
        drawPath(hills, Color(0xFF7FCB9B))
    }

    // face — eyes look around and blink, cheeks, smile
    val lookX = sin(t * 0.7f) * u * 0.008f
    val lookY = cos(t * 0.9f) * u * 0.005f
    val blinkPhase = ((t / (2f * PI.toFloat())) * 3f) % 1f
    val eyeScaleY = if (blinkPhase > 0.94f) {
        val p = (blinkPhase - 0.94f) / 0.06f
        1f - sin(p * PI.toFloat()) * 0.88f
    } else 1f
    val eyeY = innerTop + innerH * 0.40f
    val eyeDx = innerW * 0.20f
    listOf(bodyCx - eyeDx, bodyCx + eyeDx).forEach { ex ->
        drawOval(
            color = Color(0xFF23272E),
            topLeft = Offset(
                ex - u * 0.026f + lookX,
                eyeY - u * 0.038f * eyeScaleY + lookY
            ),
            size = Size(u * 0.052f, u * 0.076f * eyeScaleY)
        )
        if (eyeScaleY > 0.5f) {
            drawCircle(
                Color.White, u * 0.009f,
                Offset(ex + u * 0.008f + lookX, eyeY - u * 0.016f + lookY)
            )
        }
    }
    // cheeks
    drawOval(
        Color(0xFFF7A8B8).copy(alpha = 0.9f),
        topLeft = Offset(bodyCx - eyeDx - u * 0.045f, eyeY + u * 0.035f),
        size = Size(u * 0.075f, u * 0.045f)
    )
    drawOval(
        Color(0xFFF7A8B8).copy(alpha = 0.9f),
        topLeft = Offset(bodyCx + eyeDx - u * 0.030f, eyeY + u * 0.035f),
        size = Size(u * 0.075f, u * 0.045f)
    )
    // smile (opens a touch as it bobs)
    val smile = u * (0.055f + (bob * 0.5f + 0.5f) * 0.012f)
    drawArc(
        color = Color(0xFF23272E),
        startAngle = 25f, sweepAngle = 130f, useCenter = false,
        topLeft = Offset(bodyCx - smile, eyeY + u * 0.015f),
        size = Size(smile * 2f, smile * 1.7f),
        style = Stroke(width = u * 0.014f, cap = StrokeCap.Round)
    )

    // paintbrush in the right hand, waving with the arm
    rotate(degrees = brushWave, pivot = shoulderR) {
        val hand = Offset(shoulderR.x + u * 0.105f, shoulderR.y - u * 0.045f)
        val tip = Offset(hand.x + u * 0.115f, hand.y - u * 0.235f)
        // handle
        drawLine(
            Color(0xFFA9713F), hand, tip,
            strokeWidth = u * 0.030f, cap = StrokeCap.Round
        )
        // ferrule
        val ferrule = Offset(
            hand.x + (tip.x - hand.x) * 0.78f,
            hand.y + (tip.y - hand.y) * 0.78f
        )
        drawLine(
            Color(0xFFB9BDC2), ferrule, tip,
            strokeWidth = u * 0.034f, cap = StrokeCap.Round
        )
        // pink bristles
        val bristleTip = Offset(tip.x + u * 0.030f, tip.y - u * 0.075f)
        val bristles = Path().apply {
            moveTo(tip.x - u * 0.020f, tip.y + u * 0.012f)
            quadraticTo(
                tip.x + u * 0.005f, tip.y - u * 0.055f,
                bristleTip.x, bristleTip.y
            )
            quadraticTo(
                tip.x + u * 0.038f, tip.y - u * 0.030f,
                tip.x + u * 0.022f, tip.y + u * 0.014f
            )
            close()
        }
        drawPath(bristles, Color(0xFFF2789F))
        // hand gripping the handle
        drawCircle(orange, u * 0.030f, hand)
    }

    // magnifier doodle at the right edge, like the reference
    translate(left = nearX, top = sin(t * 1.2f + 1f) * u * 0.012f) {
        val magC = Offset(cx + u * 0.445f, cy - u * 0.13f)
        drawCircle(
            Color(0xFF7FCB9B), u * 0.042f, magC,
            style = Stroke(width = u * 0.011f)
        )
        drawLine(
            Color(0xFF7FCB9B),
            Offset(magC.x - u * 0.018f, magC.y), Offset(magC.x + u * 0.018f, magC.y),
            strokeWidth = u * 0.010f, cap = StrokeCap.Round
        )
        drawLine(
            Color(0xFF7FCB9B),
            Offset(magC.x, magC.y - u * 0.018f), Offset(magC.x, magC.y + u * 0.018f),
            strokeWidth = u * 0.010f, cap = StrokeCap.Round
        )
        drawLine(
            Color(0xFF7FCB9B),
            Offset(magC.x + u * 0.032f, magC.y + u * 0.032f),
            Offset(magC.x + u * 0.065f, magC.y + u * 0.075f),
            strokeWidth = u * 0.011f, cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawSideCard(
    center: Offset,
    cardW: Float,
    cardH: Float,
    rotation: Float,
    frame: Color,
    inner: Color,
    hill: Color
) {
    rotate(degrees = rotation, pivot = center) {
        val left = center.x - cardW / 2f
        val top = center.y - cardH / 2f
        val corner = CornerRadius(cardW * 0.10f, cardW * 0.10f)
        // thickness shadow
        drawRoundRect(
            color = frame.copy(alpha = 0.55f),
            topLeft = Offset(left + cardW * 0.03f, top + cardH * 0.025f),
            size = Size(cardW, cardH),
            cornerRadius = corner
        )
        drawRoundRect(
            color = frame,
            topLeft = Offset(left, top),
            size = Size(cardW, cardH),
            cornerRadius = corner
        )
        val inset = cardW * 0.11f
        val innerLeft = left + inset
        val innerTop = top + inset
        val innerW = cardW - inset * 2f
        val innerH = cardH - inset * 2.4f
        drawRoundRect(
            color = inner,
            topLeft = Offset(innerLeft, innerTop),
            size = Size(innerW, innerH),
            cornerRadius = CornerRadius(cardW * 0.07f, cardW * 0.07f)
        )
        val clip = Path().apply {
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    left = innerLeft, top = innerTop,
                    right = innerLeft + innerW, bottom = innerTop + innerH,
                    cornerRadius = CornerRadius(cardW * 0.07f, cardW * 0.07f)
                )
            )
        }
        clipPath(clip) {
            drawCircle(
                Color(0xFFF7C948).copy(alpha = 0.85f), cardW * 0.07f,
                Offset(innerLeft + innerW * 0.76f, innerTop + innerH * 0.20f)
            )
            val baseY = innerTop + innerH
            val hills = Path().apply {
                moveTo(innerLeft, baseY)
                lineTo(innerLeft, innerTop + innerH * 0.74f)
                lineTo(innerLeft + innerW * 0.38f, innerTop + innerH * 0.52f)
                lineTo(innerLeft + innerW * 0.62f, innerTop + innerH * 0.70f)
                lineTo(innerLeft + innerW, innerTop + innerH * 0.56f)
                lineTo(innerLeft + innerW, baseY)
                close()
            }
            drawPath(hills, hill)
        }
    }
}

private fun DrawScope.drawSparkle(center: Offset, radius: Float, color: Color) {
    val r = radius
    val waist = r * 0.22f
    val path = Path().apply {
        moveTo(center.x, center.y - r)
        quadraticTo(center.x + waist, center.y - waist, center.x + r, center.y)
        quadraticTo(center.x + waist, center.y + waist, center.x, center.y + r)
        quadraticTo(center.x - waist, center.y + waist, center.x - r, center.y)
        quadraticTo(center.x - waist, center.y - waist, center.x, center.y - r)
        close()
    }
    drawPath(path, color)
}
