package com.foxgirlsupremacy.companion

import android.app.*
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import androidx.core.app.NotificationCompat
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Full-display MP4 recorder with optional internal playback and microphone audio. */
class ScreenRecordingService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var playbackAudio: PlaybackAudioCapture? = null
    private var outputUri: Uri? = null
    private var stagingVideo: File? = null
    private var stagingAudio: File? = null
    @Volatile private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording()
            ACTION_START -> intent.let { if (it != null) startRecording(it) }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startRecording(intent: Intent) {
        if (recorder != null || projection != null) return
        stopping = false
        val audioMode = intent.getStringExtra(EXTRA_AUDIO_MODE) ?: AUDIO_NONE
        val useMic = audioMode == AUDIO_MIC || audioMode == AUDIO_BOTH
        val useInternal = audioMode == AUDIO_INTERNAL || audioMode == AUDIO_BOTH
        createNotificationChannel()

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_DATA)
        }
        if (resultCode != Activity.RESULT_OK || data == null) {
            stopSelf()
            return
        }

        try {
            if (useInternal && Build.VERSION.SDK_INT < 29) {
                throw IllegalStateException("Captura de áudio interno requer Android 10 ou superior.")
            }
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification("Preparando gravação…"), foregroundType(useMic))
            } else {
                startForeground(NOTIFICATION_ID, notification("Preparando gravação…"))
            }

            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            val activeProjection = projection ?: throw IllegalStateException("Não foi possível iniciar a captura de tela.")
            activeProjection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopRecording() }
            }, null)

            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = (metrics.widthPixels / 2) * 2
            val height = (metrics.heightPixels / 2) * 2
            val density = metrics.densityDpi

            val name = "Live2D_Recording_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Live2D VTuber Studio")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            outputUri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Não foi possível criar o vídeo na galeria.")

            stagingVideo = File(cacheDir, "recording_video_stage.mp4").apply { delete() }
            stagingAudio = if (audioMode != AUDIO_NONE) File(cacheDir, "recording_audio_stage.m4a").apply { delete() } else null

            if (audioMode != AUDIO_NONE) {
                val audioFile = stagingAudio ?: throw IllegalStateException("Arquivo temporário de áudio indisponível.")
                playbackAudio = PlaybackAudioCapture(activeProjection, audioFile, useMic, useInternal)
                playbackAudio?.start()
            }

            val mediaRecorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder = mediaRecorder
            mediaRecorder.apply {
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                setVideoSize(width, height)
                setVideoFrameRate(30)
                setVideoEncodingBitRate(6_000_000)
                setOutputFile(stagingVideo!!.absolutePath)
                prepare()
            }
            virtualDisplay = activeProjection.createVirtualDisplay(
                "Live2DScreenRecorder", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                mediaRecorder.surface, null, null
            )
            mediaRecorder.start()
            isRecording = true
            isStopping = false
            updateNotification("Gravando tela e áudio • MP4")
        } catch (t: Throwable) {
            sendBroadcast(Intent(ACTION_ERROR).setPackage(packageName).putExtra(
                EXTRA_ERROR, "Não foi possível iniciar a gravação: ${t.message ?: "erro desconhecido"}"
            ))
            stopRecording()
        }
    }

    @Synchronized
    private fun stopRecording() {
        if (stopping) return
        stopping = true
        isStopping = true
        val activeRecorder = recorder
        recorder = null
        try { activeRecorder?.stop() } catch (_: Throwable) { }
        try { activeRecorder?.reset() } catch (_: Throwable) { }
        try { activeRecorder?.release() } catch (_: Throwable) { }
        virtualDisplay?.release()
        virtualDisplay = null

        var audioWarning: String? = null
        try {
            playbackAudio?.stopAndWait()
        } catch (t: Throwable) {
            audioWarning = "O vídeo foi salvo, mas houve uma falha na captura do áudio: ${t.message ?: "erro desconhecido"}"
        }
        playbackAudio = null

        val activeProjection = projection
        projection = null
        try { activeProjection?.stop() } catch (_: Throwable) { }

        try {
            val video = stagingVideo ?: throw IllegalStateException("Arquivo de vídeo temporário não encontrado.")
            check(video.exists() && video.length() > 0L) { "A gravação de vídeo ficou vazia." }
            val audio = stagingAudio?.takeIf { it.exists() && it.length() > 0L }
            if (stagingAudio != null && audio == null && audioWarning == null) {
                audioWarning = "O Android não forneceu áudio capturável. Alguns aplicativos bloqueiam a captura."
            }
            val uri = outputUri ?: throw IllegalStateException("Destino do vídeo não encontrado.")
            muxToGallery(video, audio, uri)
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                contentResolver.update(uri, values, null, null)
            }
            sendBroadcast(Intent(ACTION_SAVED).setPackage(packageName)
                .putExtra(EXTRA_URI, uri.toString())
                .putExtra(EXTRA_WARNING, audioWarning ?: ""))
        } catch (t: Throwable) {
            outputUri?.let { try { contentResolver.delete(it, null, null) } catch (_: Throwable) { } }
            sendBroadcast(Intent(ACTION_ERROR).setPackage(packageName).putExtra(
                EXTRA_ERROR, "Não foi possível finalizar o MP4: ${t.message ?: "erro desconhecido"}"
            ))
        } finally {
            stagingVideo?.delete()
            stagingAudio?.delete()
            stagingVideo = null
            stagingAudio = null
            outputUri = null
            isRecording = false
            isStopping = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun muxToGallery(videoFile: File, audioFile: File?, uri: Uri) {
        val sources = mutableListOf<MediaExtractor>()
        val muxerDescriptor = contentResolver.openFileDescriptor(uri, "w")
            ?: throw IllegalStateException("Não foi possível abrir o arquivo de destino.")
        var muxer: MediaMuxer? = null
        var started = false
        try {
            val videoExtractor = MediaExtractor().also {
                it.setDataSource(videoFile.absolutePath)
                sources.add(it)
            }
            val audioExtractor = audioFile?.let { file ->
                MediaExtractor().also {
                    it.setDataSource(file.absolutePath)
                    sources.add(it)
                }
            }
            muxer = MediaMuxer(muxerDescriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            data class TrackSource(val extractor: MediaExtractor, val sourceTrack: Int, val outputTrack: Int)
            val tracks = mutableListOf<TrackSource>()
            for (extractor in sources) {
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                    val outputTrack = muxer.addTrack(format)
                    tracks.add(TrackSource(extractor, i, outputTrack))
                }
            }
            check(tracks.any { it.extractor === videoExtractor && it.sourceTrack >= 0 }) { "A faixa de vídeo não foi encontrada." }
            check(tracks.isNotEmpty()) { "Nenhuma faixa de mídia foi encontrada." }
            muxer.start()
            started = true

            tracks.forEach { it.extractor.selectTrack(it.sourceTrack) }
            val buffer = ByteBuffer.allocate(2 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val next = tracks.filter { it.extractor.sampleTime >= 0L }
                    .minByOrNull { it.extractor.sampleTime } ?: break
                buffer.clear()
                val size = next.extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.set(0, size, next.extractor.sampleTime, next.extractor.sampleFlags)
                muxer.writeSampleData(next.outputTrack, buffer, info)
                next.extractor.advance()
            }
        } finally {
            if (started) try { muxer?.stop() } catch (_: Throwable) { }
            try { muxer?.release() } catch (_: Throwable) { }
            sources.forEach { try { it.release() } catch (_: Throwable) { } }
            try { muxerDescriptor.close() } catch (_: Throwable) { }
        }
    }

    private fun foregroundType(useMic: Boolean): Int =
        if (Build.VERSION.SDK_INT >= 29) {
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                (if (useMic && Build.VERSION.SDK_INT >= 30) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        } else 0

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Gravação de tela", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Live2D VTuber Studio")
            .setContentText(message)
            .setOngoing(true)
            .build()

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    companion object {
        const val ACTION_START = "com.foxgirlsupremacy.recorder.START"
        const val ACTION_STOP = "com.foxgirlsupremacy.recorder.STOP"
        const val ACTION_ERROR = "com.foxgirlsupremacy.recorder.ERROR"
        const val ACTION_SAVED = "com.foxgirlsupremacy.recorder.SAVED"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "projection_data"
        const val EXTRA_AUDIO_MODE = "audio_mode"
        const val EXTRA_ERROR = "error"
        const val EXTRA_WARNING = "warning"
        const val EXTRA_URI = "uri"
        const val AUDIO_NONE = "none"
        const val AUDIO_MIC = "mic"
        const val AUDIO_INTERNAL = "internal"
        const val AUDIO_BOTH = "both"
        @Volatile var isRecording: Boolean = false
            private set
        @Volatile var isStopping: Boolean = false
            private set
        private const val CHANNEL_ID = "screen_recording"
        private const val NOTIFICATION_ID = 4207

        fun start(context: Context, resultCode: Int, data: Intent, audioMode: String) {
            val intent = Intent(context, ScreenRecordingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_DATA, data)
                putExtra(EXTRA_AUDIO_MODE, audioMode)
            }
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ScreenRecordingService::class.java).setAction(ACTION_STOP))
        }
    }
}
