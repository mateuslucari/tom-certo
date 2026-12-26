package io.github.tomcerto

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.AudioStream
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
data class Video(val title: String, val videoUrl: String, val audioUrl: String?, val quality: String)

private val YOUTUBE_LINK = Regex("""https?://(?:[\w-]+\.)?(?:youtube\.com|youtu\.be)/\S+""")

/** O texto compartilhado pode vir com título junto do link. */
fun findYoutubeLink(text: String): String? = YOUTUBE_LINK.find(text)?.value

object Youtube {
    private val initialized by lazy { NewPipe.init(HttpDownloader) }

    /** Bloqueante: chamar fora da thread principal. */
    fun load(link: String): Video {
        initialized
        val info = StreamInfo.getInfo(link)

        // Só MP4/H.264 e M4A: podem ser juntados sem recodificar a imagem.
        val video = info.videoOnlyStreams
            .filter { it.usable() && it.format == MediaFormat.MPEG_4 && it.codec.orEmpty().startsWith("avc") }
            .filter { it.height <= 1080 }
            .maxByOrNull { it.height }
        val audio = bestAudio(info.audioStreams)
        if (video != null && audio != null) {
            return Video(info.name, video.content, audio.content, "${video.height}p")
        }

        val muxed = info.videoStreams
            .filter { it.usable() && it.format == MediaFormat.MPEG_4 }
            .maxByOrNull { it.height }
            ?: error("Nenhum formato MP4 disponível para este vídeo.")
        return Video(info.name, muxed.content, null, "${muxed.height}p")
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
