package io.github.tomcerto

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

private const val MAX_WATCHED = 30
private const val MAX_RELATED = 20
private const val MAX_SEARCHES = 10

data class Watched(val video: SearchResult, val description: String, val related: List<SearchResult>)

data class HistoryData(val watched: List<Watched> = emptyList(), val searches: List<String> = emptyList()) {
    fun watched(id: String) = watched.firstOrNull { it.video.videoId == id }

    /** Mistura os recomendados dos últimos vídeos assistidos. Não faz nenhuma consulta à internet. */
    fun suggestions(seed: Int): List<SearchResult> {
        val seen = watched.map { it.video.videoId }.toSet()
        val lists = watched.take(8).mapIndexed { index, entry ->
            entry.related.filter { it.videoId !in seen }.shuffled(Random(seed * 31 + index))
        }
        val longest = lists.maxOfOrNull { it.size } ?: 0
        return (0 until longest).flatMap { row -> lists.mapNotNull { it.getOrNull(row) } }
            .distinctBy { it.videoId }
            .take(60)
    }
}

/** Histórico guardado somente no aparelho. Usar na thread principal. */
class History(context: Context) {
    private val file = File(context.filesDir, "history.json")

    private val _data = MutableStateFlow(read())
    val data = _data.asStateFlow()

    fun add(video: Video) {
        val result = SearchResult(watchUrl(video.id), video.title, video.uploader, video.seconds, video.thumbnail)
        val entry = Watched(result, video.description, video.related.take(MAX_RELATED))
        val others = _data.value.watched.filter { it.video.videoId != video.id }
        save(_data.value.copy(watched = (listOf(entry) + others).take(MAX_WATCHED)))
    }

    fun addSearch(query: String) {
        val others = _data.value.searches.filter { !it.equals(query, ignoreCase = true) }
        save(_data.value.copy(searches = (listOf(query) + others).take(MAX_SEARCHES)))
    }

    fun clear() = save(HistoryData())

    private fun save(data: HistoryData) {
        _data.value = data
        val json = JSONObject()
            .put("searches", JSONArray(data.searches))
            .put("watched", JSONArray(data.watched.map { entry ->
                entry.video.toJson()
                    .put("description", entry.description)
                    .put("related", JSONArray(entry.related.map { it.toJson() }))
            }))
        runCatching {
            val temporary = File(file.path + ".tmp")
            temporary.writeText(json.toString())
            temporary.renameTo(file)
        }
    }

    private fun read(): HistoryData = runCatching {
        val json = JSONObject(file.readText())
        val searches = json.getJSONArray("searches")
        HistoryData(
            watched = json.getJSONArray("watched").objects().map { entry ->
                Watched(
                    entry.toResult(),
                    entry.optString("description"),
                    entry.getJSONArray("related").objects().map { it.toResult() },
                )
            },
            searches = List(searches.length()) { searches.getString(it) },
        )
    }.getOrDefault(HistoryData())

    private fun SearchResult.toJson() = JSONObject()
        .put("url", url).put("title", title).put("uploader", uploader)
        .put("seconds", seconds).put("thumbnail", thumbnail)

    private fun JSONObject.toResult() = SearchResult(
        getString("url"), getString("title"), optString("uploader"), optLong("seconds"),
        optString("thumbnail").ifEmpty { null },
    )

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
}
