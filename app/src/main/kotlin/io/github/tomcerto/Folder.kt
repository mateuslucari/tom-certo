package io.github.tomcerto

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val MAX_FILES = 2000

/** Lista músicas e vídeos da pasta escolhida, incluindo subpastas. */
suspend fun scanFolder(context: Context, tree: Uri): List<Track> = withContext(Dispatchers.IO) {
    val found = mutableListOf<Track>()
    val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
    // A permissão pode ter sido revogada ou a pasta apagada: nesse caso a lista fica vazia.
    val pending = ArrayDeque<String>()
    runCatching { pending.add(DocumentsContract.getTreeDocumentId(tree)) }
    while (pending.isNotEmpty() && found.size < MAX_FILES) {
        ensureActive()
        val folder = pending.removeFirst()
        runCatching {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder)
            context.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
                while (cursor.moveToNext() && found.size < MAX_FILES) {
                    val id = cursor.getString(0)
                    val name = cursor.getString(1).orEmpty()
                    val mime = cursor.getString(2).orEmpty()
                    if (mime == Document.MIME_TYPE_DIR) {
                        pending.add(id)
                    } else if ((mime.startsWith("audio/") && !mime.endsWith("mpegurl")) || mime.startsWith("video/")) {
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                        found += Track(
                            uri.toString(), name.substringBeforeLast('.'), "", null, uri, mime.startsWith("audio/"),
                        )
                    }
                }
            }
        }
    }
    found.sortedBy { it.title.lowercase() }
}
