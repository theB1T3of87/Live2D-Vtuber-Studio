package com.foxgirlsupremacy.companion

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.commondata.ARKitBlendShapes
import com.example.commondata.HeadPoseData
import com.facecapture.sdk.PipelineFaceTracker
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Lifecycle wrapper around the pinned VirtualFaceCapture PipelineFaceTracker.
 * The reference pipeline owns Camera2, YUV frame delivery, MNN inference,
 * 478 landmarks, ARKit-52 extraction, calibration and smoothing.
 */
class VirtualFaceCaptureController(
    context: Context,
    private val onFrame: (ARKitBlendShapes, HeadPoseData) -> Unit,
    private val onStatus: (String) -> Unit = {},
    private val onFps: (Float) -> Unit = {},
    private val onCalibration: (Boolean) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val tracker = PipelineFaceTracker(appContext)
    private val stopped = AtomicBoolean(false)
    private val initialized = AtomicBoolean(false)
    private val faceReported = AtomicBoolean(false)
    private val calibrationReported = AtomicBoolean(false)
    private val lastDeliveredFrameId = AtomicLong(-1L)
    private val frameDeliveryLock = Any()
    private val settings = Settings(appContext)
    @Volatile private var currentTrackingFps = 0f
    private val lastStableHeadPose = java.util.concurrent.atomic.AtomicReference<HeadPoseData?>(null)

    // Landmark presence below this value is too unreliable to drive an avatar.
    // Keep the last good pose rather than applying a guessed face/pose.
    private val minimumPresenceScore = 0.72f

    fun start() {
        if (stopped.get()) return
        main.post { onStatus("Inicializando VirtualFaceCapture…") }
        worker.execute {
            try {
                if (!tracker.hasPermission()) {
                    main.post { onStatus("Permissão da câmera não concedida") }
                    return@execute
                }
                if (!tracker.initialize()) {
                    main.post { onStatus("Falha ao inicializar MNN / face tracker") }
                    return@execute
                }
                initialized.set(true)

                // The SDK emits callbacks from independent coroutines, so
                // delivery order is not guaranteed. Use the atomic full-frame
                // result and discard stale/out-of-order or low-confidence frames.
                tracker.onFaceCaptureResult = { result ->
                    val shouldDeliver = synchronized(frameDeliveryLock) {
                        if (stopped.get() ||
                            result.frameId <= lastDeliveredFrameId.get() ||
                            result.presenceScore < minimumPresenceScore
                        ) {
                            false
                        } else {
                            lastDeliveredFrameId.set(result.frameId)
                            true
                        }
                    }
                    if (shouldDeliver) {
                        val deliveredPose = if (currentTrackingFps >= settings.minimumTrackingFps.toFloat()) {
                            result.relativeHeadPose.also { lastStableHeadPose.set(it) }
                        } else {
                            lastStableHeadPose.get() ?: HeadPoseData()
                        }
                        // Preserve responsive mouth/eye tracking while holding
                        // head motion whenever inference falls below the chosen FPS floor.
                        onFrame(result.blendShapes, deliveredPose)
                        if (faceReported.compareAndSet(false, true)) {
                            main.post { if (!stopped.get()) onStatus("Rosto detectado") }
                        }
                    }
                }
                tracker.onFpsUpdate = { fps ->
                    currentTrackingFps = fps.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
                    if (!stopped.get()) main.post { onFps(currentTrackingFps) }
                }
                tracker.onCalibrationStatusUpdate = { calibrating ->
                    if (!stopped.get()) main.post {
                        onCalibration(calibrating)
                        if (calibrating && calibrationReported.compareAndSet(false, true)) {
                            onStatus("Calibrando posição neutra…")
                        } else if (!calibrating && calibrationReported.getAndSet(false)) {
                            onStatus("Calibração concluída")
                        }
                    }
                }

                if (!stopped.get()) {
                    tracker.start()
                    main.post { if (!stopped.get()) onStatus("Câmera ativa; procurando rosto…") }
                } else {
                    tracker.release()
                    initialized.set(false)
                }
            } catch (error: Exception) {
                Log.e(TAG, "VirtualFaceCapture startup failed", error)
                main.post { onStatus("Erro no VirtualFaceCapture: ${error.javaClass.simpleName}") }
            }
        }
    }

    fun recalibrate() {
        if (stopped.get() || !initialized.get()) return
        worker.execute {
            runCatching { tracker.resetAdaptiveBaseline() }
                .onFailure { Log.e(TAG, "Could not reset face calibration", it) }
        }
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        lastDeliveredFrameId.set(-1L)
        lastStableHeadPose.set(null)
        currentTrackingFps = 0f
        if (initialized.get()) {
            runCatching { tracker.stop() }
                .onFailure { Log.e(TAG, "Could not stop VirtualFaceCapture camera immediately", it) }
        }
        worker.execute {
            runCatching {
                if (initialized.get()) tracker.release()
            }.onFailure { Log.e(TAG, "VirtualFaceCapture shutdown failed", it) }
            initialized.set(false)
            worker.shutdown()
            main.post {
                onFrame(ARKitBlendShapes(), HeadPoseData())
                onStatus("Rastreamento desligado")
                onFps(0f)
                onCalibration(false)
            }
        }
    }

    private companion object {
        const val TAG = "VirtualFaceCapture"
    }
}
