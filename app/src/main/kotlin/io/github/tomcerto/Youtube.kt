package io.github.tomcerto

import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.net.HttpURLConnection
import java.net.URL

private const val BROWSER_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

/** O YouTube exige o mesmo User-Agent do cliente que gerou a URL. */
fun userAgentFor(url: String): String =
    if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) {
        YoutubeParsingHelper.getVisionOsUserAgent(null)
    } else {
        BROWSER_USER_AGENT
    }

/** Vídeo pronto para tocar. [audioUrl] é nulo quando [videoUrl] já contém o áudio. */
data class Video(
    val id: String,
    val title: String,
    val uploader: String,
    val thumbnail: String?,
    val videoUrl: String,
    val audioUrl: String?,
    val quality: String,
    val related: List<SearchResult> = emptyList(),
    val seconds: Long = 0,
    val description: String = "",
)

data class SearchResult(
    val url: String,
    val title: String,
    val uploader: String,
    val seconds: Long,
    val thumbnail: String?,
) {
    /** Identificador do vídeo no YouTube, extraído do endereço. */
    val videoId: String get() = VIDEO_ID.find(url)?.groupValues?.get(1) ?: url
}

private val VIDEO_ID = Regex("""(?:[?&]v=|youtu\.be/|/shorts/)([\w-]{11})""")

fun watchUrl(id: String) = "https://www.youtube.com/watch?v=$id"

/** Uma página de resultados; [next] é nulo quando não há mais. */
data class SearchPage(val results: List<SearchResult>, val next: Page?)

private fun List<InfoItem>.toResults() = filterIsInstance<StreamInfoItem>().map {
    SearchResult(it.url, it.name, it.uploaderName.orEmpty(), it.duration, it.thumbnails.lastOrNull()?.url)
}

private val YOUTUBE_LINK = Regex("""https?://(?:[\w-]+\.)?(?:youtube\.com|youtu\.be)/\S+""")

/** O texto compartilhado pode vir com título junto do link. */
fun findYoutubeLink(text: String): String? = YOUTUBE_LINK.find(text)?.value

private const val MAX_ATTEMPTS = 8

object Youtube {
    private val initialized by lazy { NewPipe.init(HttpDownloader) }

    /**
     * O YouTube às vezes pede login ("not a bot") e aceita na tentativa seguinte,
     * então repete sozinho antes de desistir.
     */
    private suspend fun <T> retrying(onAttempt: (Int) -> Unit, block: () -> T): T {
        var attempt = 1
        while (true) {
            onAttempt(attempt)
            try {
                return withContext(Dispatchers.IO) {
                    initialized
                    block()
                }
            } catch (error: SignInConfirmNotBotException) {
                if (attempt >= MAX_ATTEMPTS) throw error
                delay(1_000L + attempt * 500L)
                attempt++
            }
        }
    }

    /** Primeira página quando [page] é nulo; depois, passe o [SearchPage.next] anterior. */
    suspend fun search(query: String, page: Page? = null): SearchPage = retrying({}) {
        val handler = ServiceList.YouTube.searchQHFactory
            .fromQuery(query, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        if (page == null) {
            val info = SearchInfo.getInfo(ServiceList.YouTube, handler)
            SearchPage(info.relatedItems.toResults(), info.nextPage?.takeIf { Page.isValid(it) })
        } else {
            val more = SearchInfo.getMoreItems(ServiceList.YouTube, handler, page)
            SearchPage(more.items.toResults(), more.nextPage?.takeIf { Page.isValid(it) })
        }
    }

    suspend fun load(link: String, onAttempt: (Int) -> Unit = {}): Video = retrying(onAttempt) { extract(link) }

    private fun extract(link: String): Video {
        val info = StreamInfo.getInfo(link)
        fun result(videoUrl: String, audioUrl: String?, height: Int) = Video(
            info.id, info.name, info.uploaderName.orEmpty(), info.thumbnails.lastOrNull()?.url,
            videoUrl, audioUrl, "${height}p", info.relatedItems.toResults(),
            info.duration, plainText(info.description),
        )

        // Só MP4/H.264 e M4A: podem ser juntados sem recodificar a imagem.
        val video = info.videoOnlyStreams
            .filter { it.usable() && it.format == MediaFormat.MPEG_4 && it.codec.orEmpty().startsWith("avc") }
            .filter { it.height <= 1080 }
            .maxByOrNull { it.height }
        val audio = bestAudio(info.audioStreams)
        if (video != null && audio != null) return result(video.content, audio.content, video.height)

        val muxed = info.videoStreams
            .filter { it.usable() && it.format == MediaFormat.MPEG_4 }
            .maxByOrNull { it.height }
            ?: error("Nenhum formato MP4 disponível para este vídeo.")
        return result(muxed.content, null, muxed.height)
    }

    private fun plainText(description: Description?): String {
        val content = description?.content() ?: return ""
        return if (description.type() == Description.Type.HTML) {
            Html.fromHtml(content, Html.FROM_HTML_MODE_LEGACY).toString().trim()
        } else {
            content.trim()
        }
    }

    private fun bestAudio(streams: List<AudioStream>): AudioStream? {
        val usable = streams.filter { it.usable() && it.format == MediaFormat.M4A }
        // Evita dublagens: prefere a faixa original quando há várias.
        val original = usable.filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }
        return original.ifEmpty { usable }.maxByOrNull { it.averageBitrate }
    }

    private fun Stream.usable() = isUrl && deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP
}

private object HttpDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val connection = URL(request.url()).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.httpMethod()
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", BROWSER_USER_AGENT)
            request.headers().forEach { (name, values) ->
                values.forEachIndexed { index, value ->
                    if (index == 0) connection.setRequestProperty(name, value)
                    else connection.addRequestProperty(name, value)
                }
            }
            request.dataToSend()?.let { body ->
                connection.doOutput = true
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            if (code == 429) throw ReCaptchaException("O YouTube pediu verificação (429).", request.url())
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val headers = connection.headerFields.filterKeys { it != null }
            return Response(code, connection.responseMessage.orEmpty(), headers, body, connection.url.toString())
        } finally {
            connection.disconnect()
        }
    }
}
