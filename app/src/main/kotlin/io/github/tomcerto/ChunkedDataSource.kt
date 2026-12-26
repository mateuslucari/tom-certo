package io.github.tomcerto

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/** Tamanho dos pedaços. Pedidos sem limite ao YouTube costumam ser estrangulados. */
const val CHUNK_BYTES = 2L * 1024 * 1024

private val requestNumber = AtomicInteger()

/**
 * Abre um trecho do vídeo do mesmo jeito que o NewPipe: POST com um corpo mínimo, número do
 * pedido na URL e o User-Agent do cliente que gerou o endereço. Um GET simples pode ser recusado.
 * [to] nulo pede até o fim.
 */
fun openVideoConnection(url: String, from: Long, to: Long?): HttpURLConnection {
    val numbered = if (url.contains("/videoplayback") && !url.contains("&rn=")) {
        "$url&rn=${requestNumber.getAndIncrement()}"
    } else {
        url
    }
    val body = byteArrayOf(0x78, 0)
    val connection = URL(numbered).openConnection() as HttpURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 30_000
    connection.requestMethod = "POST"
    connection.doOutput = true
    connection.setFixedLengthStreamingMode(body.size)
    connection.setRequestProperty("User-Agent", userAgentFor(url))
    connection.setRequestProperty("TE", "trailers")
    connection.setRequestProperty("Accept-Encoding", "identity")
    connection.setRequestProperty("Range", "bytes=$from-${to ?: ""}")
    connection.outputStream.use { it.write(body) }
    return connection
}

/** O servidor recusou o pedido; [code] é o status HTTP. */
@UnstableApi
class HttpStatusException(val code: Int) :
    DataSourceException("HTTP $code", PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)

/** Lê uma URL em pedaços quando ela informa o tamanho total (parâmetro `clen`). */
@UnstableApi
class ChunkedDataSource : BaseDataSource(true) {
    private var spec: DataSpec? = null
    private var connection: HttpURLConnection? = null
    private var input: InputStream? = null
    private var position = 0L

    /** Fim (exclusivo) do que foi pedido, ou [C.LENGTH_UNSET] quando o tamanho é desconhecido. */
    private var end = C.LENGTH_UNSET.toLong()
    private var chunkRemaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        position = dataSpec.position
        val total = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
        end = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> position + dataSpec.length
            total != null -> total
            else -> C.LENGTH_UNSET.toLong()
        }
        transferInitializing(dataSpec)
        openChunk()
        opened = true
        transferStarted(dataSpec)
        return if (end == C.LENGTH_UNSET.toLong()) end else end - position
    }

    private fun openChunk() {
        closeConnection()
        val known = end != C.LENGTH_UNSET.toLong()
        if (known && position >= end) return
        val last = if (known) minOf(position + CHUNK_BYTES, end) - 1 else null
        chunkRemaining = if (last != null) last - position + 1 else Long.MAX_VALUE
        val next = openVideoConnection(spec!!.uri.toString(), position, last)
        connection = next
        val code = next.responseCode
        // 200 ignora o Range: só serve se o pedido começava do zero.
        if (code != HttpURLConnection.HTTP_PARTIAL && !(code == HttpURLConnection.HTTP_OK && position == 0L)) {
            closeConnection()
            throw HttpStatusException(code)
        }
        if (code == HttpURLConnection.HTTP_OK) chunkRemaining = Long.MAX_VALUE
        input = next.inputStream
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val known = end != C.LENGTH_UNSET.toLong()
        if (known && position >= end) return C.RESULT_END_OF_INPUT
        if (chunkRemaining == 0L) openChunk()
        val wanted = minOf(length.toLong(), chunkRemaining).toInt()
        val read = input?.read(buffer, offset, wanted) ?: -1
        if (read < 0) {
            // Com o tamanho conhecido, terminar antes da hora é falha, e o player tenta de novo.
            if (known) throw IOException("A conexão terminou antes do fim do trecho.")
            return C.RESULT_END_OF_INPUT
        }
        position += read
        chunkRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = spec?.uri

    override fun close() {
        closeConnection()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun closeConnection() {
        runCatching { input?.close() }
        connection?.disconnect()
        input = null
        connection = null
    }

    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource()
    }
}
