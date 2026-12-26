package io.github.tomcerto

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener

/** Tamanho dos pedaços. Pedidos sem limite ao YouTube costumam ser estrangulados. */
const val CHUNK_BYTES = 2L * 1024 * 1024

/** Lê uma URL em pedaços quando ela informa o tamanho total (parâmetro `clen`). */
@UnstableApi
class ChunkedDataSource(private val upstream: DefaultHttpDataSource) : DataSource {
    private var spec: DataSpec? = null
    private var position = 0L
    private var end = 0L
    private var chunkRemaining = 0L
    private var passthrough = false

    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        val total = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
        upstream.setRequestProperty("User-Agent", userAgentFor(dataSpec.uri.toString()))
        passthrough = total == null
        if (total == null) return upstream.open(dataSpec)

        position = dataSpec.position
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) total else position + dataSpec.length
        openChunk()
        return end - position
    }

    private fun openChunk() {
        val length = minOf(CHUNK_BYTES, end - position)
        chunkRemaining = length
        if (length > 0) {
            upstream.open(spec!!.buildUpon().setPosition(position).setLength(length).build())
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (passthrough) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        if (position >= end) return C.RESULT_END_OF_INPUT
        if (chunkRemaining == 0L) {
            upstream.close()
            openChunk()
        }
        val read = upstream.read(buffer, offset, minOf(length.toLong(), chunkRemaining).toInt())
        if (read == C.RESULT_END_OF_INPUT) return read
        position += read
        chunkRemaining -= read
        return read
    }

    override fun getUri(): Uri? = upstream.uri ?: spec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() = upstream.close()

    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource =
            ChunkedDataSource(DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).createDataSource())
    }
}
