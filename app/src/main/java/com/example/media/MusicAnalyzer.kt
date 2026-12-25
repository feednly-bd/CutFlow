package com.example.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import com.example.model.EditorProject
import com.example.model.MusicFrame
import com.example.model.musicSourceAt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Music analysis from the BeatVisualizer system: the music file is decoded once with
 * MediaCodec, an FFT runs 30 times a second, and every frame's spectrum bands, level,
 * bass / mid / treble and beat envelope are precomputed. Visualizers and music-synced
 * effects then read the frame for the playhead (preview) or the frame being written
 * (export), so both move to the same beat. Results are cached in memory and on disk.
 */
object MusicAnalyzer {
    private const val FPS = 30
    private const val NB = MusicFrame.BANDS
    private const val N = 2048
    private const val BASS_END = 8
    private const val MID_END = 20

    class Features(
        val durationMs: Long,
        private val bands: Array<FloatArray>,
        private val level: FloatArray,
        private val bass: FloatArray,
        private val mid: FloatArray,
        private val treble: FloatArray,
        private val beat: FloatArray
    ) {
        fun frameAt(ms: Long): MusicFrame {
            val n = bands.size
            if (n == 0) return MusicFrame.SILENT
            val pos = ms.coerceAtLeast(0) * FPS / 1000f
            val i0 = pos.toInt().coerceIn(0, n - 1)
            val i1 = min(i0 + 1, n - 1)
            val fr = (pos - i0).coerceIn(0f, 1f)
            fun l(a: FloatArray) = a[i0] + (a[i1] - a[i0]) * fr
            val b = FloatArray(NB) { bands[i0][it] + (bands[i1][it] - bands[i0][it]) * fr }
            return MusicFrame(b, l(level), l(bass), l(mid), l(treble), l(beat))
        }

        fun write(file: File) {
            file.outputStream().buffered().use { o ->
                val d = java.io.DataOutputStream(o)
                d.writeInt(FPS); d.writeLong(durationMs); d.writeInt(bands.size)
                for (b in bands) for (v in b) d.writeFloat(v)
                for (a in arrayOf(level, bass, mid, treble, beat)) for (v in a) d.writeFloat(v)
            }
        }

        companion object {
            fun read(file: File): Features? = runCatching {
                file.inputStream().buffered().use { ins ->
                    val d = java.io.DataInputStream(ins)
                    require(d.readInt() == FPS)
                    val dur = d.readLong()
                    val n = d.readInt()
                    require(n in 3..2_000_000)
                    val bands = Array(n) { FloatArray(NB) { d.readFloat() } }
                    fun arr() = FloatArray(n) { d.readFloat() }
                    Features(dur, bands, arr(), arr(), arr(), arr(), arr())
                }
            }.getOrNull()
        }
    }

    private val cache = ConcurrentHashMap<String, Features>()
    private val analysing = ConcurrentHashMap.newKeySet<String>()

    /**
     * The music frame at the editor playhead, kept current by the ViewModel for the preview.
     * Snapshot state: the preview layer that reads it redraws when it changes, also while paused.
     */
    var currentFrame: MusicFrame by mutableStateOf(MusicFrame.SILENT)

    /** The part decoded so far of music that is still being analysed (preview only, never export). */
    private val partial = ConcurrentHashMap<String, Features>()

    private val _progress = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** Percent done of every analysis that is running now. */
    val progress = _progress.asStateFlow()

    private val _revision = MutableStateFlow(0)
    /** Goes up every time more analysed music becomes readable. */
    val revision = _revision.asStateFlow()

    private fun cacheFile(context: Context, uri: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
        return File(File(context.cacheDir, "music-features").apply { mkdirs() }, "$hash.bin")
    }

    /**
     * Analysed features for [uri] from memory only, else null. Never touches the disk:
     * this runs on every playhead tick and every exported frame, and a disk probe
     * (hash + mkdirs + open) there would stutter the preview. The disk cache is read
     * once, inside [ensure], off the main thread.
     */
    fun cached(uri: String): Features? = cache[uri]

    /** Makes sure [uri] is analysed (decode + FFT), then returns its features. */
    suspend fun ensure(context: Context, uri: String): Features? {
        cache[uri]?.let { return it }
        // Another caller (panel / preview / export) is already analysing this music:
        // wait for its result instead of giving up and leaving the beat silent.
        while (uri in analysing) {
            delay(100)
            cache[uri]?.let { return it }
        }
        if (!analysing.add(uri)) return ensure(context, uri)
        return try {
            _progress.update { it + (uri to 0) }
            val f = withContext(Dispatchers.IO) { Features.read(cacheFile(context, uri)) }
                ?: withContext(Dispatchers.Default) {
                    analyse(
                        context, Uri.parse(uri),
                        onPartial = { partial[uri] = it; _revision.update { r -> r + 1 } },
                        onProgress = { percent -> _progress.update { it + (uri to percent) } }
                    )
                }
            cache[uri] = f
            _revision.update { it + 1 }
            withContext(Dispatchers.IO) { runCatching { f.write(cacheFile(context, uri)) } }
            f
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("MusicAnalyzer", "analysis failed for $uri", e)
            null
        } finally {
            partial.remove(uri)
            _progress.update { it - uri }
            analysing.remove(uri)
        }
    }

