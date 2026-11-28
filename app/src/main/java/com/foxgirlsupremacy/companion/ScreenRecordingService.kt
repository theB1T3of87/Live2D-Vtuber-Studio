package com.foxgirlsupremacy.companion

import android.app.*
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.Surface
import androidx.core.app.NotificationCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-display MP4 recorder. Android's MediaProjection consent is requested by
 * StudioActivity; this foreground service owns the projection and recorder.
 *
 * Current implementation records microphone or silent video. Android playback
 * capture is a separate AudioRecord/AudioPlaybackCapture pipeline and is not
 * silently substituted with microphone audio.
 */
class ScreenRecordingService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var outputUri: Uri? = null
    private var outputFile: File? = null
    private var usingMediaStore = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRecording()
                return START_NOT_STICKY
            }
            ACTION_START -> intent?.let { startRecording(it) }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startRecording(intent: Intent) {
        if (recorder != null) return
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, notification("Preparando gravação…"), foregroundType())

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
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopRecording() }
            }, null)

            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = (metrics.widthPixels / 2) * 2
            val height = (metrics.heightPixels / 2) * 2
            val density = metrics.densityDpi

            val audioMode = intent.getStringExtra(EXTRA_AUDIO_MODE) ?: AUDIO_NONE
            val useMic = audioMode == AUDIO_MIC
            // Internal playback capture requires a dedicated AudioRecord + AAC
            // muxing pipeline. Reject those modes rather than recording the
            // wrong source and misleading the user.
            if (audioMode == AUDIO_INTERNAL || audioMode == AUDIO_BOTH) {
                sendBroadcast(Intent(ACTION_ERROR).setPackage(packageName).putExtra(
                    EXTRA_ERROR, "Captura do áudio interno ainda não está disponível nesta versão. Selecione microfone ou sem áudio."
                ))
                stopSelf()
                return
            }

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
            if (outputUri != null) {
                usingMediaStore = true
            } else {
                outputFile = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), name)
            }

            val descriptor = outputUri?.let { contentResolver.openFileDescriptor(it, "w") }
            val mediaRecorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder = mediaRecorder
            mediaRecorder.apply {
                if (useMic) setAudioSource(MediaRecorder.AudioSource.MIC)
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                if (useMic) setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                setVideoSize(width, height)
                setVideoFrameRate(30)
                setVideoEncodingBitRate(6_000_000)
                setOutputFile(descriptor?.fileDescriptor ?: outputFile!!.absolutePath)
                prepare()
            }
            virtualDisplay = projection?.createVirtualDisplay(
                "Live2DScreenRecorder", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                mediaRecorder.surface, null, null
            )
            mediaRecorder.start()
            updateNotification("Gravando a tela inteira • MP4")
        } catch (t: Throwable) {
            sendBroadcast(Intent(ACTION_ERROR).setPackage(packageName).putExtra(
                EXTRA_ERROR, "Não foi possível iniciar a gravação: ${t.message ?: "erro desconhecido"}"
            ))
            stopRecording()
        }
    }

    private fun stopRecording() {
        val active = recorder
        recorder = null
        try { active?.stop() } catch (_: Throwable) { }
        try { active?.reset() } catch (_: Throwable) { }
        try { active?.release() } catch (_: Throwable) { }
        virtualDisplay?.release()
        virtualDisplay = null
        val activeProjection = projection
        projection = null
        try { activeProjection?.stop() } catch (_: Throwable) { }

        outputUri?.let { uri ->
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                    contentResolver.update(uri, values, null, null)
                }
                sendBroadcast(Intent(ACTION_SAVED).setPackage(packageName).putExtra(EXTRA_URI, uri.toString()))
            } catch (_: Throwable) { }
        }
        outputUri = null
        outputFile = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun foregroundType(): Int =
        if (Build.VERSION.SDK_INT >= 29) {
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                (if (Build.VERSION.SDK_INT >= 30) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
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
        const val EXTRA_URI = "uri"
        const val AUDIO_NONE = "none"
        const val AUDIO_MIC = "mic"
        const val AUDIO_INTERNAL = "internal"
        const val AUDIO_BOTH = "both"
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
