package io.github.tomcerto

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** O que está carregado no player. [saved] é falso para vídeos tocando direto da internet. */
data class NowPlaying(
    val id: String,
    val title: String,
    val uploader: String,
    val thumbnail: String?,
    val saved: Boolean,
    val semitones: Int,
    val audioOnly: Boolean = false,
    /** Arquivo de uma pasta do celular. */
    val device: Boolean = false,
)

/** Um item da fila: vídeo salvo ou arquivo do celular. */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val thumbnail: String?,
    val uri: Uri,
    val audioOnly: Boolean,
)

enum class PlayMode(val label: String) {
    SEQUENCE("Sequência"),
    SHUFFLE("Aleatório"),
    REPEAT_ONE("Repetir esta"),
    REPEAT_ALL("Repetir lista"),
}

/** Falha de reprodução. [refused] indica que o servidor recusou o endereço do vídeo. */
data class PlaybackFailure(val message: String, val refused: Boolean, val positionMs: Long)

/**
 * Player único do app, compartilhado entre a tela e o serviço em segundo plano.
 * Usar somente na thread principal.
 */
@UnstableApi
class Playback private constructor(private val context: Context) {
    val library = Library(context)
    private val pitch = PitchAudioProcessor()
    val player: ExoPlayer = createPlayer()

    private val _now = MutableStateFlow<NowPlaying?>(null)
    val now = _now.asStateFlow()

    private val preferences = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
    private val _mode = MutableStateFlow(
        PlayMode.entries.firstOrNull { it.name == preferences.getString("mode", null) } ?: PlayMode.SEQUENCE,
    )
    val mode = _mode.asStateFlow()

    private val _ended = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Um vídeo da internet terminou e o modo pede o próximo. */
    val ended = _ended.asSharedFlow()

    private val _queue = MutableStateFlow<List<Track>>(emptyList())

    /** Itens da fila atual; vazio ao tocar direto da internet. */
    val queue = _queue.asStateFlow()

    private val _error = MutableStateFlow<PlaybackFailure?>(null)
    val error = _error.asStateFlow()

    init {
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (mediaItem == null) return
                val saved = library.data.value.video(mediaItem.mediaId)
                val track = _queue.value.firstOrNull { it.id == mediaItem.mediaId }
                val semitones = saved?.semitones ?: library.data.value.tones[mediaItem.mediaId] ?: 0
                val changed = semitones != pitch.semitones
                pitch.semitones = semitones
                val info = mediaItem.mediaMetadata
                _now.value = NowPlaying(
                    mediaItem.mediaId, info.title?.toString().orEmpty(), info.artist?.toString().orEmpty(),
                    info.artworkUri?.toString(), saved != null, semitones,
                    track?.audioOnly == true, mediaItem.mediaId.startsWith("content:"),
                )
                // O início da próxima faixa já pode ter sido processado no tom anterior: reprocessa.
                val skipped = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
                if (changed && skipped) player.seekTo(player.currentPosition)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val advance = _mode.value == PlayMode.SEQUENCE || _mode.value == PlayMode.SHUFFLE
                if (playbackState == Player.STATE_ENDED && advance && _queue.value.isEmpty()) _ended.tryEmit(Unit)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Garante a notificação e a reprodução em segundo plano.
                if (playWhenReady) {
                    runCatching { context.startService(Intent(context, PlaybackService::class.java)) }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val status = generateSequence(error.cause) { it.cause }
                    .filterIsInstance<HttpStatusException>()
                    .firstOrNull()
                val detail = status?.let { " (HTTP ${it.code})" }.orEmpty()
                _error.value = PlaybackFailure(
                    "Erro ao tocar: ${error.errorCodeName}$detail", status != null, player.currentPosition,
                )
            }
        })
    }

    /** Toca direto da internet, sem salvar. */
    fun playOnline(video: Video, positionMs: Long = 0L) {
        // Ao trocar de endereço o tom escolhido é mantido.
        val previous = _now.value?.takeIf { it.id == video.id }?.semitones
        val item = MediaItem.Builder()
            .setMediaId(video.id)
            .setUri(video.videoUrl)
            .setMediaMetadata(metadata(video.title, video.uploader, video.thumbnail))
            .build()
        val factory = ProgressiveMediaSource.Factory(ChunkedDataSource.Factory())
        val picture = factory.createMediaSource(item)
        val source = video.audioUrl?.let {
            MergingMediaSource(picture, factory.createMediaSource(MediaItem.fromUri(it)))
        } ?: picture
        start { player.setMediaSource(source, positionMs) }
        previous?.let(::setSemitones)
    }

    /** Toca uma fila de vídeos salvos ou arquivos do celular, avançando automaticamente. */
    fun playQueue(tracks: List<Track>, index: Int) {
        if (tracks.isEmpty()) return
        val items = tracks.map {
            MediaItem.Builder()
                .setMediaId(it.id)
                .setUri(it.uri)
                .setMediaMetadata(metadata(it.title, it.artist, it.thumbnail))
                .build()
        }
        start {
            // Antes dos itens: o aviso de troca de faixa consulta a fila.
            _queue.value = tracks
            player.setMediaItems(items, index, 0L)
        }
    }

    fun setMode(mode: PlayMode) {
        _mode.value = mode
        preferences.edit().putString("mode", mode.name).apply()
        applyMode()
    }

    private fun applyMode() {
        val queued = _queue.value.isNotEmpty()
        val mode = _mode.value
        player.repeatMode = when {
            mode == PlayMode.REPEAT_ONE -> Player.REPEAT_MODE_ONE
            mode == PlayMode.REPEAT_ALL -> if (queued) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        val shuffle = queued && mode == PlayMode.SHUFFLE
        if (shuffle && player.mediaItemCount > 0) {
            // A faixa atual abre a ordem sorteada, para que todas as outras ainda toquem.
            val current = player.currentMediaItemIndex
            val others = (0 until player.mediaItemCount).filter { it != current }.shuffled()
            player.setShuffleOrder(DefaultShuffleOrder((listOf(current) + others).toIntArray(), System.nanoTime()))
        }
        player.shuffleModeEnabled = shuffle
    }

    fun setSemitones(value: Int) {
        val current = _now.value ?: return
        val semitones = value.coerceIn(-12, 12)
        pitch.semitones = semitones
        if (current.saved) library.setSemitones(current.id, semitones)
        if (current.device) library.setTone(current.id, semitones)
        _now.value = current.copy(semitones = semitones)
    }

    /** Chamado depois que o vídeo tocando online foi salvo na biblioteca. */
    fun markSaved(id: String) {
        val current = _now.value ?: return
        if (current.id == id) _now.value = current.copy(saved = true)
    }

    /** Pula para outro vídeo da fila. */
    fun playAt(index: Int) {
        player.seekToDefaultPosition(index)
        player.play()
    }

    fun stop() {
        player.stop()
        player.clearMediaItems()
        _now.value = null
        _queue.value = emptyList()
        _error.value = null
    }

    private fun start(load: () -> Unit) {
        stop()
        load()
        applyMode()
        player.prepare()
        player.play()
    }

    private fun metadata(title: String, artist: String, thumbnail: String?) = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setArtworkUri(thumbnail?.let(Uri::parse))
        .build()

    private fun createPlayer(): ExoPlayer {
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
            // Mantém CPU e rede acordadas com a tela apagada.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    companion object {
        private var instance: Playback? = null

        fun get(context: Context): Playback =
            instance ?: Playback(context.applicationContext).also { instance = it }
    }
}
