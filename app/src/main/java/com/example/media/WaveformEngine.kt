package com.example.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.LruCache
import com.example.model.WaveformMath
import kotlinx.coroutines.Dispatchers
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
 */
object WaveformEngine {
    private const val MAGIC = 0x57465031 // "WFP1"
    private val memory = object : LruCache<String, ShortArray>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ShortArray): Int = value.size * 2
    }
    private val computeLock = Mutex()

    /** Per-millisecond peaks (0..32767) of [uriString], or null when it has no decodable audio. */
    suspend fun load(context: Context, uriString: String): ShortArray? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        val key = cacheKey(uri)
        memory.get(key)?.let { return@withContext it }
        val file = File(File(context.filesDir, "waveforms").apply { mkdirs() }, "$key.wfp")
        readCache(file)?.let { memory.put(key, it); return@withContext it }
        computeLock.withLock {
            memory.get(key)?.let { return@withLock it }
            val peaks = runCatching { decode(context, uri) }.getOrNull()
            if (peaks != null && peaks.isNotEmpty()) {
                memory.put(key, peaks)
                runCatching { writeCache(file, peaks) }
            }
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

    private fun decode(context: Context, uri: Uri): ShortArray? {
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

            if (mime == "audio/raw") { // uncompressed WAV: the samples are already PCM16
                val buf = ByteBuffer.allocate(256 * 1024).order(ByteOrder.LITTLE_ENDIAN)
                while (true) {
                    buf.clear()
                    val n = extractor.readSampleData(buf, 0)
                    if (n < 0) break
                    buf.limit(n); buf.position(0)
                    pushPcm16(acc, buf, n)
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
                    else -> if (inputDone && ++idleLoops > 400) outputDone = true // decoder stalled after EOS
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
