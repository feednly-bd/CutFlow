package com.example.model

/**
 * Pure (Android-free) waveform maths.
 *
 * The waveform of a clip is stored as ONE peak value per millisecond of the real decoded audio
 * (`ShortArray`, index = millisecond, value = largest |sample| of that millisecond across all channels,
 * 0..32767). Nothing here estimates or smooths anything: quiet audio produces small values and loud audio
 * produces large values.
 */
object WaveformMath {
    const val FULL_SCALE = 32767

    /**
     * Collects decoded PCM and turns it into per-millisecond peaks.
     * Feed interleaved samples in playback order with [addPcm16] / [addFloat], then call [finish].
     */
    class PeakAccumulator(sampleRate: Int, channels: Int, expectedMs: Int = 0) {
        private var rate = sampleRate.coerceAtLeast(1)
        private var ch = channels.coerceAtLeast(1)
        private var out = ShortArray(expectedMs.coerceAtLeast(1024))
        private var size = 0
        private var framesSeen = 0L
        private var bucket = 0                 // millisecond currently being filled
        private var bucketEndFrame = frameWhereMsEnds(0)
        private var peak = 0

        /** The decoder may report its real format only after the first buffer. */
        fun setFormat(sampleRate: Int, channels: Int) {
            rate = sampleRate.coerceAtLeast(1)
            ch = channels.coerceAtLeast(1)
            bucketEndFrame = frameWhereMsEnds(bucket)
        }

        // first frame index that already belongs to millisecond (ms + 1)
        private fun frameWhereMsEnds(ms: Int): Long = ((ms + 1).toLong() * rate + 999L) / 1000L

        private fun push(v: Short) {
            if (size == out.size) out = out.copyOf(out.size * 2)
            out[size++] = v
        }

        private fun advanceFrame(framePeak: Int) {
            if (framesSeen >= bucketEndFrame) {
                // close the finished millisecond(s); gaps (rate < 1000 Hz) repeat the last peak value
                push(peak.coerceAtMost(FULL_SCALE).toShort())
                bucket++
                bucketEndFrame = frameWhereMsEnds(bucket)
                while (framesSeen >= bucketEndFrame) {
                    push(0)
                    bucket++
                    bucketEndFrame = frameWhereMsEnds(bucket)
                }
                peak = 0
            }
            if (framePeak > peak) peak = framePeak
            framesSeen++
        }

        /** [count] interleaved 16-bit samples from [data]. */
        fun addPcm16(data: ShortArray, count: Int) {
            var i = 0
            val n = count.coerceAtMost(data.size)
            while (i + ch <= n) {
                var fp = 0
                for (c in 0 until ch) {
                    val v = data[i + c].toInt()
                    val a = if (v < 0) -v else v
                    if (a > fp) fp = a
                }
                advanceFrame(fp)
                i += ch
            }
        }

        /** [count] interleaved float samples (-1..1) from [data]. */
        fun addFloat(data: FloatArray, count: Int) {
            var i = 0
            val n = count.coerceAtMost(data.size)
            while (i + ch <= n) {
                var fp = 0
                for (c in 0 until ch) {
                    val a = Math.abs(data[i + c])
                    val q = (a * FULL_SCALE).toInt().coerceAtMost(FULL_SCALE)
                    if (q > fp) fp = q
                }
                advanceFrame(fp)
                i += ch
            }
        }

        /** Milliseconds fully closed so far (the in-progress millisecond is not counted). */
        val completedMs: Int get() = size

        /**
         * The peaks closed so far, without disturbing the accumulator: the waveform of a file
         * that is still decoding can be drawn progressively, left part real, rest still flat.
         * Index = source millisecond, exactly as in [finish], so a later snapshot only ever
         * extends the earlier one - split / trim re-slicing stays aligned to source time.
         */
        fun snapshot(): ShortArray = out.copyOf(size)

        fun finish(): ShortArray {
            if (framesSeen > 0) push(peak.coerceAtMost(FULL_SCALE).toShort())
            return out.copyOf(size)
        }
    }

    /**
     * Largest peak (0..1) of the source range for each of [columns] equal slices of
     * [trimStartMs]..[trimEndMs]. A slice that covers several milliseconds reports its true maximum, so a
     * short loud spike is never lost when zoomed out; a slice inside one millisecond reports that millisecond.
     */
    fun columns(peaks: ShortArray, trimStartMs: Long, trimEndMs: Long, columns: Int): FloatArray {
        val out = FloatArray(columns.coerceAtLeast(0))
        if (out.isEmpty() || peaks.isEmpty()) return out
        val start = trimStartMs.coerceAtLeast(0L)
        val span = (trimEndMs - start).coerceAtLeast(1L)
        for (c in out.indices) {
            val from = start + span * c / out.size
            val to = start + span * (c + 1) / out.size
            val i0 = from.toInt().coerceIn(0, peaks.size)
            val i1 = maxOf(to.toInt(), i0 + 1).coerceAtMost(peaks.size)
            var m = 0
            for (i in i0 until i1) {
                val p = peaks[i].toInt()
                if (p > m) m = p
            }
            out[c] = m / FULL_SCALE.toFloat()
        }
        return out
    }
}
