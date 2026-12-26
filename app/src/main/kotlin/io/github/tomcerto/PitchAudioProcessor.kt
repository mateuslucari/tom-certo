package io.github.tomcerto

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Muda o tom sem mudar o andamento. Usado tanto no player quanto na exportação,
 * para que o arquivo baixado soe como o que foi ouvido.
 *
 * O Signalsmith atrasa o áudio; os primeiros frames são descartados e o final é
 * esvaziado, então a saída fica alinhada com o vídeo e com a mesma duração.
 */
@UnstableApi
class PitchAudioProcessor(initialSemitones: Int = 0) : BaseAudioProcessor() {

    @Volatile
    var semitones: Int = initialSemitones

    private var handle = 0L
    private var framesToDiscard = 0
    private var framesReceived = 0L
    private var tail: ByteBuffer = AudioProcessor.EMPTY_BUFFER

    private val bytesPerFrame get() = inputAudioFormat.channelCount * 2

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frames = inputBuffer.remaining() / bytesPerFrame
        if (frames == 0) return
        val output = replaceOutputBuffer(frames * bytesPerFrame)
        NativePitch.setSemitones(handle, semitones.toFloat())
        NativePitch.process(handle, inputBuffer, inputBuffer.position(), output, frames)
        inputBuffer.position(inputBuffer.position() + frames * bytesPerFrame)
        framesReceived += frames

        val skip = minOf(framesToDiscard, frames)
        framesToDiscard -= skip
        output.limit(frames * bytesPerFrame)
        output.position(skip * bytesPerFrame)
    }

    override fun onQueueEndOfStream() {
        if (handle == 0L || framesReceived == 0L) return
        val latency = NativePitch.latency(handle)
        // Buffer separado: o buffer principal pode ainda não ter sido consumido.
        val buffer = ByteBuffer.allocateDirect(latency * bytesPerFrame).order(ByteOrder.nativeOrder())
        NativePitch.process(handle, null, 0, buffer, latency)
        buffer.position(minOf(framesToDiscard, latency) * bytesPerFrame)
        framesToDiscard = 0
        framesReceived = 0
        tail = buffer
    }

    override fun getOutput(): ByteBuffer {
        val main = super.getOutput()
        if (main.hasRemaining()) return main
        val result = tail
        tail = AudioProcessor.EMPTY_BUFFER
        return result
    }

    override fun isEnded(): Boolean = super.isEnded() && !tail.hasRemaining()

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        release()
        if (inputAudioFormat == AudioFormat.NOT_SET) return
        handle = NativePitch.create(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        framesToDiscard = NativePitch.latency(handle)
        framesReceived = 0
        tail = AudioProcessor.EMPTY_BUFFER
    }

    override fun onReset() {
        release()
        tail = AudioProcessor.EMPTY_BUFFER
    }

    private fun release() {
        if (handle != 0L) NativePitch.destroy(handle)
        handle = 0
    }
}
