package com.foxgirlsupremacy.companion

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import com.example.commondata.ARKitBlendShapes
import com.example.commondata.HeadPoseData
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import com.live2d.demo.JniBridgeJava
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

/**
 * Overlay-capable host for the VirtualFaceCapture project's own Cubism renderer.
 * Model files are read through its JNI bridge from assets or the app's imported
 * model directory; the same view is used by the Studio preview and the overlay.
 */
class VirtualFaceCaptureRenderer(
    private val appContext: Context,
    private val modelDir: String,
    private val modelJson: String,
    private val onReady: () -> Unit = {},
    private val onError: () -> Unit = {},
) : CharacterRenderer {
    private val main = Handler(Looper.getMainLooper())
    private var surface: GLSurfaceView? = null
    private val disposed = AtomicBoolean(false)
    private var scale = 1f
    @Volatile private var targetRenderFps = 60
    private var animationsEnabled = true
    @Volatile private var faceTrackingActive = false
    @Volatile private var nativeStarted = false
    // Cubism's JNI bridge owns process-wide native singletons. Studio and the
    // floating overlay must never initialize them concurrently during Activity
    // transitions; the GL thread holds this lock for the full native lifetime.
    private var runtimeLockHeld = false
    private val avatarAdapter = Live2DAvatarAdapter(::postNative)

    override fun createView(context: Context): View {
        JniBridgeJava.SetContext(appContext.applicationContext)
        JniBridgeJava.setLive2DLoadInterface(object : JniBridgeJava.Live2DLoadInterface {
            override fun onLoadError() {
                Log.e(TAG, "VirtualFaceCapture Cubism model failed to load")
                main.post { if (!disposed.get()) onError() }
            }

            override fun onLoadDone() {
                Log.i(TAG, "VirtualFaceCapture Cubism model loaded")
                main.post { if (!disposed.get()) onReady() }
            }

            override fun onLoadOneMotion(motionGroup: String?, index: Int, motionName: String?) = Unit
            override fun onLoadOneExpression(expressionName: String?, index: Int) = Unit
        })

        return GLSurfaceView(context).apply {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            holder.setFormat(PixelFormat.TRANSLUCENT)
            // Keep the SurfaceView fully opaque as a view layer. Transparency
            // belongs to the GL pixels (clear alpha + Cubism texture alpha),
            // not to the Android view alpha; input/ghost-touch flags must not
            // dim the avatar surface.
            alpha = 1f
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setZOrderOnTop(true)
            setRenderer(object : GLSurfaceView.Renderer {
                override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                    try {
                        // Serialize the process-wide Cubism singleton across the
                        // Studio preview and overlay renderers. A new GL thread waits
                        // here until the previous renderer has completed native teardown.
                        if (!runtimeLockHeld) {
                            cubismRuntimeLock.lock()
                            runtimeLockHeld = true
                        }
                        // Build LAppView before Cubism initializes its GL shaders.
                        if (nativeStarted) {
                            JniBridgeJava.nativeOnStop()
                            nativeStarted = false
                        }
                        JniBridgeJava.nativeOnStart()
                        nativeStarted = true
                        JniBridgeJava.nativeOnSurfaceCreated()
                        JniBridgeJava.nativeAutoBlinkEyes(animationsEnabled && !faceTrackingActive)
                        JniBridgeJava.nativeProjectManualEyeBall(true)
                        JniBridgeJava.nativeBreath(animationsEnabled)
                        JniBridgeJava.nativeProjectScale(scale)
                        JniBridgeJava.nativeProjectChangeTo(modelDir, modelJson)
                    } catch (error: Exception) {
                        Log.e(TAG, "Could not initialize VirtualFaceCapture renderer", error)
                        main.post { if (!disposed.get()) onError() }
                    }
                }

                override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
                    runCatching { JniBridgeJava.nativeOnSurfaceChanged(width, height) }
                        .onFailure { Log.e(TAG, "Cubism surface resize failed", it) }
                }

                override fun onDrawFrame(gl: GL10?) {
                    runCatching { JniBridgeJava.nativeOnDrawFrame() }
                        .onFailure { Log.e(TAG, "Cubism frame render failed", it) }
                }
            })
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            this@VirtualFaceCaptureRenderer.surface = this
        }
    }

    fun setOverlayOpacity(opacity: Float) {
        val safeOpacity = opacity.coerceIn(0f, 1f)
        postNative { JniBridgeJava.nativeSetModelOpacity(safeOpacity) }
    }

    fun onFaceCaptureFrame(blendShapes: ARKitBlendShapes, headPose: HeadPoseData) {
        if (!disposed.get()) avatarAdapter.onFrame(blendShapes, headPose)
    }

    fun recalibrateAdapter() = avatarAdapter.reset()

    fun setTargetRenderFps(fps: Int) {
        // GLSurfaceView already follows the display's frame cadence. Avoid
        // skipping native Cubism frames here: doing so can stall motion/physics
        // updates on devices whose EGL callback cadence is irregular.
        targetRenderFps = fps.coerceIn(30, 60)
    }

    fun setTrackingSmoothing(amount: Float) {
        avatarAdapter.setSmoothing(amount)
    }

    fun setFaceTrackingActive(active: Boolean) {
        faceTrackingActive = active
        postNative {
            JniBridgeJava.nativeProjectManualEyeBall(active)
            JniBridgeJava.nativeAutoBlinkEyes(!active && animationsEnabled)
        }
    }

    fun setManualParameters(
        angleX: Float,
        angleY: Float,
        angleZ: Float,
        eyeLeft: Float,
        eyeRight: Float,
        mouthForm: Float,
        mouthOpen: Float,
        gazeX: Float,
        gazeY: Float,
    ) {
        postNative {
            JniBridgeJava.nativeAutoBlinkEyes(false)
            JniBridgeJava.nativeProjectManualEyeBall(true)
            JniBridgeJava.nativeModelEulerParameters(angleX, angleY, angleZ)
            JniBridgeJava.nativeProjectEyeLOpen(eyeLeft.coerceIn(0f, 1f))
            JniBridgeJava.nativeProjectEyeROpen(eyeRight.coerceIn(0f, 1f))
            JniBridgeJava.nativeProjectMouthForm(mouthForm.coerceIn(-1f, 1f))
            JniBridgeJava.nativeProjectMouthOpenY(mouthOpen.coerceIn(0f, 1f))
            JniBridgeJava.nativeProjectEyeBallX(gazeX.coerceIn(-1f, 1f))
            JniBridgeJava.nativeProjectEyeBallY(gazeY.coerceIn(-1f, 1f))
        }
    }

    override fun setState(state: CharacterState) {
        if (state == CharacterState.PET || state == CharacterState.EAT || state == CharacterState.TALK) {
            playMotion("TapBody", 0)
        }
    }

    override fun playMotion(group: String, index: Int) {
        postNative { JniBridgeJava.nativeApplyMotion(group, index) }
    }

    override fun playExpression(name: String) {
        postNative { JniBridgeJava.nativeApplyExpression(name) }
    }

    override fun setScale(scale: Float) {
        this.scale = scale
        postNative { JniBridgeJava.nativeProjectScale(scale) }
    }

    override fun setAnimationsEnabled(enabled: Boolean) {
        animationsEnabled = enabled
        postNative {
            JniBridgeJava.nativeBreath(enabled)
            JniBridgeJava.nativeAutoBlinkEyes(enabled && !faceTrackingActive)
        }
    }

    override fun setFacing(facing: Int) = Unit
    override fun update(dtMillis: Long) = Unit

    fun onResume() {
        surface?.onResume()
    }

    fun onPause() {
        surface?.onPause()
    }

    override fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        surface?.let { view ->
            val released = CountDownLatch(1)
            try {
                // onPause() may have stopped the GL thread before onDestroy().
                // Resume briefly so the queued native teardown can run on its owner thread.
                view.onResume()
                view.queueEvent {
                    try {
                        if (nativeStarted) {
                            runCatching { JniBridgeJava.nativeOnStop() }
                            nativeStarted = false
                            runCatching { JniBridgeJava.nativeOnDestroy() }
                        }
                    } finally {
                        if (runtimeLockHeld) {
                            runtimeLockHeld = false
                            cubismRuntimeLock.unlock()
                        }
                        released.countDown()
                    }
                }
                view.requestRender()
                if (!released.await(1200L, TimeUnit.MILLISECONDS)) {
                    Log.w(TAG, "Timed out waiting for Cubism GL teardown")
                }
            } catch (error: Exception) {
                Log.w(TAG, "Renderer teardown was incomplete", error)
            } finally {
                view.onPause()
            }
        }
        surface = null
        JniBridgeJava.setLive2DLoadInterface(null)
    }

    private fun postNative(action: () -> Unit) {
        val active = surface ?: return
        if (disposed.get()) return
        runCatching { active.queueEvent { if (!disposed.get()) action() } }
            .onFailure { Log.e(TAG, "Could not queue Cubism command", it) }
    }

    private companion object {
        const val TAG = "VirtualFaceCaptureRenderer"
        val cubismRuntimeLock = ReentrantLock(true)
    }
}
