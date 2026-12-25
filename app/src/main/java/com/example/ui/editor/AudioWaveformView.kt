package com.example.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import com.example.media.WaveformEngine
import com.example.model.WaveformMath

/**
 * Mirrored waveform of the audio between [trimStartMs] and [trimEndMs] of [uri]. Every bar is the real peak of
 * the milliseconds it covers: quiet sound -> short bar, loud sound -> tall bar. Nothing is padded or faked;
 * silence is drawn as a hairline.
 */
@Composable
fun AudioWaveformView(
    uri: String,
    trimStartMs: Long,
    trimEndMs: Long,
    modifier: Modifier = Modifier,
    color: Color = Color.White.copy(alpha = 0.9f)
) {
    val ctx = LocalContext.current
    // Whatever peaks are already stored for this SOURCE show at once (split / trim /
    // scroll only re-slice them); a file still decoding in the background fills in
    // progressively as more peaks are published. The clip itself never waits for this.
    var peaks by remember(uri) { mutableStateOf(WaveformEngine.peek(uri)) }
    var loading by remember(uri) { mutableStateOf(peaks == null) }
    val revision by WaveformEngine.revision.collectAsState()
    LaunchedEffect(uri, revision) {
        WaveformEngine.peek(uri)?.let { peaks = it }
    }
    LaunchedEffect(uri) {
        WaveformEngine.ensureBackground(ctx, uri)
        peaks = WaveformEngine.load(ctx, uri) ?: peaks
        loading = false
    }

    Box(
        modifier.drawWithCache {
            val data = peaks
            val w = size.width
            val h = size.height
            val barPx = 2.dp.toPx().coerceAtLeast(1f)
            val step = maxOf(barPx, w / 4000f) // never more than ~4000 bars, even when zoomed far in
            val cols = if (data == null) 0 else (w / step).toInt().coerceAtLeast(1)
            val amps = if (data == null) FloatArray(0) else WaveformMath.columns(data, trimStartMs, trimEndMs, cols)
            val stroke = (step * 0.62f).coerceAtLeast(1f)
            onDrawBehind {
                val mid = h / 2f
                drawLine(color.copy(alpha = 0.25f), Offset(0f, mid), Offset(w, mid), strokeWidth = 1f)
                for (i in amps.indices) {
                    val half = (amps[i] * mid).coerceAtLeast(0.5f)
                    val x = (i + 0.5f) * step
                    drawLine(color, Offset(x, mid - half), Offset(x, mid + half), strokeWidth = stroke, cap = StrokeCap.Butt)
                }
            }
        }
    ) {
        // The real peaks are still being read from the file: say so, instead of looking like an empty track.
        // Once the first peaks are in, the growing waveform itself shows the progress.
        if (loading && peaks == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(14.dp),
                strokeWidth = 1.5.dp,
                color = color.copy(alpha = 0.6f)
            )
        }
    }
}
