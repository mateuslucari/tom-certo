package io.github.tomcerto

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SavedVideo(
    val id: String,
    val title: String,
    val uploader: String,
    val thumbnail: String?,
    /** Último tom usado neste vídeo. */
    val semitones: Int,
)

data class Playlist(val id: String, val name: String, val videoIds: List<String>)

data class LibraryData(val videos: List<SavedVideo> = emptyList(), val playlists: List<Playlist> = emptyList()) {
    fun video(id: String) = videos.firstOrNull { it.id == id }
    fun videosOf(playlist: Playlist) = playlist.videoIds.mapNotNull(::video)
}

/** Vídeos salvos e playlists: arquivos em filesDir/videos e um índice JSON. Usar na thread principal. */
class Library(context: Context) {
    private val index = File(context.filesDir, "library.json")
    private val directory = File(context.filesDir, "videos")

    private val _data = MutableStateFlow(read())
    val data = _data.asStateFlow()

    fun file(id: String) = File(directory, "$id.mp4")

    fun add(video: SavedVideo) = update { it.copy(videos = listOf(video) + it.videos.filter { v -> v.id != video.id }) }

    fun delete(id: String) {
        update { data ->
            data.copy(
                videos = data.videos.filter { it.id != id },
                playlists = data.playlists.map { it.copy(videoIds = it.videoIds - id) },
            )
        }
        file(id).delete()
    }

    fun setSemitones(id: String, semitones: Int) = update { data ->
        data.copy(videos = data.videos.map { if (it.id == id) it.copy(semitones = semitones) else it })
    }

    /** Cria uma playlist, opcionalmente já com um vídeo. */
    fun createPlaylist(name: String, videoId: String? = null) = update {
        it.copy(playlists = it.playlists + Playlist(UUID.randomUUID().toString(), name, listOfNotNull(videoId)))
    }

    fun deletePlaylist(id: String) = update { data -> data.copy(playlists = data.playlists.filter { it.id != id }) }

    fun addToPlaylist(playlistId: String, videoId: String) = edit(playlistId) { ids ->
        if (videoId in ids) ids else ids + videoId
    }

    fun removeFromPlaylist(playlistId: String, videoId: String) = edit(playlistId) { it - videoId }

    /** Move o vídeo uma posição para cima na playlist. */
    fun moveUp(playlistId: String, videoId: String) = edit(playlistId) { ids ->
        val index = ids.indexOf(videoId)
        if (index <= 0) ids else ids.toMutableList().apply { add(index - 1, removeAt(index)) }
    }

    private fun edit(playlistId: String, change: (List<String>) -> List<String>) = update { data ->
        data.copy(playlists = data.playlists.map { if (it.id == playlistId) it.copy(videoIds = change(it.videoIds)) else it })
    }

    private fun update(change: (LibraryData) -> LibraryData) {
        val next = change(_data.value)
        write(next)
        _data.value = next
    }

    private fun write(data: LibraryData) {
        val json = JSONObject()
            .put("videos", JSONArray(data.videos.map {
                JSONObject().put("id", it.id).put("title", it.title).put("uploader", it.uploader)
                    .put("thumbnail", it.thumbnail).put("semitones", it.semitones)
            }))
            .put("playlists", JSONArray(data.playlists.map {
                JSONObject().put("id", it.id).put("name", it.name).put("videos", JSONArray(it.videoIds))
            }))
        // Grava em um temporário para não corromper o índice se o app for encerrado no meio.
        val temporary = File(index.path + ".tmp")
        temporary.writeText(json.toString())
        temporary.renameTo(index)
    }

    private fun read(): LibraryData {
        if (!index.exists()) return LibraryData()
        return runCatching {
            val json = JSONObject(index.readText())
            LibraryData(
                videos = json.getJSONArray("videos").objects().map {
                    SavedVideo(
                        it.getString("id"), it.getString("title"), it.optString("uploader"),
                        it.optString("thumbnail").ifEmpty { null }, it.optInt("semitones"),
                    )
                }.filter { file(it.id).exists() },
                playlists = json.getJSONArray("playlists").objects().map {
                    val ids = it.getJSONArray("videos")
                    Playlist(it.getString("id"), it.getString("name"), List(ids.length()) { i -> ids.getString(i) })
                },
            )
        }.getOrElse {
            // Guarda o índice ilegível em vez de sobrescrevê-lo.
            index.renameTo(File(index.path + ".bad"))
            LibraryData()
        }
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
}
