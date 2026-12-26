package io.github.tomcerto

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Salva o original na biblioteca do app, ou grava na galeria (Movies/TomCerto) com o tom alterado.
 * A imagem é sempre copiada sem recodificar.
 */
@UnstableApi
class Exporter(private val context: Context) {

    /** Baixa sem alterar o áudio e grava em [target]. */
    suspend fun saveOriginal(video: Video, target: File, onProgress: (String, Float) -> Unit) =
        inWorkspace { directory ->
            val (videoFile, audioFile) = fetch(video, directory, onProgress)
            val result = if (audioFile == null) {
                videoFile
            } else {
                File(directory, "result.mp4").also { file ->
                    transform(videoFile, audioFile, 0, file) { onProgress("Juntando áudio e vídeo", it) }
                }
            }
            target.parentFile?.mkdirs()
            if (!result.renameTo(target)) throw IOException("Não foi possível salvar o vídeo.")
        }

    /** Baixa da internet e grava na galeria no tom escolhido. */
    suspend fun export(video: Video, semitones: Int, onProgress: (String, Float) -> Unit) =
        inWorkspace { directory ->
            val (videoFile, audioFile) = fetch(video, directory, onProgress)
            toGallery(videoFile, audioFile, video.title, semitones, directory, onProgress)
        }

    /** Grava na galeria, no tom escolhido, um vídeo já salvo. */
    suspend fun exportFile(source: File, title: String, semitones: Int, onProgress: (String, Float) -> Unit) =
        inWorkspace { directory -> toGallery(source, null, title, semitones, directory, onProgress) }

    private suspend fun inWorkspace(block: suspend (File) -> Unit) {
        val directory = File(context.cacheDir, "export").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    private suspend fun fetch(video: Video, directory: File, onProgress: (String, Float) -> Unit): Pair<File, File?> {
        val videoFile = File(directory, "video.mp4")
        download(video.videoUrl, videoFile) { onProgress("Baixando vídeo", it) }
        val audioFile = video.audioUrl?.let { url ->
            File(directory, "audio.m4a").also { file -> download(url, file) { onProgress("Baixando áudio", it) } }
        }
        return videoFile to audioFile
    }

    private suspend fun toGallery(
        video: File,
        audio: File?,
        title: String,
        semitones: Int,
        directory: File,
        onProgress: (String, Float) -> Unit,
    ) {
        val result = File(directory, "result.mp4")
        transform(video, audio, semitones, result) { onProgress("Gerando o vídeo", it) }
        onProgress("Salvando na galeria", 1f)
        saveToGallery(result, fileName(title, semitones))
    }

    private suspend fun download(url: String, file: File, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            var position = 0L
            var total = Long.MAX_VALUE
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (position < total) {
                    ensureActive()
                    val connection = URL(url).openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 15_000
                        connection.readTimeout = 30_000
                        connection.setRequestProperty("User-Agent", userAgentFor(url))
                        connection.setRequestProperty("Range", "bytes=$position-${position + CHUNK_BYTES - 1}")
                        val code = connection.responseCode
                        val partial = code == HttpURLConnection.HTTP_PARTIAL
                        if (!partial && !(code == HttpURLConnection.HTTP_OK && position == 0L)) {
                            throw IOException("O download falhou (HTTP $code).")
                        }
                        total = if (partial) {
                            connection.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
                                ?: throw IOException("O servidor não informou o tamanho do arquivo.")
                        } else {
                            connection.contentLengthLong
                        }
                        val before = position
                        connection.inputStream.use { input ->
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                position += read
                                if (total > 0) onProgress(position.toFloat() / total)
                            }
                        }
                        if (position == before) throw IOException("O download parou antes do fim.")
                        if (!partial) total = position
                    } finally {
                        connection.disconnect()
                    }
                }
            }
        }

    // O Transformer precisa ser criado e consultado na mesma thread (a principal).
    private suspend fun transform(
        video: File,
        audio: File?,
        semitones: Int,
        result: File,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.Main) {
        fun item(file: File) = EditedMediaItem.Builder(MediaItem.fromUri(android.net.Uri.fromFile(file)))
        fun pitched(builder: EditedMediaItem.Builder): EditedMediaItem {
            // No tom original o áudio passa intacto.
            if (semitones != 0) builder.setEffects(Effects(listOf(PitchAudioProcessor(semitones)), emptyList()))
            return builder.build()
        }

        val composition = if (audio == null) {
            Composition.Builder(EditedMediaItemSequence.withAudioAndVideoFrom(listOf(pitched(item(video))))).build()
        } else {
            Composition.Builder(
                EditedMediaItemSequence.withVideoFrom(listOf(item(video).build())),
                EditedMediaItemSequence.withAudioFrom(listOf(pitched(item(audio)))),
            ).setTransmuxVideo(true).setTransmuxAudio(semitones == 0).build()
        }

        coroutineScope {
            var transformer: Transformer? = null
            val progress = launch {
                val holder = ProgressHolder()
                while (true) {
                    delay(500)
                    if (transformer?.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(holder.progress / 100f)
                    }
                }
            }
            try {
                suspendCancellableCoroutine<Unit> { continuation ->
                    val listener = object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            continuation.resume(Unit)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            continuation.resumeWithException(exportException)
                        }
                    }
                    val created = Transformer.Builder(context)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(listener)
                        .build()
                    transformer = created
                    created.start(composition, result.absolutePath)
                    // O cancelamento pode vir de outra thread; o Transformer só aceita a principal.
                    continuation.invokeOnCancellation {
                        android.os.Handler(android.os.Looper.getMainLooper()).post { created.cancel() }
                    }
                }
            } finally {
                progress.cancel()
            }
        }
        currentCoroutineContext().ensureActive()
    }

    private suspend fun saveToGallery(file: File, name: String) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/TomCerto")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("Não foi possível criar o arquivo.")
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("Não foi possível gravar o arquivo.")
            output.use { target -> file.inputStream().use { it.copyTo(target) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    private fun fileName(title: String, semitones: Int): String {
        val clean = title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").trim().take(80).ifEmpty { "video" }
        val tone = if (semitones > 0) "+$semitones" else "$semitones"
        return "$clean (tom $tone).mp4"
    }
}
