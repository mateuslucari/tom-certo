package io.github.tomcerto

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val link: String = "",
    val loading: Boolean = false,
    val video: Video? = null,
    val semitones: Int = 0,
    val exportStep: String? = null,
    val exportProgress: Float = 0f,
    val message: String? = null,
)

@UnstableApi
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val pitch = PitchAudioProcessor()
    val player = createPlayer(application, pitch)
    private val exporter = Exporter(application)

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    private var loadJob: Job? = null
    private var exportJob: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                _state.update { it.copy(message = "Erro ao tocar: ${error.errorCodeName}") }
            }
        })
    }

    fun setLink(link: String) = _state.update { it.copy(link = link) }

    fun load(text: String = state.value.link) {
        if (state.value.exportStep != null) {
            _state.update { it.copy(message = "Aguarde o download terminar ou cancele.") }
            return
        }
        val link = findYoutubeLink(text)
        if (link == null) {
            _state.update { it.copy(message = "Cole um link do YouTube.") }
            return
        }
        loadJob?.cancel()
        player.stop()
        player.clearMediaItems()
        setSemitones(0)
        _state.update { it.copy(link = link, loading = true, video = null, message = null) }
        loadJob = viewModelScope.launch {
            try {
                val video = withContext(Dispatchers.IO) { Youtube.load(link) }
                player.play(video)
                _state.update { it.copy(loading = false, video = video) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(loading = false, message = "Não foi possível abrir: ${error.message}") }
            }
        }
    }

    fun setSemitones(value: Int) {
        val semitones = value.coerceIn(-12, 12)
        pitch.semitones = semitones
        _state.update { it.copy(semitones = semitones) }
    }

    fun download() {
        val video = state.value.video ?: return
        if (state.value.exportStep != null) return
        val semitones = state.value.semitones
        player.pause()
        _state.update { it.copy(exportStep = "Preparando", exportProgress = 0f, message = null) }
        exportJob = viewModelScope.launch {
            try {
                exporter.export(video, semitones) { step, progress ->
                    _state.update { it.copy(exportStep = step, exportProgress = progress) }
                }
                _state.update { it.copy(exportStep = null, message = "Salvo na galeria, em Movies/TomCerto.") }
            } catch (error: CancellationException) {
                _state.update { it.copy(exportStep = null, message = "Download cancelado.") }
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(exportStep = null, message = "Falha no download: ${error.message}") }
            }
        }
    }

    fun cancelDownload() {
        exportJob?.cancel()
    }

    override fun onCleared() {
        player.release()
    }
}
