package com.foxgirlsupremacy.companion

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.audiofx.AcousticEchoCanceler
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/** Captures internal playback, microphone, or both, and encodes a mixed AAC track. */
internal class PlaybackAudioCapture(
    private val projection: MediaProjection,
    private val output: File,
    private val includeMicrophone: Boolean,
    private val capturePlayback: Boolean
) {
    @Volatile private var running = false
    private var worker: Thread? = null
    @Volatile private var failure: Throwable? = null
    private var muxerStarted = false
    private var audioTrack = -1

    fun start() {
        if (capturePlayback) check(Build.VERSION.SDK_INT >= 29) { "Áudio interno requer Android 10 ou superior." }
        check(includeMicrophone || capturePlayback) { "Nenhuma fonte de áudio selecionada." }
        check(!running)
        failure = null
        muxerStarted = false
        audioTrack = -1
        running = true
        worker = Thread({ captureLoop() }, "Live2D-AudioCapture").also { it.start() }
    }

    private fun captureLoop() {
        var playback: AudioRecord? = null
        var microphone: AudioRecord? = null
        var echoCanceler: AcousticEchoCanceler? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        val sampleRate = 44100
        val channels = 2
        val channelMask = AudioFormat.CHANNEL_IN_STEREO
        val samplesPerChunk = 1024
        val bytesPerChunk = samplesPerChunk * channels * 2
        var ptsUs = 0L
        try {
            val audioFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(channelMask)
                .build()
            val minBuffer = AudioRecord.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
                .coerceAtLeast(bytesPerChunk * 2)

            if (capturePlayback) {
                val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                playback = AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(config)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(max(minBuffer, bytesPerChunk * 4))
                    .build()
                check(playback.state == AudioRecord.STATE_INITIALIZED) { "Não foi possível iniciar a captura do áudio interno." }
            }

            if (includeMicrophone) {
                microphone = AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(max(minBuffer, bytesPerChunk * 4))
                    .build()
                check(microphone.state == AudioRecord.STATE_INITIALIZED) { "Não foi possível iniciar o microfone." }
            }

            val codecFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, bytesPerChunk * 2)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(codecFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            playback?.startRecording()
            microphone?.startRecording()
            // When mixing speaker playback with the microphone, cancel the
            // speaker signal from the mic path so it is not recorded twice
            // with an acoustic delay (the common "echo" heard in mixed mode).
            val micForEchoCancellation = microphone
            if (playback != null && micForEchoCancellation != null &&
                AcousticEchoCanceler.isAvailable()
            ) {
                echoCanceler = runCatching {
                    AcousticEchoCanceler.create(micForEchoCancellation.audioSessionId)?.apply {
                        enabled = true
                    }
                }.getOrNull()
            }
            val playbackBuffer = ShortArray(samplesPerChunk * channels)
            val micBuffer = ShortArray(samplesPerChunk * channels)
            val mixBuffer = ShortArray(samplesPerChunk * channels)
            val info = MediaCodec.BufferInfo()

            while (running) {
                val playbackCount = playback?.read(playbackBuffer, 0, playbackBuffer.size, AudioRecord.READ_BLOCKING) ?: 0
                if (playbackCount < 0) throw IllegalStateException("Falha ao ler áudio interno: $playbackCount")
                val micCount = microphone?.read(micBuffer, 0, micBuffer.size, AudioRecord.READ_BLOCKING) ?: 0
                if (micCount < 0) throw IllegalStateException("Falha ao ler microfone: $micCount")
                val count = when {
                    playback != null && microphone != null -> min(playbackCount, micCount)
                    playback != null -> playbackCount
                    else -> micCount
                }
                if (count <= 0) continue

                for (i in 0 until count) {
                    val internalSample = if (playback != null) playbackBuffer[i].toInt() else 0
                    val micSample = if (microphone != null) micBuffer[i].toInt() else 0
                    mixBuffer[i] = (internalSample + micSample)
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }

                val inputIndex = encoder.dequeueInputBuffer(10000)
                if (inputIndex >= 0) {
                    val input = encoder.getInputBuffer(inputIndex) ?: throw IllegalStateException("Buffer AAC indisponível.")
                    input.clear()
                    input.order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until count) input.putShort(mixBuffer[i])
                    encoder.queueInputBuffer(inputIndex, 0, count * 2, ptsUs, 0)
                    ptsUs += (count / channels) * 1_000_000L / sampleRate
                }
                drainEncoder(encoder, muxer, info, false)
            }

            try { playback?.stop() } catch (_: Throwable) { }
            try { microphone?.stop() } catch (_: Throwable) { }

            var eosQueued = false
            var eosSeen = false
            while (!eosSeen) {
                if (!eosQueued) {
                    val inputIndex = encoder.dequeueInputBuffer(10000)
                    if (inputIndex >= 0) {
                        encoder.queueInputBuffer(inputIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        eosQueued = true
                    }
                }
                eosSeen = drainEncoder(encoder, muxer, info, true)
            }
            check(muxerStarted && audioTrack >= 0) { "O codificador não gerou uma faixa de áudio." }
        } catch (t: Throwable) {
            failure = t
        } finally {
            running = false
            try { playback?.stop() } catch (_: Throwable) { }
            try { microphone?.stop() } catch (_: Throwable) { }
            try { playback?.release() } catch (_: Throwable) { }
            try { echoCanceler?.enabled = false } catch (_: Throwable) { }
            try { echoCanceler?.release() } catch (_: Throwable) { }
            try { microphone?.release() } catch (_: Throwable) { }
            try { encoder?.stop() } catch (_: Throwable) { }
            try { encoder?.release() } catch (_: Throwable) { }
            try { if (muxerStarted) muxer?.stop() } catch (_: Throwable) { }
            try { muxer?.release() } catch (_: Throwable) { }
        }
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        info: MediaCodec.BufferInfo,
        waitForData: Boolean
    ): Boolean {
        while (true) {
            val index = encoder.dequeueOutputBuffer(info, if (waitForData) 10000 else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> return false
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    check(!muxerStarted) { "Formato AAC alterado mais de uma vez." }
                    audioTrack = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
                index >= 0 -> {
                    val buffer = encoder.getOutputBuffer(index)
                    if (info.size > 0 && buffer != null) {
                        check(muxerStarted) { "Faixa AAC ainda não foi inicializada." }
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(audioTrack, buffer, info)
                    }
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    encoder.releaseOutputBuffer(index, false)
                    if (eos) return true
                }
            }
        }
    }

    fun stopAndWait() {
        running = false
        worker?.join(7000)
        if (worker?.isAlive == true) {
            worker?.interrupt()
            worker?.join(1000)
        }
        check(worker?.isAlive != true) { "A captura de áudio demorou para encerrar." }
        failure?.let { throw IllegalStateException(it.message ?: "Falha na captura de áudio.", it) }
    }
}
