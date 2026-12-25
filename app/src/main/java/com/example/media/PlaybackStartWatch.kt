package com.example.media

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener

/**
 * Tells when a preview player is REALLY rolling.
 *
 * ExoPlayer reports `isPlaying` as soon as its decoders are ready, but the sound only leaves the speaker a moment
 * later, when the AudioTrack has started. Waiting for `isPlaying` let the playhead run for a few milliseconds before
 * the first sound came out. This watch waits for the audio output itself (`onAudioPositionAdvancing`). A player
 * without any audio track only has to be playing.
 */
@UnstableApi
class PlaybackStartWatch(private val player: ExoPlayer) : AnalyticsListener {

    @Volatile
    private var audioOut = false

    init {
        player.addAnalyticsListener(this)
    }

    override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
        audioOut = true
    }

    override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) {
        if (!isPlaying) audioOut = false
    }

    /** True when there is nothing to wait for (stopped / ended), or when the player runs and its sound is out. */
    fun isRollingOrDone(): Boolean {
        val state = player.playbackState
        if (state == Player.STATE_IDLE || state == Player.STATE_ENDED) return true
        if (!player.playWhenReady || !player.isPlaying) return false
        return audioOut || !hasAudio()
    }

    /** Only a SELECTED audio track is waited for: an audio track the device cannot decode never produces sound. */
    private fun hasAudio(): Boolean =
        player.currentTracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
}