    /** The frame at [timelineMs] from already-analysed music only (never blocks). */
    fun cachedFrame(context: Context, project: EditorProject, timelineMs: Long): MusicFrame {
        val src = project.musicSourceAt(timelineMs) ?: return MusicFrame.SILENT
        val sourceMs = src.sourceMsAt(timelineMs)
        val f = cached(src.uri)
            ?: partial[src.uri]?.takeIf { sourceMs < it.durationMs }
            ?: return MusicFrame.SILENT
        return f.frameAt(sourceMs)
    }

    // ------------------------------------------------------------------ decode + FFT

    private suspend fun analyse(
        ctx: Context,
        uri: Uri,
        onPartial: (Features) -> Unit,
        onProgress: (Int) -> Unit
    ): Features {
        val ex = MediaExtractor()
        if (uri.scheme == "file" && uri.path != null) ex.setDataSource(uri.path!!)
        else ex.setDataSource(ctx, uri, null)
        var track = -1
        for (i in 0 until ex.trackCount) {
            val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            if (mime?.startsWith("audio/") == true) { track = i; break }
        }
        require(track >= 0) { "no audio track" }
        ex.selectTrack(track)
        val inFmt = ex.getTrackFormat(track)
        val mime = inFmt.getString(MediaFormat.KEY_MIME)!!
        val durationUs = if (inFmt.containsKey(MediaFormat.KEY_DURATION)) inFmt.getLong(MediaFormat.KEY_DURATION) else 0L
        // Speed hints first; some decoders refuse them, then the plain format is used.
        fun open(fast: Boolean): MediaCodec {
            val format = ex.getTrackFormat(track)
            if (fast) {
                format.setInteger(MediaFormat.KEY_PRIORITY, 1)
                format.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
            }
            val c = MediaCodec.createDecoderByType(mime)
            return try {
                c.configure(format, null, null, 0)
                c.start()
                c
            } catch (e: Exception) {
                c.release()
                throw e
            }
        }
        val codec = runCatching { open(true) }.getOrElse { open(false) }
        var channels = inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val proc = FrameProcessor()
        proc.setRate(inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE))
        val info = MediaCodec.BufferInfo()
        var inDone = false
        var outDone = false
        var tmp = ShortArray(8192)
        var nextPartial = FPS // first usable result after one second of music, then 2 s, 4 s ...
        var percent = 0
        try {
            while (!outDone) {
                coroutineContext.ensureActive()
                if (proc.frameCount >= nextPartial) {
                    onPartial(proc.finish())
                    nextPartial *= 2
                }
                if (durationUs > 0L) {
                    val now = (ex.sampleTime * 100 / durationUs).toInt().coerceIn(0, 99)
                    if (now > percent) { percent = now; onProgress(now) }
                }
                while (!inDone) {
                    val ii = codec.dequeueInputBuffer(0)
                    if (ii < 0) break
                    val buf = codec.getInputBuffer(ii)!!
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inDone = true
                    } else {
                        codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                        ex.advance()
                    }
                }
                var timeout = 3_000L
                while (true) {
                    val oi = codec.dequeueOutputBuffer(info, timeout)
                    timeout = 0L
                    if (oi >= 0) {
                        val ob = codec.getOutputBuffer(oi)!!
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        val sb = ob.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val cnt = sb.remaining()
                        if (tmp.size < cnt) tmp = ShortArray(cnt)
                        sb.get(tmp, 0, cnt)
                        val ch = max(1, channels)
                        val inv = 1f / (ch * 32768f)
                        var k = 0
                        while (k + ch <= cnt) {
                            var sum = 0
                            for (c in 0 until ch) sum += tmp[k + c]
                            proc.push(sum * inv)
                            k += ch
                        }
                        codec.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { outDone = true; break }
                    } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val nf = codec.outputFormat
                        channels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        proc.setRate(nf.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                    } else break
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            ex.release()
        }
        return proc.finish()
    }

    private class FrameProcessor {
        private val fft = Fft(N)
        private val win = FloatArray(N) { (0.5 - 0.5 * cos(2.0 * PI * it / (N - 1))).toFloat() }
        private val ring = FloatArray(N)
        private var wp = 0
        private var hop = 0
        private var hopCount = 0
        private val lo = IntArray(NB)
        private val hi = IntArray(NB)
        private val re = FloatArray(N)
        private val im = FloatArray(N)
        private val rawBands = ArrayList<FloatArray>()
        private val rawRms = ArrayList<Float>()
        val frameCount: Int get() = rawBands.size

        fun setRate(sr: Int) {
            hop = max(1, sr / FPS)
            val f0 = 40.0
            val f1 = min(16000.0, sr / 2.0 - 1)
            for (b in 0 until NB) {
                val fa = f0 * (f1 / f0).pow(b.toDouble() / NB)
                val fb = f0 * (f1 / f0).pow((b + 1.0) / NB)
                val l = (fa * N / sr).toInt().coerceIn(1, N / 2 - 2)
                lo[b] = l
                hi[b] = max(l + 1, (fb * N / sr).toInt()).coerceAtMost(N / 2 - 1)
            }
        }

