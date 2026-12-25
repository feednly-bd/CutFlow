package com.example.media

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import com.example.model.CanvasSpec
import com.example.model.ExportCombination
import com.example.model.ExportFps
import com.example.model.ExportResolution
import com.example.model.supportedExportCombinations

/**
 * What THIS device's H.264 encoder can really encode.
 *
 * This no longer decides which options are shown: every resolution (720p, 1080p, 2K,
 * AI UHD 4K) and every frame rate (24, 25, 30, 50, 60 fps) is always offered, whatever
 * the edited video is and whatever the device supports, and a pick beyond the
 * hardware encoder is exported exactly as picked by forcing the software encoder
 * (see VideoExportEngine). Device capability only sets the initial selection (there
 * is no Auto option) and the engine's last-resort step-down order. For that, an
 * encoder must accept the exact frame size at the exact frame rate — size, frame
 * rate, alignment and a usable bitrate range are all checked, per combination, and
 * hardware encoders decide: a software encoder that merely claims 4K60 would take
 * minutes per minute of video, so the initial selection stays within hardware.
 *
 * The supported list is never empty: if the strict hardware check finds nothing (an
 * unusual device), the check is relaxed to every encoder without the bitrate floor,
 * and if even that finds nothing, 720p at 24/30 fps is used for Auto anyway.
 */
object ExportCapability {

    private class Encoder(
        val hardware: Boolean,
        val capabilities: MediaCodecInfo.VideoCapabilities
    )

    @Volatile
    private var cachedEncoders: List<Encoder>? = null

    private fun encoders(): List<Encoder> {
        cachedEncoders?.let { return it }
        val found = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info ->
                    info.isEncoder && info.supportedTypes.any {
                        it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true)
                    }
                }
                .mapNotNull { info ->
                    val capabilities = runCatching {
                        info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)?.videoCapabilities
                    }.getOrNull() ?: return@mapNotNull null
                    Encoder(hardware = isHardware(info), capabilities = capabilities)
                }
        }.getOrDefault(emptyList())
        cachedEncoders = found
        return found
    }

    private fun isHardware(info: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { info.isHardwareAccelerated }.getOrDefault(false)
        } else {
            val name = info.name.lowercase()
            !name.startsWith("omx.google.") && !name.startsWith("c2.android.")
        }

    /**
     * Encoders that accept [width] x [height] at [fps]. By default only hardware encoders
     * with a usable bitrate range count; the relaxed form (every encoder, no bitrate floor)
     * is only for the never-empty fallback in [supportedCombinations].
     */
    private fun supportingEncoders(
        width: Int, height: Int, fps: Int,
        hardwareOnly: Boolean = true, requireUsableBitrate: Boolean = true
    ): List<Encoder> =
        encoders().filter { encoder ->
            if (hardwareOnly && !encoder.hardware) return@filter false
            val caps = encoder.capabilities
            runCatching {
                // Some encoders code frames at a size aligned up to their block alignment
                // (1080 coded as 1088) while the displayed frame stays exactly 1080, so
                // support is asked for the aligned coded size — asking for the display size
                // would wrongly hide 1080p on those devices.
                val codedWidth = alignUp(width, caps.widthAlignment)
                val codedHeight = alignUp(height, caps.heightAlignment)
                codedWidth in caps.supportedWidths && codedHeight in caps.supportedHeights &&
                    caps.isSizeSupported(codedWidth, codedHeight) &&
                    caps.areSizeAndRateSupported(codedWidth, codedHeight, fps.toDouble()) &&
                    // The encoder must also accept a bitrate that can carry this picture;
                    // a size/rate it only takes at a starved bitrate is not real support.
                    (!requireUsableBitrate ||
                        caps.bitrateRange.upper >= minimumBitrate(width, height, fps))
            }.getOrDefault(false)
        }

    private fun alignUp(value: Int, alignment: Int): Int {
        val a = alignment.coerceAtLeast(1)
        return ((value + a - 1) / a) * a
    }

    /** True when this device can encode exactly [width] x [height] at [fps] fps. */
    fun encoderSupports(width: Int, height: Int, fps: Int): Boolean =
        supportingEncoders(
            width, height, fps, hardwareOnly = encoders().any { it.hardware }
        ).isNotEmpty()

    /**
     * Every (resolution, frame rate) combination this device's encoder really supports
     * for this canvas — for the automatic default and step-down order only, never to
     * hide an option. Never empty (see the class note).
     */
    fun supportedCombinations(canvas: CanvasSpec): List<ExportCombination> {
        val hardware = encoders().any { it.hardware }
        val strict = supportedExportCombinations(canvas) { width, height, fps ->
            supportingEncoders(width, height, fps, hardwareOnly = hardware).isNotEmpty()
        }
        if (strict.isNotEmpty()) return strict
        val relaxed = supportedExportCombinations(canvas) { width, height, fps ->
            supportingEncoders(
                width, height, fps, hardwareOnly = false, requireUsableBitrate = false
            ).isNotEmpty()
        }
        if (relaxed.isNotEmpty()) return relaxed
        // Last resort: 720p is used for the initial selection anyway, so it always
        // has a real combination even on a device that reported nothing.
        val size = canvas.exportSize(ExportResolution.HD_720P.targetShortSide)
        return listOf(ExportFps.FPS_24, ExportFps.FPS_30).map { fps ->
            ExportCombination(ExportResolution.HD_720P, fps, size.width, size.height)
        }
    }

    /**
     * The bitrate to request for [width] x [height] at [fps]: about 0.10 bits per pixel
     * (1080p30 ≈ 6.2 Mbps, 4K30 ≈ 24.9 Mbps, 4K60 ≈ 49.8 Mbps), clamped into the range the
     * supporting encoders actually accept so the request itself can never be refused.
     */
    fun bitrateFor(width: Int, height: Int, fps: Int, scale: Float = 1f): Int {
        val desired = ((width.toLong() * height * fps / 10L) * scale)
            .toLong().coerceIn(500_000L, 50_000_000L).toInt()
        val ranges = supportingEncoders(
            width, height, fps, hardwareOnly = false, requireUsableBitrate = false
        ).map { it.capabilities.bitrateRange }
        if (ranges.isEmpty()) return desired
        val highestAccepted = ranges.maxOf { it.upper }
        val lowestAccepted = ranges.minOf { it.lower }
        // Clamped AFTER scaling, so a fallback attempt's lower bitrate can never fall
        // outside the range the encoder accepts and be refused for that reason alone.
        return desired.coerceIn(lowestAccepted.coerceAtLeast(1), highestAccepted.coerceAtLeast(1))
    }

    /**
     * Selector that returns ONLY this device's software encoders for a mime type.
     * Media3's encoder fallback does not guarantee the software encoder at the
     * requested size (it may fall back to a smaller supported size, which is why a
     * beyond-capability pick used to fail / step down); forcing the software
     * encoder is what exports 2K / 4K / 60 fps exactly as selected on a device
     * whose hardware encoder stops below that. Slower, but the quality is kept.
     */
    fun softwareEncoderSelector(): androidx.media3.transformer.EncoderSelector =
        androidx.media3.transformer.EncoderSelector { mimeType ->
            val software = runCatching {
                MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
                    info.isEncoder && !isHardware(info) &&
                        info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
                }
            }.getOrDefault(emptyList())
            com.google.common.collect.ImmutableList.copyOf(software)
        }

    /** Lowest bitrate that can still carry this picture recognisably (≈0.025 bits per pixel). */
    private fun minimumBitrate(width: Int, height: Int, fps: Int): Int =
        (width.toLong() * height * fps / 40L).toInt().coerceAtLeast(500_000)
}
