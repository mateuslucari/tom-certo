package io.github.tomcerto

import android.content.ContentValues
import android.content.Context
import android.net.Uri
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
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Salva o original na biblioteca do app, ou grava na memória do celular com o tom alterado.
 * A imagem é sempre copiada sem recodificar.
 */
@UnstableApi
class Exporter(private val context: Context) {

    /** Baixa sem alterar o áudio e grava em [target]. */
    suspend fun saveOriginal(video: Video, target: File, audioOnly: Boolean, onProgress: (String, Float) -> Unit) =
        inWorkspace { directory ->
            val result = if (audioOnly) {
                File(directory, "result.m4a").also { file ->
                    val source = fetchAudio(video, directory, onProgress)
                    transform(null, Uri.fromFile(source), 0, file) { onProgress("Preparando a música", it) }
                }
            } else {
                val (videoFile, audioFile) = fetch(video, directory, onProgress)
                if (audioFile == null) {
                    videoFile
                } else {
                    File(directory, "result.mp4").also { file ->
                        transform(Uri.fromFile(videoFile), Uri.fromFile(audioFile), 0, file) {
                            onProgress("Juntando áudio e vídeo", it)
                        }
                    }
                }
            }
            target.parentFile?.mkdirs()
            if (!result.renameTo(target)) throw IOException("Não foi possível salvar o arquivo.")
        }

    /** Baixa da internet e grava no celular no tom escolhido. */
    suspend fun export(video: Video, semitones: Int, audioOnly: Boolean, onProgress: (String, Float) -> Unit) =
        inWorkspace { directory ->
            if (audioOnly) {
                val source = fetchAudio(video, directory, onProgress)
                toPhone(null, Uri.fromFile(source), video.title, semitones, directory, onProgress)
            } else {
                val (videoFile, audioFile) = fetch(video, directory, onProgress)
                toPhone(Uri.fromFile(videoFile), audioFile?.let(Uri::fromFile), video.title, semitones, directory, onProgress)
            }
        }

    /** Grava no celular, no tom escolhido, um arquivo salvo no app ou de uma pasta. */
    suspend fun exportFile(
        source: Uri,
        title: String,
        semitones: Int,
        audioOnly: Boolean,
        onProgress: (String, Float) -> Unit,
    ) = inWorkspace { directory ->
        if (audioOnly) {
            toPhone(null, source, title, semitones, directory, onProgress)
        } else {
            toPhone(source, null, title, semitones, directory, onProgress)
        }
    }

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

    private suspend fun fetchAudio(video: Video, directory: File, onProgress: (String, Float) -> Unit): File {
        // Sem faixa de áudio separada, baixa o vídeo junto e descarta a imagem depois.
        val file = File(directory, "audio.m4a")
        download(video.audioUrl ?: video.videoUrl, file) { onProgress("Baixando a música", it) }
        return file
    }

    /** Sem [video], o resultado é só o áudio. */
    private suspend fun toPhone(
        video: Uri?,
        audio: Uri?,
        title: String,
        semitones: Int,
        directory: File,
        onProgress: (String, Float) -> Unit,
    ) {
        val music = video == null
        val result = File(directory, if (music) "result.m4a" else "result.mp4")
        transform(video, audio, semitones, result) { onProgress("Gerando o arquivo", it) }
        onProgress("Salvando no celular", 1f)
        saveToPhone(result, fileName(title, semitones, music), music)
    }

    private suspend fun download(url: String, file: File, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            var position = 0L
            var total = Long.MAX_VALUE
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (position < total) {
                    ensureActive()
                    val connection = openVideoConnection(url, position, position + CHUNK_BYTES - 1)
                    try {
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
        video: Uri?,
        audio: Uri?,
        semitones: Int,
        result: File,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.Main) {
        fun item(uri: Uri) = EditedMediaItem.Builder(MediaItem.fromUri(uri))
        fun pitched(builder: EditedMediaItem.Builder): EditedMediaItem {
            // No tom original o áudio passa intacto.
            if (semitones != 0) builder.setEffects(Effects(listOf(PitchAudioProcessor(semitones)), emptyList()))
            return builder.build()
        }

        val composition = if (video != null && audio != null) {
            Composition.Builder(
                EditedMediaItemSequence.withVideoFrom(listOf(item(video).build())),
                EditedMediaItemSequence.withAudioFrom(listOf(pitched(item(audio)))),
            ).setTransmuxVideo(true).setTransmuxAudio(semitones == 0).build()
        } else if (video != null) {
            Composition.Builder(EditedMediaItemSequence.withAudioAndVideoFrom(listOf(pitched(item(video))))).build()
        } else {
            val music = pitched(item(requireNotNull(audio)).setRemoveVideo(true))
            Composition.Builder(EditedMediaItemSequence.withAudioFrom(listOf(music))).build()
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

    /** Vídeos vão para Movies/TomCerto e músicas para Music/TomCerto, na memória do celular. */
    private suspend fun saveToPhone(file: File, name: String, music: Boolean) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val folder = if (music) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (music) "audio/mp4" else "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/TomCerto")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = if (music) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Não foi possível criar o arquivo.")
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("Não foi possível gravar o arquivo.")
            output.use { target -> file.inputStream().use { it.copyTo(target) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    private fun fileName(title: String, semitones: Int, music: Boolean): String {
        val clean = title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").trim().take(80).ifEmpty { "video" }
        val suffix = if (semitones == 0) "" else " (tom ${tone(semitones)})"
        return "$clean$suffix.${if (music) "m4a" else "mp4"}"
    }
}
