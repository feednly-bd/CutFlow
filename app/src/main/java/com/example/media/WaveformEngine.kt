package com.example.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.LruCache
import com.example.model.WaveformMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Real waveform data: decodes the audio of a file to PCM and stores the loudest sample of EVERY millisecond.
 * Results are cached in memory and on disk (`files/waveforms`), so each file is decoded only once.
 *
 * The peaks belong to the SOURCE (uri, plus length/mtime for plain files), never to a clip: adding,
 * splitting, trimming, duplicating or scrolling past an audio layer only re-reads / re-slices the
 * stored peaks (index = source millisecond) and never starts a new decode. Decoding itself always
 * runs in the background via [ensureBackground] and publishes progressively ([peek] + [revision]),
 * so a clip lands on the timeline the moment it is picked and its waveform fills in behind it -
 * adding audio never waits for a full decode of the file.
 */
object WaveformEngine {
    private const val MAGIC = 0x57465031 // "WFP1"
    private val memory = object : LruCache<String, ShortArray>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ShortArray): Int = value.size * 2
    }
    // One lock PER FILE: a slow or stuck decode of one file must never queue every other
    // waveform behind it (that made newly added audio look unprocessed on the timeline).
    private val computeLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    // Background decode scope: deliberately NOT tied to any composition or ViewModel, so
    // scrolling, splitting, trimming, selecting or closing a panel can never cancel or
    // restart a waveform that is already being read.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // Peaks decoded SO FAR for a file still being read (left part real, the rest not yet
    // known). Published as they grow so the timeline waveform fills in progressively
    // instead of appearing only after the whole file has been decoded.
    private val partials = java.util.concurrent.ConcurrentHashMap<String, ShortArray>()

    // Files that could not be decoded, remembered briefly so scrolling a broken clip in
    // and out of view does not re-run a doomed full decode every time.
    private val failedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val FAILED_RETRY_MS = 60_000L

    private val _revision = MutableStateFlow(0)
    /** Goes up whenever more peaks (partial or complete) become readable via [peek]. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /**
     * Starts reading [uriString]'s waveform in the background if it is not already known,
     * and returns immediately. Safe to call on every add / split / scroll: for a source
     * that is cached or already decoding this is a no-op.
     */
    fun ensureBackground(context: Context, uriString: String) {
        val key = cacheKey(Uri.parse(uriString))
        if (memory.get(key) != null || key in inFlight) return
        val failed = failedAt[key]
        if (failed != null && System.currentTimeMillis() - failed < FAILED_RETRY_MS) return
        if (!inFlight.add(key)) return
        val appContext = context.applicationContext
        scope.launch {
            try {
                load(appContext, uriString)
            } finally {
                inFlight.remove(key)
            }
        }
    }

    /** Peaks already readable for [uriString] (complete or partial), or null. Never decodes. */
    fun peek(uriString: String): ShortArray? {
        val key = cacheKey(Uri.parse(uriString))
        return memory.get(key) ?: partials[key]
    }

    /** Per-millisecond peaks (0..32767) of [uriString], or null when it has no decodable audio. */
    suspend fun load(context: Context, uriString: String): ShortArray? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        val key = cacheKey(uri)
        memory.get(key)?.let { return@withContext it }
        val file = File(File(context.filesDir, "waveforms").apply { mkdirs() }, "$key.wfp")
        readCache(file)?.let { memory.put(key, it); _revision.update { r -> r + 1 }; return@withContext it }
        val failed = failedAt[key]
        if (failed != null && System.currentTimeMillis() - failed < FAILED_RETRY_MS) {
            return@withContext null
        }
        computeLocks.getOrPut(key) { Mutex() }.withLock {
            memory.get(key)?.let { return@withLock it }
            // Another caller may have just failed this same file while we waited.
            val failedWhileWaiting = failedAt[key]
            if (failedWhileWaiting != null &&
                System.currentTimeMillis() - failedWhileWaiting < FAILED_RETRY_MS
            ) {
                return@withLock null
            }
            val peaks = runCatching {
                decode(context, uri) { partial ->
                    partials[key] = partial
                    _revision.update { r -> r + 1 }
                }
            }.getOrNull()
            partials.remove(key)
            if (peaks != null && peaks.isNotEmpty()) {
                failedAt.remove(key)
                memory.put(key, peaks)
                runCatching { writeCache(file, peaks) }
            } else {
                failedAt[key] = System.currentTimeMillis()
            }
            _revision.update { r -> r + 1 }
            peaks?.takeIf { it.isNotEmpty() }
        }
    }

    private fun cacheKey(uri: Uri): String {
        val f = if (uri.scheme == "file" && uri.path != null) File(uri.path!!) else null
        val raw = uri.toString() + "|" + (f?.length() ?: 0L) + "|" + (f?.lastModified() ?: 0L)
        return MessageDigest.getInstance("SHA-1").digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun readCache(file: File): ShortArray? = runCatching {
        if (!file.exists()) return null
        DataInputStream(file.inputStream().buffered()).use { s ->
            if (s.readInt() != MAGIC) return null
            val n = s.readInt()
            if (n <= 0 || n > 20_000_000) return null
            val bytes = ByteArray(n * 2)
            s.readFully(bytes)
            val out = ShortArray(n)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
            out
        }
    }.getOrNull()

    private fun writeCache(file: File, peaks: ShortArray) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { s ->
            s.writeInt(MAGIC)
            s.writeInt(peaks.size)
            val bb = ByteBuffer.allocate(peaks.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            bb.asShortBuffer().put(peaks)
            s.write(bb.array())
        }
        if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
    }

    private fun decode(
        context: Context,
        uri: Uri,
        onPartial: (ShortArray) -> Unit = {}
    ): ShortArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            if (uri.scheme == "file" && uri.path != null) extractor.setDataSource(uri.path!!)
            else extractor.setDataSource(context, uri, null)

            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { track = i; fmt = f; break }
            }
            if (track < 0 || fmt == null) return null
            extractor.selectTrack(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val rate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val chans = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            val expectedMs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) (fmt.getLong(MediaFormat.KEY_DURATION) / 1000L).toInt() + 64 else 0
            val acc = WaveformMath.PeakAccumulator(rate, chans, expectedMs)
            // Publish progressively, about fifty times over the whole file (and at least
            // every 2 s of audio), so the timeline waveform fills in while decoding runs
            // in the background instead of popping in only at the very end.
            val publishEveryMs = maxOf(2_000, expectedMs / 50)
            var lastPublishedMs = 0
            fun publishPartial() {
                if (acc.completedMs - lastPublishedMs >= publishEveryMs) {
                    lastPublishedMs = acc.completedMs
                    onPartial(acc.snapshot())
                }
            }

            if (mime == "audio/raw") { // uncompressed WAV: the samples are already PCM16
                val buf = ByteBuffer.allocate(256 * 1024).order(ByteOrder.LITTLE_ENDIAN)
                while (true) {
                    buf.clear()
                    val n = extractor.readSampleData(buf, 0)
                    if (n < 0) break
                    buf.limit(n); buf.position(0)
                    pushPcm16(acc, buf, n)
                    publishPartial()
                    extractor.advance()
                }
                return acc.finish()
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var floatPcm = false
            var idleLoops = 0
            while (!outputDone) {
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(5_000)
                    if (ii >= 0) {
                        val ib = codec.getInputBuffer(ii)!!
                        val n = extractor.readSampleData(ib, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 5_000)
                when {
                    oi >= 0 -> {
                        idleLoops = 0
                        val ob = codec.getOutputBuffer(oi)
                        if (ob != null && info.size > 0) {
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            val bb = ob.slice().order(ByteOrder.LITTLE_ENDIAN)
                            if (floatPcm) pushFloat(acc, bb, info.size) else pushPcm16(acc, bb, info.size)
                            publishPartial()
                        }
                        codec.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        val r = if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) of.getInteger(MediaFormat.KEY_SAMPLE_RATE) else rate
                        val c = if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) of.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else chans
                        acc.setFormat(r, c)
                        floatPcm = of.containsKey("pcm-encoding") && of.getInteger("pcm-encoding") == 4 // ENCODING_PCM_FLOAT
                    }
                    // Decoder stalled (no output for ~2 s), whether or not all input was fed:
                    // stop instead of holding this file's lock forever.
                    else -> if (++idleLoops > 400) outputDone = true
                }
            }
            return acc.finish()
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun pushPcm16(acc: WaveformMath.PeakAccumulator, bb: ByteBuffer, bytes: Int) {
        val n = bytes / 2
        val arr = ShortArray(n)
        bb.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(arr, 0, n)
        acc.addPcm16(arr, n)
    }

    private fun pushFloat(acc: WaveformMath.PeakAccumulator, bb: ByteBuffer, bytes: Int) {
        val n = bytes / 4
        val arr = FloatArray(n)
        bb.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(arr, 0, n)
        acc.addFloat(arr, n)
    }
}
