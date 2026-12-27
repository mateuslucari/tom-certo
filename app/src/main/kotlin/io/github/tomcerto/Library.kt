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
    val description: String = "",
    /** Só a música: o arquivo é um .m4a sem imagem. */
    val audioOnly: Boolean = false,
)

data class Playlist(val id: String, val name: String, val videoIds: List<String>)

data class LibraryData(
    val videos: List<SavedVideo> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    /** Letras e descrições escritas pelo usuário, por id de vídeo (salvo ou não). */
    val lyrics: Map<String, String> = emptyMap(),
    val descriptions: Map<String, String> = emptyMap(),
    /** Tom escolhido para cada arquivo de pasta do celular. */
    val tones: Map<String, Int> = emptyMap(),
    /** Pasta de músicas escolhida pelo usuário. */
    val folder: String? = null,
) {
    fun video(id: String) = videos.firstOrNull { it.id == id }
    fun videosOf(playlist: Playlist) = playlist.videoIds.mapNotNull(::video)
}

/** Vídeos salvos e playlists: arquivos em filesDir/videos e um índice JSON. Usar na thread principal. */
class Library(context: Context) {
    private val index = File(context.filesDir, "library.json")
    private val directory = File(context.filesDir, "videos")

    private val _data = MutableStateFlow(read())
    val data = _data.asStateFlow()

    fun file(id: String, audioOnly: Boolean) = File(directory, if (audioOnly) "$id.m4a" else "$id.mp4")

    /** Arquivo de um vídeo já salvo, de qualquer um dos dois formatos. */
    fun file(id: String) = file(id, File(directory, "$id.m4a").exists())

    fun setTone(id: String, semitones: Int) = update {
        it.copy(tones = if (semitones == 0) it.tones - id else it.tones + (id to semitones))
    }

    fun setFolder(uri: String) = update { it.copy(folder = uri) }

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

    /** Cria uma playlist, opcionalmente já com um vídeo, e devolve o id dela. */
    fun createPlaylist(name: String, videoId: String? = null): String {
        val id = UUID.randomUUID().toString()
        update { it.copy(playlists = it.playlists + Playlist(id, name, listOfNotNull(videoId))) }
        return id
    }

    /** Texto vazio apaga a letra. */
    fun setLyrics(id: String, text: String) = update { it.copy(lyrics = it.lyrics.with(id, text)) }

    fun setDescription(id: String, text: String) = update { it.copy(descriptions = it.descriptions.with(id, text)) }

    private fun Map<String, String>.with(key: String, text: String) =
        if (text.isBlank()) this - key else this + (key to text.trim())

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
                    .put("description", it.description).put("audioOnly", it.audioOnly)
            }))
            .put("playlists", JSONArray(data.playlists.map {
                JSONObject().put("id", it.id).put("name", it.name).put("videos", JSONArray(it.videoIds))
            }))
            .put("lyrics", JSONObject(data.lyrics))
            .put("descriptions", JSONObject(data.descriptions))
            .put("tones", JSONObject(data.tones))
            .put("folder", data.folder)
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
                        it.optString("description"), it.optBoolean("audioOnly"),
                    )
                }.filter { file(it.id).exists() },
                playlists = json.getJSONArray("playlists").objects().map {
                    val ids = it.getJSONArray("videos")
                    Playlist(it.getString("id"), it.getString("name"), List(ids.length()) { i -> ids.getString(i) })
                },
                lyrics = json.optJSONObject("lyrics").strings(),
                descriptions = json.optJSONObject("descriptions").strings(),
                tones = json.optJSONObject("tones").strings().mapValues { it.value.toIntOrNull() ?: 0 },
                folder = json.optString("folder").ifEmpty { null },
            )
        }.getOrElse {
            // Guarda o índice ilegível em vez de sobrescrevê-lo.
            index.renameTo(File(index.path + ".bad"))
            LibraryData()
        }
    }

    private fun JSONObject?.strings(): Map<String, String> =
        if (this == null) emptyMap() else keys().asSequence().associateWith { getString(it) }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
}
