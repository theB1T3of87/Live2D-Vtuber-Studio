package com.foxgirlsupremacy.companion

import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.media.AudioAttributes
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Captures Android playback (Android 10+) and optionally the microphone,
 * mixes the PCM sources, and writes one AAC track to a temporary M4A file.
 */
internal class PlaybackAudioCapture(
    private val projection: MediaProjection,
    private val output: File,
    private val includeMicrophone: Boolean,
    private val capturePlayback: Boolean = true
) {
    @Volatile private var running = false
    private var worker: Thread? = null
    @Volatile private var failure: Throwable? = null

    fun start() {
        check(Build.VERSION.SDK_INT >= 29) { "Áudio interno requer Android 10 ou superior." }
        check(!running)
        failure = null
        muxerStartedFlag = false
        audioTrackIndex = -1
        running = true
        worker = Thread({ captureLoop() }, "Live2D-AudioCapture").also { it.start() }
    }

    private fun captureLoop() {
        var playback: AudioRecord? = null
        var microphone: AudioRecord? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var audioTrack = -1
        var inputPtsUs = 0L
        val sampleRate = 44100
        val channelMask = AudioFormat.CHANNEL_IN_STEREO
        val channels = 2
        val samplesPerChunk = 1024
        val bytesPerChunk = samplesPerChunk * channels * 2
        try {
            val playbackConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val playbackFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(channelMask)
                .build()
            val playbackMin = AudioRecord.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            playback = AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(playbackConfig)
                .setAudioFormat(playbackFormat)
                .setBufferSizeInBytes(max(playbackMin, bytesPerChunk * 4))
                .build()
            check(playback.state == AudioRecord.STATE_INITIALIZED) { "Não foi possível iniciar a captura do áudio interno." }

            if (includeMicrophone) {
                val micMin = AudioRecord.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
                microphone = AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(playbackFormat)
                    .setBufferSizeInBytes(max(micMin, bytesPerChunk * 4))
                    .build()
                check(microphone.state == AudioRecord.STATE_INITIALIZED) { "Não foi possível iniciar o microfone." }
            }

            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfoProfile.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, bytesPerChunk * 2)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            playback?.startRecording()
            microphone?.startRecording()
            val playbackSamples = ShortArray(samplesPerChunk * channels)
            val micSamples = if (includeMicrophone) ShortArray(samplesPerChunk * channels) else null
            val mixedSamples = ShortArray(samplesPerChunk * channels)
            val info = MediaCodec.BufferInfo()

            while (running) {
                val playbackCount = playback.read(playbackSamples, 0, playbackSamples.size, AudioRecord.READ_BLOCKING)
                if (playbackCount < 0) throw IllegalStateException("Falha ao ler o áudio interno: $playbackCount")
                if (playbackCount == 0) continue
                val micCount = if (microphone != null && micSamples != null) {
                    microphone.read(micSamples, 0, min(micSamples.size, playbackCount), AudioRecord.READ_BLOCKING)
                } else 0
                if (micCount < 0) throw IllegalStateException("Falha ao ler o microfone: $micCount")
                val count = if (microphone == null) playbackCount else min(playbackCount, micCount)
                for (i in 0 until count) {
                    val mic = micSamples?.get(i)?.toInt() ?: 0
                    mixedSamples[i] = (playbackSamples[i].toInt() + mic).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }

                var inputIndex = encoder.dequeueInputBuffer(10000)
                if (inputIndex >= 0) {
                    val input = encoder.getInputBuffer(inputIndex) ?: throw IllegalStateException("Buffer AAC indisponível.")
                    input.clear()
                    input.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until count) input.putShort(mixedSamples[i])
                    val pts = inputPtsUs
                    inputPtsUs += (count / channels) * 1_000_000L / sampleRate
                    encoder.queueInputBuffer(inputIndex, 0, count * 2, pts, 0)
                }
                drainEncoder(encoder, muxer, info, false) { track, started ->
                    audioTrack = track
                    muxerStarted = started
                }
                if (muxerStarted) audioTrack = audioTrack
            }

            try { playback?.stop() } catch (_: Throwable) { }
            try { microphone?.stop() } catch (_: Throwable) { }
            var eosQueued = false
            while (!eosQueued) {
                val inputIndex = encoder.dequeueInputBuffer(10000)
                if (inputIndex >= 0) {
                    encoder.queueInputBuffer(inputIndex, 0, 0, inputPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosQueued = true
                }
                drainEncoder(encoder, muxer, info, eosQueued) { track, started ->
                    audioTrack = track
                    muxerStarted = started
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            while (true) {
                val before = info.flags
                drainEncoder(encoder, muxer, info, true) { track, started ->
                    audioTrack = track
                    muxerStarted = started
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || before and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                if (encoder.dequeueOutputBuffer(MediaCodec.BufferInfo(), 0) == MediaCodec.INFO_TRY_AGAIN_LATER) break
            }
            check(muxerStarted && audioTrack >= 0) { "O codificador não gerou uma faixa de áudio." }
        } catch (t: Throwable) {
            failure = t
        } finally {
            try { playback?.release() } catch (_: Throwable) { }
            try { microphone?.release() } catch (_: Throwable) { }
            try { encoder?.stop() } catch (_: Throwable) { }
            try { encoder?.release() } catch (_: Throwable) { }
            try { if (muxerStarted) muxer?.stop() } catch (_: Throwable) { }
            try { muxer?.release() } catch (_: Throwable) { }
            running = false
        }
    }

    private inline fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        info: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        onTrack: (Int, Boolean) -> Unit
    ) {
        var track = -1
        var started = false
        while (true) {
            val index = encoder.dequeueOutputBuffer(info, if (endOfStream) 10000 else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    check(track < 0) { "Formato AAC alterado mais de uma vez." }
                    track = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    started = true
                    onTrack(track, started)
                }
                index >= 0 -> {
                    val buffer = encoder.getOutputBuffer(index)
                    if (info.size > 0 && buffer != null) {
                        check(started) { "Faixa AAC ainda não foi inicializada." }
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buffer, info)
                    }
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    encoder.releaseOutputBuffer(index, false)
                    if (eos) return
                }
            }
        }
    }

    fun stopAndWait() {
        running = false
        worker?.join(5000)
        if (worker?.isAlive == true) {
            worker?.interrupt()
            worker?.join(1000)
        }
        failure?.let { throw IllegalStateException(it.message ?: "Falha na captura de áudio.", it) }
    }

    companion object {
        private const val MediaCodecInfoProfile_AACObjectLC = 2
    }
}
