package io.github.tomcerto

import android.app.Application
import android.net.Uri
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

private const val MAX_RENEWALS = 3

data class UiState(
    val tab: Int = 0,
    val playerOpen: Boolean = false,
    val fullscreen: Boolean = false,
    val playlistId: String? = null,
    val query: String = "",
    val searching: Boolean = false,
    /** Verdadeiro quando a tela inicial mostra resultados em vez de sugestões. */
    val searched: Boolean = false,
    val results: List<SearchResult> = emptyList(),
    val nextPage: Page? = null,
    val loadingMore: Boolean = false,
    /** Muda a cada busca nova, para a lista voltar ao topo. */
    val searchId: Int = 0,
    /** Texto exibido enquanto um vídeo está sendo aberto. */
    val opening: String? = null,
    /** Vídeo da internet que está no player. */
    val online: Video? = null,
    val message: String? = null,
)

@UnstableApi
class MainViewModel(application: Application) : AndroidViewModel(application) {
    val playback = Playback.get(application)
    val library = playback.library
    val downloads = Downloads.get(application)
    val history = History(application)

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    private var searchJob: Job? = null
    private var moreJob: Job? = null
    private var searchedQuery = ""
    private var openJob: Job? = null

    /** Vídeos já tocados nesta sequência, para não repetir. */
    private var played = mutableSetOf<String>()

    /** Quantas vezes o endereço do vídeo atual já foi renovado. */
    private var renewals = 0

    init {
        viewModelScope.launch { playback.ended.collect { playNext() } }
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
                history.add(fresh)
                _state.update { it.copy(opening = null, online = fresh) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(opening = null, message = "Não foi possível renovar: ${error.message}") }
            }
        }
    }

    /** Terminou um vídeo da internet: segue para um recomendado ainda não tocado. */
    private fun playNext() {
        val current = state.value.online ?: return
        if (playback.now.value?.id != current.id) return
        val options = current.related.filter { it.videoId !in played }
        val next = if (playback.mode.value == PlayMode.SHUFFLE) options.randomOrNull() else options.firstOrNull()
        if (next == null) return
        played += next.videoId
        renewals = 0
        openJob?.cancel()
        openJob = viewModelScope.launch {
            // Com a tela apagada, segura o processador enquanto o próximo é buscado.
            val lock = getApplication<Application>().getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tomcerto:next")
            lock.acquire(60_000L)
            try {
                _state.update { it.copy(opening = "A seguir: ${next.title}") }
                val video = Youtube.load(next.url)
                playback.playOnline(video)
                history.add(video)
                _state.update { it.copy(opening = null, online = video) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(opening = null, message = "Não foi possível abrir o próximo: ${error.message}") }
            } finally {
                if (lock.isHeld) lock.release()
            }
        }
    }

    fun selectTab(tab: Int) = _state.update { it.copy(tab = tab, playlistId = null) }
    fun openPlaylist(id: String?) = _state.update { it.copy(playlistId = id) }
    fun showPlayer(show: Boolean) = _state.update { it.copy(playerOpen = show, fullscreen = false) }
    fun setFullscreen(on: Boolean) = _state.update { it.copy(fullscreen = on) }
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
        moreJob?.cancel()
        searchedQuery = query
        history.addSearch(query)
        _state.update {
            it.copy(
                searching = true, searched = true, results = emptyList(), nextPage = null, loadingMore = false,
                searchId = it.searchId + 1, message = null,
            )
        }
        searchJob = viewModelScope.launch {
            try {
                val page = Youtube.search(query)
                _state.update {
                    it.copy(
                        searching = false,
                        results = page.results.distinctBy(SearchResult::url),
                        nextPage = page.next,
                        message = if (page.results.isEmpty()) "Nenhum vídeo encontrado." else null,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(searching = false, message = "Falha na busca: ${error.message}") }
            }
        }
    }

    /** Busca a próxima página, chamada quando a lista chega perto do fim. */
    fun loadMore() {
        val next = state.value.nextPage ?: return
        if (state.value.loadingMore || state.value.searching) return
        _state.update { it.copy(loadingMore = true) }
        moreJob = viewModelScope.launch {
            try {
                val page = Youtube.search(searchedQuery, next)
                _state.update {
                    it.copy(
                        loadingMore = false,
                        results = (it.results + page.results).distinctBy(SearchResult::url),
                        nextPage = page.next,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(loadingMore = false, message = "Falha ao carregar mais: ${error.message}") }
            }
        }
    }

    fun search(query: String) {
        setQuery(query)
        search()
    }

    /** Volta para as sugestões. */
    fun clearSearch() {
        searchJob?.cancel()
        moreJob?.cancel()
        _state.update {
            it.copy(query = "", searched = false, searching = false, results = emptyList(), nextPage = null, loadingMore = false)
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
        _state.update { it.copy(playerOpen = true, fullscreen = false, online = null, opening = "Abrindo…", message = null) }
        openJob = viewModelScope.launch {
            try {
                val video = Youtube.load(link) { attempt ->
                    if (attempt > 1) _state.update { it.copy(opening = "Abrindo… tentativa $attempt") }
                }
                playback.playOnline(video)
                history.add(video)
                played = mutableSetOf(video.id)
                _state.update { it.copy(opening = null, online = video) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update {
                    it.copy(opening = null, playerOpen = false, fullscreen = false, message = "Não foi possível abrir: ${error.message}")
                }
            }
        }
    }

    fun playSaved(videos: List<SavedVideo>, index: Int) = playTracks(videos.map(::track), index)

    fun playTracks(tracks: List<Track>, index: Int) {
        if (tracks.isEmpty()) return
        openJob?.cancel()
        playback.playQueue(tracks, index)
        _state.update { it.copy(playerOpen = true, online = null, opening = null, message = null) }
    }

    /** Toca a lista inteira, em ordem ou sorteada. */
    fun playAll(tracks: List<Track>, shuffle: Boolean) {
        if (tracks.isEmpty()) return
        val mode = playback.mode.value
        if (shuffle) {
            playback.setMode(PlayMode.SHUFFLE)
        } else if (mode == PlayMode.SHUFFLE || mode == PlayMode.REPEAT_ONE) {
            playback.setMode(PlayMode.SEQUENCE)
        }
        playTracks(tracks, if (shuffle) tracks.indices.random() else 0)
    }

    fun track(video: SavedVideo) = Track(
        video.id, video.title, video.uploader, video.thumbnail,
        Uri.fromFile(library.file(video.id)), video.audioOnly,
    )

    fun closePlayer() {
        openJob?.cancel()
        playback.stop()
        _state.update { it.copy(playerOpen = false, fullscreen = false, online = null, opening = null) }
    }

    fun save(videoId: String, title: String, thumbnail: String?, audioOnly: Boolean = false, playlistId: String? = null) =
        notify(downloads.save(videoId, title, thumbnail, audioOnly, playlistId))

    fun export(
        videoId: String,
        title: String,
        thumbnail: String?,
        semitones: Int,
        audioOnly: Boolean,
        source: String? = null,
    ) = notify(downloads.export(videoId, title, thumbnail, semitones, audioOnly, source))

    fun delete(id: String) {
        downloads.removeVideo(id)
        if (playback.now.value?.saved == true) closePlayer()
        library.delete(id)
    }

    private fun notify(message: String) = _state.update { it.copy(message = message) }
}
