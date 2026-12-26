package io.github.tomcerto

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val MAX_RENEWALS = 3

data class Transfer(val title: String, val step: String = "Preparando", val progress: Float = 0f)

data class UiState(
    val tab: Int = 0,
    val playerOpen: Boolean = false,
    val playlistId: String? = null,
    val query: String = "",
    val searching: Boolean = false,
    val results: List<SearchResult> = emptyList(),
    /** Texto exibido enquanto um vídeo está sendo aberto. */
    val opening: String? = null,
    /** Vídeo da internet que está no player. */
    val online: Video? = null,
    val transfer: Transfer? = null,
    val message: String? = null,
)

@UnstableApi
class MainViewModel(application: Application) : AndroidViewModel(application) {
    val playback = Playback.get(application)
    private val library = playback.library
    private val exporter = Exporter(application)

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    private var searchJob: Job? = null
    private var openJob: Job? = null
    private var transferJob: Job? = null

    /** Quantas vezes o endereço do vídeo atual já foi renovado. */
    private var renewals = 0

    init {
        viewModelScope.launch {
            playback.error.collect { failure -> if (failure?.refused == true) renew(failure.positionMs) }
        }
    }

    /** O YouTube recusou o endereço: busca outro e continua de onde parou. */
    private fun renew(positionMs: Long) {
        val video = state.value.online ?: return
        if (playback.now.value?.id != video.id || renewals >= MAX_RENEWALS) return
        renewals++
        openJob?.cancel()
        openJob = viewModelScope.launch {
            _state.update { it.copy(opening = "Renovando o endereço do vídeo… ($renewals de $MAX_RENEWALS)") }
            try {
                val fresh = Youtube.load("https://www.youtube.com/watch?v=${video.id}")
                playback.playOnline(fresh, positionMs)
                _state.update { it.copy(opening = null, online = fresh) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(opening = null, message = "Não foi possível renovar: ${error.message}") }
            }
        }
    }

    fun selectTab(tab: Int) = _state.update { it.copy(tab = tab, playlistId = null) }
    fun openPlaylist(id: String?) = _state.update { it.copy(playlistId = id) }
    fun showPlayer(show: Boolean) = _state.update { it.copy(playerOpen = show) }
    fun setQuery(query: String) = _state.update { it.copy(query = query) }
    fun clearMessage() = _state.update { it.copy(message = null) }

    /** Busca por texto; se for um link, abre o vídeo direto. */
    fun search() {
        val query = state.value.query.trim()
        if (query.isEmpty()) return
        findYoutubeLink(query)?.let {
            open(it)
            return
        }
        searchJob?.cancel()
        _state.update { it.copy(searching = true, results = emptyList(), message = null) }
        searchJob = viewModelScope.launch {
            try {
                val results = Youtube.search(query)
                _state.update {
                    it.copy(
                        searching = false,
                        results = results,
                        message = if (results.isEmpty()) "Nenhum vídeo encontrado." else null,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(searching = false, message = "Falha na busca: ${error.message}") }
            }
        }
    }

    fun openShared(text: String) {
        val link = findYoutubeLink(text) ?: return
        _state.update { it.copy(tab = 0, query = link) }
        open(link)
    }

    fun open(link: String) {
        openJob?.cancel()
        renewals = 0
        playback.stop()
        _state.update { it.copy(playerOpen = true, online = null, opening = "Abrindo…", message = null) }
        openJob = viewModelScope.launch {
            try {
                val video = Youtube.load(link) { attempt ->
                    if (attempt > 1) _state.update { it.copy(opening = "Abrindo… tentativa $attempt") }
                }
                playback.playOnline(video)
                _state.update { it.copy(opening = null, online = video) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update {
                    it.copy(opening = null, playerOpen = false, message = "Não foi possível abrir: ${error.message}")
                }
            }
        }
    }

    fun playSaved(videos: List<SavedVideo>, index: Int) {
        openJob?.cancel()
        playback.playSaved(videos, index)
        _state.update { it.copy(playerOpen = true, online = null, opening = null, message = null) }
    }

    fun closePlayer() {
        openJob?.cancel()
        playback.stop()
        _state.update { it.copy(playerOpen = false, online = null, opening = null) }
    }

    fun saveOriginal(video: Video) {
        if (library.data.value.video(video.id) != null) return
        transfer(video.title, "Salvo na aba Salvos.") { progress ->
            exporter.saveOriginal(video, library.file(video.id), progress)
            // Lido ao terminar: o tom pode ter mudado durante o download.
            val semitones = playback.now.value?.takeIf { it.id == video.id }?.semitones ?: 0
            library.add(SavedVideo(video.id, video.title, video.uploader, video.thumbnail, semitones))
            playback.markSaved(video.id)
        }
    }

    /** Grava na galeria o vídeo que está no player, no tom atual. */
    fun exportCurrent() {
        val now = playback.now.value ?: return
        val online = state.value.online
        transfer(now.title, "Salvo na galeria, em Movies/TomCerto.") { progress ->
            when {
                now.saved -> exporter.exportFile(library.file(now.id), now.title, now.semitones, progress)
                online != null && online.id == now.id -> exporter.export(online, now.semitones, progress)
                else -> error("Abra o vídeo novamente.")
            }
        }
    }

    fun delete(id: String) {
        if (state.value.transfer != null) {
            _state.update { it.copy(message = "Aguarde o download terminar.") }
            return
        }
        if (playback.now.value?.saved == true) closePlayer()
        library.delete(id)
    }

    fun cancelTransfer() {
        transferJob?.cancel()
    }

    private fun transfer(title: String, done: String, block: suspend ((String, Float) -> Unit) -> Unit) {
        if (state.value.transfer != null) {
            _state.update { it.copy(message = "Já há um download em andamento.") }
            return
        }
        _state.update { it.copy(transfer = Transfer(title), message = null) }
        transferJob = viewModelScope.launch {
            try {
                block { step, progress ->
                    _state.update { it.copy(transfer = Transfer(title, step, progress)) }
                }
                _state.update { it.copy(transfer = null, message = done) }
            } catch (error: CancellationException) {
                _state.update { it.copy(transfer = null, message = "Download cancelado.") }
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(transfer = null, message = "Falha no download: ${error.message}") }
            }
        }
    }
}