        fun push(s: Float) {
            ring[wp] = s
            wp = (wp + 1) % N
            if (++hopCount >= hop) { hopCount = 0; process() }
        }

        private fun process() {
            var sq = 0f
            for (i in 0 until N) {
                val v = ring[(wp + i) % N]
                re[i] = v * win[i]; im[i] = 0f
                sq += v * v
            }
            fft.transform(re, im)
            val out = FloatArray(NB)
            for (b in 0 until NB) {
                var sum = 0f
                for (k in lo[b] until hi[b]) sum += sqrt(re[k] * re[k] + im[k] * im[k])
                out[b] = ln(1f + sum / (hi[b] - lo[b]))
            }
            rawBands.add(out)
            rawRms.add(sqrt(sq / N))
        }

        fun finish(): Features {
            val n = rawBands.size
            require(n > 2) { "audio too short" }
            val bands = Array(n) { FloatArray(NB) }
            for (b in 0 until NB) {
                val col = FloatArray(n) { rawBands[it][b] }
                val sorted = col.sortedArray()
                val p95 = max(sorted[(n * 0.95f).toInt().coerceIn(0, n - 1)], 1e-4f)
                for (k in 0 until n) bands[k][b] = (col[k] / p95).coerceIn(0f, 1f).pow(1.5f)
            }
            val rmsSorted = rawRms.sorted()
            val rmsP95 = max(rmsSorted[(n * 0.95f).toInt().coerceIn(0, n - 1)], 1e-4f)
            val levelRaw = FloatArray(n) { (rawRms[it] / rmsP95).coerceIn(0f, 1f).pow(0.8f) }
            val bassRaw = FloatArray(n) { avg(bands[it], 0, BASS_END) }
            val midRaw = FloatArray(n) { avg(bands[it], BASS_END, MID_END) }
            val trebRaw = FloatArray(n) { avg(bands[it], MID_END, NB) }

            // Beat: bass positive flux against an adaptive threshold, decaying envelope.
            val beat = FloatArray(n)
            var meanFlux = 0f
            var last = -10
            var env = 0f
            for (k in 1 until n) {
                val flux = max(0f, bassRaw[k] - bassRaw[k - 1])
                val onset = flux > meanFlux * 1.8f + 0.03f && k - last >= 4
                meanFlux += (flux - meanFlux) / 30f
                env *= 0.80f
                if (onset) { last = k; env = max(env, (0.65f + flux * 2f).coerceAtMost(1f)) }
                beat[k] = env
            }
            for (b in 0 until NB) smoothBand(bands, b)
            return Features(
                n * 1000L / FPS, bands,
                smooth(levelRaw), smooth(bassRaw), smooth(midRaw), smooth(trebRaw), beat
            )
        }

        private fun avg(a: FloatArray, from: Int, to: Int): Float {
            var s = 0f
            for (i in from until to) s += a[i]
            return s / (to - from)
        }

        private fun smooth(a: FloatArray): FloatArray {
            var prev = 0f
            for (i in a.indices) {
                val x = a[i]
                prev += (x - prev) * (if (x >= prev) 0.8f else 0.3f)
                a[i] = prev
            }
            return a
        }

        private fun smoothBand(frames: Array<FloatArray>, b: Int) {
            var prev = 0f
            for (k in frames.indices) {
                val x = frames[k][b]
                prev += (x - prev) * (if (x >= prev) 0.8f else 0.3f)
                frames[k][b] = prev
            }
        }
    }

    /** In-place radix-2 FFT (n is a power of two), from the BeatVisualizer app. */
    private class Fft(private val n: Int) {
        private val cosT = FloatArray(n / 2) { cos(2.0 * PI * it / n).toFloat() }
        private val sinT = FloatArray(n / 2) { (-sin(2.0 * PI * it / n)).toFloat() }
        private val rev = IntArray(n).also { r ->
            val bits = Integer.numberOfTrailingZeros(n)
            for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bits)
        }

        fun transform(re: FloatArray, im: FloatArray) {
            for (i in 0 until n) {
                val j = rev[i]
                if (j > i) {
                    val tr = re[i]; re[i] = re[j]; re[j] = tr
                    val ti = im[i]; im[i] = im[j]; im[j] = ti
                }
            }
            var size = 2
            while (size <= n) {
                val half = size / 2
                val step = n / size
                var i = 0
                while (i < n) {
                    var k = 0
                    for (j in i until i + half) {
                        val wr = cosT[k]
                        val wi = sinT[k]
                        val tr = re[j + half] * wr - im[j + half] * wi
                        val ti = re[j + half] * wi + im[j + half] * wr
                        re[j + half] = re[j] - tr
                        im[j + half] = im[j] - ti
                        re[j] += tr
                        im[j] += ti
                        k += step
                    }
                    i += size
                }
                size *= 2
            }
        }
    }
}
