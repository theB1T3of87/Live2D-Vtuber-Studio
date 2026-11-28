package com.foxgirlsupremacy.companion

import android.content.Context
import android.graphics.PixelFormat
import android.util.Log
import android.view.View
import android.opengl.GLSurfaceView
import com.live2d.demo.JniBridgeJava
import com.live2d.demo.OverlayGLRenderer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** VirtualFaceCapture's GLSurfaceView/JNI rendering path hosted in WindowManager. */
class Live2DOverlayRenderer(
    private val appContext: Context,
    private val modelDir: String,
    private val modelJson: String,
    private val onReady: () -> Unit = {},
    private val onError: () -> Unit = {},
) : CharacterRenderer {
    private var surface: OverlaySurfaceView? = null

    override fun createView(context: Context): View {
        JniBridgeJava.SetContext(appContext.applicationContext)
        JniBridgeJava.setLive2DLoadInterface(object : JniBridgeJava.Live2DLoadInterface {
            override fun onLoadError() {
                Log.e(TAG, "Cubism model load failed; check model3.json, moc3 and PNG texture paths")
                onError()
            }
            override fun onLoadDone() {
                JniBridgeJava.nativeProjectManualEyeBall(true)
                JniBridgeJava.nativeBreath(true)
                onReady()
            }
            override fun onLoadOneMotion(motionGroup: String?, index: Int, motionName: String?) = Unit
            override fun onLoadOneExpression(expressionName: String?, index: Int) = Unit
        })
        return OverlaySurfaceView(context, modelDir, modelJson).also { surface = it }
    }

    override fun setState(state: CharacterState) {
        if (state == CharacterState.PET || state == CharacterState.EAT || state == CharacterState.TALK) {
            playMotion("TapBody", 0)
        }
    }

    override fun playMotion(group: String, index: Int) {
        surface?.queueEvent { JniBridgeJava.nativeApplyMotion(group, index) }
    }

    override fun playExpression(name: String) {
        surface?.queueEvent { JniBridgeJava.nativeApplyExpression(name) }
    }

    override fun setScale(scale: Float) = Unit
    override fun setAnimationsEnabled(enabled: Boolean) { surface?.queueEvent { JniBridgeJava.nativeBreath(enabled) } }
    override fun setFacing(facing: Int) { surface?.scaleX = if (facing < 0) -1f else 1f }
    override fun update(dtMillis: Long) = Unit

    override fun dispose() {
        surface?.stopCubism()
        surface = null
    }

    private class OverlaySurfaceView(context: Context, modelPath: String, modelJson: String) : GLSurfaceView(context) {
        private val stopped = AtomicBoolean(false)

        init {
            holder.setFormat(PixelFormat.TRANSLUCENT)
            setZOrderOnTop(true)
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(OverlayGLRenderer(modelPath, modelJson))
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }

        fun stopCubism() {
            if (!stopped.compareAndSet(false, true)) return
            if (isAttachedToWindow) {
                val latch = CountDownLatch(1)
                queueEvent {
                    try { JniBridgeJava.nativeOnStop(); JniBridgeJava.nativeOnDestroy() } finally { latch.countDown() }
                }
                try { latch.await(1200, TimeUnit.MILLISECONDS) }
                catch (e: InterruptedException) { Thread.currentThread().interrupt() }
            }
            onPause()
        }

        override fun onDetachedFromWindow() {
            stopCubism()
            super.onDetachedFromWindow()
        }
    }

    companion object { private const val TAG = "Live2DOverlayRenderer" }
}
