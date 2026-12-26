package io.github.tomcerto

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource

@UnstableApi
fun createPlayer(context: Context, pitch: PitchAudioProcessor): ExoPlayer {
    val renderers = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioOutputPlaybackParams: Boolean,
        ): AudioSink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(pitch))
            .build()
    }
    val attributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()
    return ExoPlayer.Builder(context, renderers)
        .setAudioAttributes(attributes, true)
        .setHandleAudioBecomingNoisy(true)
        .build()
}

@UnstableApi
fun ExoPlayer.play(video: Video) {
    val factory = ProgressiveMediaSource.Factory(ChunkedDataSource.Factory())
    fun source(url: String) = factory.createMediaSource(MediaItem.fromUri(url))
    val audioUrl = video.audioUrl
    setMediaSource(
        if (audioUrl == null) source(video.videoUrl)
        else MergingMediaSource(source(video.videoUrl), source(audioUrl)),
    )
    prepare()
    playWhenReady = true
}
