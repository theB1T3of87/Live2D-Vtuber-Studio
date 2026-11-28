package com.foxgirlsupremacy.companion

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.GLES20
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.util.Log
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.locks.LockSupport

private const val FRAME_INTERVAL_NS = 16_666_667L
private const val FPS_LOG_INTERVAL_NS = 5_000_000_000L
private const val RENDER_TAG = "Live2DRenderer"
private const val MOTION_PRIORITY = 3

/** TextureView/EGL host for the Live2D Native SDK renderer. */
class Live2DRenderer(
    private val appContext: Context,
    private val modelDir: String,
    private val modelJson: String,
    private val onReady: () -> Unit = {},
) : CharacterRenderer {
    private var view: NativeTextureView? = null

    override fun createView(context: Context): View {
        NativeCubismBridge.configure(appContext, modelDir, modelJson)
        return NativeTextureView(context, onReady).also { view = it }
    }

    override fun setState(state: CharacterState) {
        if (state == CharacterState.PET || state == CharacterState.EAT || state == CharacterState.TALK) {
            view?.postNative { NativeCubismBridge.nativePlayMotion("TapBody", 0) }
        }
    }

    override fun playMotion(group: String, index: Int) {
        view?.postNative { NativeCubismBridge.nativePlayMotion(group, index) }
    }

    override fun playExpression(name: String) {
        view?.postNative { NativeCubismBridge.nativeSetExpression(name) }
    }

    fun setFaceTrackingData(data: FaceTrackingData?) {
        if (data == null) {
            NativeCubismBridge.nativeSetFaceTrackingData(false, 0f, 0f, 0f, 1f, 1f, 0f, 0f, 0f, 0f)
        } else {
            NativeCubismBridge.nativeSetFaceTrackingData(
                true, data.angleX, data.angleY, data.angleZ,
                data.eyeLOpen, data.eyeROpen, data.mouthForm, data.mouthOpen, data.gazeX, data.gazeY,
            )
        }
    }

    override fun setScale(scale: Float) = Unit
    override fun setAnimationsEnabled(enabled: Boolean) = Unit
    override fun setFacing(facing: Int) = Unit
    override fun update(dtMillis: Long) = Unit

    override fun dispose() {
        view?.stop()
        view = null
    }

    private class NativeTextureView(context: Context, private val onReady: () -> Unit) : TextureView(context), TextureView.SurfaceTextureListener {
        private var renderThread: NativeRenderThread? = null
        private val pendingCommands = ConcurrentLinkedQueue<() -> Unit>()
        private val threadLock = Any()

        init {
            isOpaque = false
            surfaceTextureListener = this
        }

        fun postNative(action: () -> Unit) {
            synchronized(threadLock) {
                val activeThread = renderThread
                if (activeThread == null) pendingCommands.add(action) else activeThread.post(action)
            }
        }

        fun stop() {
            val activeThread = synchronized(threadLock) {
                val current = renderThread
                renderThread = null
                pendingCommands.clear()
                current
            }
            activeThread?.shutdown()
        }

        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            val newThread = NativeRenderThread(surface, width, height, onReady)
            synchronized(threadLock) {
                renderThread = newThread
                while (true) {
                    val command = pendingCommands.poll() ?: break
                    newThread.post(command)
                }
            }
            newThread.start()
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
            synchronized(threadLock) { renderThread }?.resize(width, height)
        }

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
            stop()
            return true
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    }

    private class NativeRenderThread(
        private val texture: SurfaceTexture,
        width: Int,
        height: Int,
        private val onReady: () -> Unit,
    ) : Thread("Fox-Cubism-GL") {
        @Volatile private var running = true
        @Volatile private var targetWidth = width
        @Volatile private var targetHeight = height
        @Volatile private var resizePending = true
        private val commands = ConcurrentLinkedQueue<() -> Unit>()
        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var context: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var androidSurface: Surface? = null

        fun post(action: () -> Unit) { commands.add(action) }
        fun resize(width: Int, height: Int) {
            targetWidth = width; targetHeight = height; resizePending = true
        }
        fun shutdown() {
            running = false
            interrupt()
            try { join(1500) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }

        override fun run() {
            if (!initEgl()) {
                Log.e(RENDER_TAG, "EGL initialization failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
                releaseEgl()
                return
            }

            var nativeStarted = false
            try {
                NativeCubismBridge.nativeOnStart()
                nativeStarted = true
                NativeCubismBridge.nativeOnSurfaceCreated()
                NativeCubismBridge.nativeOnSurfaceChanged(targetWidth, targetHeight)

                var modelReadyReported = false
                var nextFrameNs = System.nanoTime()
                var fpsWindowStartNs = nextFrameNs
                var framesInWindow = 0
                var accumulatedFrameNs = 0L
                while (running) {
                    val frameStartNs = System.nanoTime()
                    while (true) (commands.poll() ?: break).invoke()
                    if (resizePending && targetWidth > 0 && targetHeight > 0) {
                        NativeCubismBridge.nativeOnSurfaceChanged(targetWidth, targetHeight)
                        resizePending = false
                    }
                    GLES20.glViewport(0, 0, targetWidth, targetHeight)
                    GLES20.glClearColor(0f, 0f, 0f, 0f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
                    NativeCubismBridge.nativeOnDrawFrame()
                    if (!EGL14.eglSwapBuffers(display, eglSurface)) {
                        throw IllegalStateException("eglSwapBuffers failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
                    }
                    if (!modelReadyReported && NativeCubismBridge.nativeIsModelLoaded()) {
                        modelReadyReported = true
                        onReady()
                        Log.i(RENDER_TAG, "Cubism renderer is initialized and a frame was presented")
                    }
                    val frameEndNs = System.nanoTime()

                    framesInWindow++
                    accumulatedFrameNs += frameEndNs - frameStartNs
                    if (frameEndNs - fpsWindowStartNs >= FPS_LOG_INTERVAL_NS) {
                        val elapsedSeconds = (frameEndNs - fpsWindowStartNs) / 1_000_000_000.0
                        val fps = framesInWindow / elapsedSeconds
                        val averageFrameMs = accumulatedFrameNs / framesInWindow / 1_000_000.0
                        Log.i(RENDER_TAG, "Cubism render: %.1f FPS, average draw+swap %.2f ms".format(fps, averageFrameMs))
                        fpsWindowStartNs = frameEndNs
                        framesInWindow = 0
                        accumulatedFrameNs = 0L
                    }

                    nextFrameNs += FRAME_INTERVAL_NS
                    val remainingNs = nextFrameNs - System.nanoTime()
                    if (remainingNs > 0L) {
                        LockSupport.parkNanos(remainingNs)
                    } else if (-remainingNs >= FRAME_INTERVAL_NS) {
                        nextFrameNs = System.nanoTime()
                    }
                    if (Thread.interrupted() && !running) break
                }
            } catch (error: Throwable) {
                Log.e(RENDER_TAG, "Native Cubism render thread failed", error)
            } finally {
                if (nativeStarted) {
                    runCatching { NativeCubismBridge.nativeOnStop() }
                    runCatching { NativeCubismBridge.nativeOnDestroy() }
                }
                // Balance AttachCurrentThread() used by JNI asset callbacks.
                runCatching { NativeCubismBridge.nativeDetachCurrentThread() }
                releaseEgl()
            }
        }

        private fun initEgl(): Boolean {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return false
            val versions = IntArray(2)
            if (!EGL14.eglInitialize(display, versions, 0, versions, 1)) return false
            val attributes = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) || count[0] == 0) return false
            val contextAttributes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            val config = configs[0] ?: return false
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttributes, 0)
            if (context == EGL14.EGL_NO_CONTEXT) {
                Log.e(RENDER_TAG, "eglCreateContext failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
                return false
            }
            androidSurface = Surface(texture)
            eglSurface = EGL14.eglCreateWindowSurface(display, config, androidSurface, intArrayOf(EGL14.EGL_NONE), 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) {
                Log.e(RENDER_TAG, "eglCreateWindowSurface failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
                return false
            }
            if (!EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
                Log.e(RENDER_TAG, "eglMakeCurrent failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
                return false
            }
            if (!EGL14.eglSwapInterval(display, 1)) {
                Log.w(RENDER_TAG, "eglSwapInterval(1) rejected: 0x${Integer.toHexString(EGL14.eglGetError())}")
            }
            GLES20.glViewport(0, 0, targetWidth, targetHeight)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            Log.i(RENDER_TAG, "EGL ready: ${versions[0]}.${versions[1]}, surface=${targetWidth}x${targetHeight}")
            return true
        }

        private fun releaseEgl() {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
            display = EGL14.EGL_NO_DISPLAY
            context = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
            androidSurface?.release()
            androidSurface = null
        }
    }
}
