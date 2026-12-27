package io.github.tomcerto

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Status { WAITING, RUNNING, DONE, FAILED }

data class DownloadTask(
    val id: Long,
    val videoId: String,
    val title: String,
    val thumbnail: String?,
    /** Verdadeiro grava na memória do celular; falso salva o original no app. */
    val toGallery: Boolean,
    val semitones: Int = 0,
    val audioOnly: Boolean = false,
    /** Arquivo de uma pasta do celular; nulo para vídeos do YouTube. */
    val source: String? = null,
    val playlistIds: Set<String> = emptySet(),
    val status: Status = Status.WAITING,
    val step: String = "Na fila",
    val progress: Float = 0f,
) {
    val active get() = status == Status.WAITING || status == Status.RUNNING
}

/** Fila de downloads: um de cada vez, para não provocar o bloqueio do YouTube. Usar na thread principal. */
@UnstableApi
class Downloads private constructor(private val context: Context) {
    private val playback = Playback.get(context)
    private val library = playback.library
    private val exporter = Exporter(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks = _tasks.asStateFlow()

    private var running: Pair<Long, Job>? = null
    private var lastId = 0L

    /** Salva no app e, se informado, coloca na playlist. Devolve o aviso para o usuário. */
    fun save(
        videoId: String,
        title: String,
        thumbnail: String?,
        audioOnly: Boolean = false,
        playlistId: String? = null,
    ): String {
        val playlists = setOfNotNull(playlistId)
        if (library.data.value.video(videoId) != null) {
            playlists.forEach { library.addToPlaylist(it, videoId) }
            return if (playlists.isEmpty()) "Esse vídeo já está salvo." else "Adicionado à playlist."
        }
        val queued = _tasks.value.firstOrNull { it.active && !it.toGallery && it.videoId == videoId }
        if (queued != null) {
            change(queued.id) { it.copy(playlistIds = it.playlistIds + playlists) }
            return if (playlists.isEmpty()) "Esse vídeo já está na fila." else "Entrará na playlist ao terminar."
        }
        add(
            DownloadTask(
                ++lastId, videoId, title, thumbnail, toGallery = false,
                audioOnly = audioOnly, playlistIds = playlists,
            ),
        )
        return "Adicionado à fila de downloads."
    }

    fun export(
        videoId: String,
        title: String,
        thumbnail: String?,
        semitones: Int,
        audioOnly: Boolean,
        source: String? = null,
    ): String {
        add(
            DownloadTask(
                ++lastId, videoId, title, thumbnail, toGallery = true,
                semitones = semitones, audioOnly = audioOnly, source = source,
            ),
        )
        return "Adicionado à fila de downloads."
    }

    /** Desmarca a playlist de um vídeo que ainda está baixando. */
    fun unqueuePlaylist(videoId: String, playlistId: String) = _tasks.value
        .filter { it.active && !it.toGallery && it.videoId == videoId }
        .forEach { task -> change(task.id) { it.copy(playlistIds = it.playlistIds - playlistId) } }

    /** Cancela ou tira da lista. */
    fun remove(id: Long) {
        _tasks.update { list -> list.filter { it.id != id } }
        running?.takeIf { it.first == id }?.second?.cancel()
    }

    fun removeVideo(videoId: String) = _tasks.value.filter { it.videoId == videoId && it.active }.forEach { remove(it.id) }

    fun retry(id: Long) {
        change(id) { it.copy(status = Status.WAITING, step = "Na fila", progress = 0f) }
        startService()
        next()
    }

    fun clearFinished() = _tasks.update { list -> list.filter { it.active } }

    private fun add(task: DownloadTask) {
        _tasks.update { it + task }
        startService()
        next()
    }

    private fun startService() {
        runCatching { context.startForegroundService(Intent(context, DownloadService::class.java)) }
    }

    private fun change(id: Long, edit: (DownloadTask) -> DownloadTask) =
        _tasks.update { list -> list.map { if (it.id == id) edit(it) else it } }

    private fun next() {
        if (running != null) return
        val task = _tasks.value.firstOrNull { it.status == Status.WAITING } ?: return
        change(task.id) { it.copy(status = Status.RUNNING, step = "Preparando") }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                run(task)
                change(task.id) { it.copy(status = Status.DONE, step = "Concluído", progress = 1f) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                change(task.id) { it.copy(status = Status.FAILED, step = "Falhou: ${error.message}") }
            } finally {
                running = null
                next()
            }
        }
        running = task.id to job
        job.start()
    }

    private suspend fun run(task: DownloadTask) {
        val progress = { step: String, value: Float ->
            change(task.id) { it.copy(step = step, progress = value) }
        }
        val saved = library.data.value.video(task.videoId)
        if (task.toGallery) {
            if (task.source != null) {
                val source = Uri.parse(task.source)
                exporter.exportFile(source, task.title, task.semitones, task.audioOnly, progress)
            } else if (saved != null) {
                val source = Uri.fromFile(library.file(task.videoId))
                val audioOnly = task.audioOnly || saved.audioOnly
                exporter.exportFile(source, task.title, task.semitones, audioOnly, progress)
            } else {
                exporter.export(Youtube.load(watchUrl(task.videoId)), task.semitones, task.audioOnly, progress)
            }
            return
        }
        if (saved == null) {
            val video = Youtube.load(watchUrl(task.videoId))
            val target = library.file(task.videoId, task.audioOnly)
            exporter.saveOriginal(video, target, task.audioOnly, progress)
            // Lido ao terminar: o tom pode ter mudado durante o download.
            val semitones = playback.now.value?.takeIf { it.id == task.videoId }?.semitones ?: 0
            library.add(
                SavedVideo(
                    task.videoId, video.title, video.uploader, video.thumbnail, semitones,
                    video.description, task.audioOnly,
                ),
            )
            playback.markSaved(task.videoId)
        }
        // As playlists podem ter sido escolhidas enquanto o download corria.
        _tasks.value.firstOrNull { it.id == task.id }?.playlistIds?.forEach {
            library.addToPlaylist(it, task.videoId)
        }
    }

    companion object {
        private var instance: Downloads? = null

        fun get(context: Context): Downloads =
            instance ?: Downloads(context.applicationContext).also { instance = it }
    }
}
