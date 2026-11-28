package com.foxgirlsupremacy.companion

import com.example.commondata.ARKitBlendShapes
import com.example.commondata.HeadPoseData
import com.live2d.demo.JniBridgeJava
import kotlin.math.max
import kotlin.math.exp

/**
 * Maps VirtualFaceCapture's calibrated ARKit-52 output to the Cubism parameters
 * exposed by the VirtualFaceCapture Live2D module.
 *
 * Head angles use a time-based low-pass filter so motion stays smooth at
 * different camera frame rates. Facial expression values are filtered
 * separately to avoid adding excessive latency to blinking and talking.
 *
 * All native writes are dispatched onto the renderer's GL thread.
 */
class Live2DAvatarAdapter(
    private val dispatchToGl: (() -> Unit) -> Unit,
) {
    private class AdaptiveAngleNormalizer(
        private val defaultNegativeRange: Float,
        private val defaultPositiveRange: Float,
        private val minRange: Float,
        private val adaptationRate: Float = 0.1f,
    ) {
        private var negative = 0f
        private var positive = 0f
        private var samples = 0

        fun normalize(value: Float): Float {
            samples++
            if (value < 0f) negative += ((-value) - negative) * adaptationRate
            else positive += (value - positive) * adaptationRate

            val blend = (samples / 100f).coerceIn(0f, 1f)
            val negRange = max(minRange, defaultNegativeRange * (1f - blend) + negative * blend)
            val posRange = max(minRange, defaultPositiveRange * (1f - blend) + positive * blend)
            return if (value < 0f) (value / negRange).coerceIn(-1f, 0f)
            else (value / posRange).coerceIn(0f, 1f)
        }

        fun reset() {
            negative = 0f
            positive = 0f
            samples = 0
        }
    }

    private class SmoothValue(private val baseTimeConstantMs: Float) {
        @Volatile var multiplier: Float = 1f
        private var current = 0f
        private var initialized = false

        fun update(target: Float, deltaMs: Float): Float {
            if (!initialized) {
                current = target
                initialized = true
                return current
            }
            val alpha = (1f - exp((-deltaMs.coerceIn(1f, 100f) / (baseTimeConstantMs * multiplier.coerceIn(0.5f, 2f))).toDouble()).toFloat())
                .coerceIn(0f, 1f)
            current += (target - current) * alpha
            return current
        }

        fun reset() {
            current = 0f
            initialized = false
        }
    }

    private val pitch = AdaptiveAngleNormalizer(20f, 40f, 10f)
    private val yaw = AdaptiveAngleNormalizer(45f, 45f, 15f)
    private val roll = AdaptiveAngleNormalizer(30f, 30f, 10f)

    // A slightly longer time constant removes head jitter without making
    // intentional turns feel delayed.
    private val smoothPitch = SmoothValue(105f)
    private val smoothYaw = SmoothValue(105f)
    private val smoothRoll = SmoothValue(90f)

    private val smoothMouthForm = SmoothValue(65f)
    private val smoothMouthOpen = SmoothValue(45f)
    private val smoothEyeLeft = SmoothValue(45f)
    private val smoothEyeRight = SmoothValue(45f)
    private val smoothGazeX = SmoothValue(75f)
    private val smoothGazeY = SmoothValue(75f)

    private var lastFrameNanos = 0L

    /**
     * 0 = quicker response, 0.5 = original tuning, 1 = extra smooth motion.
     * The same multiplier is applied to all channels to preserve their relative
     * response times (blinks and mouth remain faster than head movement).
     */
    fun setSmoothing(amount: Float) {
        val multiplier = (0.5f + amount.coerceIn(0f, 1f) * 1.5f)
        listOf(
            smoothPitch, smoothYaw, smoothRoll,
            smoothMouthForm, smoothMouthOpen,
            smoothEyeLeft, smoothEyeRight, smoothGazeX, smoothGazeY,
        ).forEach { it.multiplier = multiplier }
    }

    fun onFrame(blendShapes: ARKitBlendShapes, headPose: HeadPoseData) {
        val now = System.nanoTime()
        val deltaMs = if (lastFrameNanos == 0L) 16f
            else ((now - lastFrameNanos) / 1_000_000f).coerceIn(1f, 100f)
        lastFrameNanos = now

        // Preserve blink tracking, while adding the natural eye narrowing
        // associated with a smile. The current JNI bridge exposes eye-open
        // controls rather than independent ParamEyeLSmile/ParamEyeRSmile IDs.
        val smileEyeLeft = max(
            blendShapes.eyeSquintLeft,
            blendShapes.cheekSquintLeft * 0.55f,
        ).coerceIn(0f, 1f)
        val smileEyeRight = max(
            blendShapes.eyeSquintRight,
            blendShapes.cheekSquintRight * 0.55f,
        ).coerceIn(0f, 1f)

        val eyeLeftTarget = (
            (1f - blendShapes.eyeBlinkLeft) * (1f - smileEyeLeft * 0.22f)
        ).coerceIn(0f, 1f)
        val eyeRightTarget = (
            (1f - blendShapes.eyeBlinkRight) * (1f - smileEyeRight * 0.22f)
        ).coerceIn(0f, 1f)

        val mouthOpenTarget = blendShapes.jawOpen.coerceIn(0f, 1f)

        // Positive smile drives the mouth-form parameter; frown remains
        // negative. Jaw opening stays on its own independent parameter.
        val smileMouth = (
            (blendShapes.mouthSmileLeft + blendShapes.mouthSmileRight) * 0.5f
        ).coerceIn(0f, 1f)
        val frownMouth = (
            (blendShapes.mouthFrownLeft + blendShapes.mouthFrownRight) * 0.5f
        ).coerceIn(0f, 1f)
        // Native Cubism bridge expects MouthForm in [0, 2], with 1 as neutral.
        // Its build-time patch forwards the positive half to dedicated smile IDs.
        val mouthFormTarget = (1f + smileMouth - frownMouth).coerceIn(0f, 2f)

        val pitchTarget = -pitch.normalize(headPose.pitch)
        val yawTarget = -yaw.normalize(headPose.yaw)
        val rollTarget = roll.normalize(headPose.roll)

        val leftEyeX = blendShapes.eyeLookOutLeft - blendShapes.eyeLookInLeft
        val rightEyeX = blendShapes.eyeLookInRight - blendShapes.eyeLookOutRight
        val gazeXTarget = ((leftEyeX + rightEyeX) * 0.5f).coerceIn(-1f, 1f)
        val leftEyeY = blendShapes.eyeLookUpLeft - blendShapes.eyeLookDownLeft
        val rightEyeY = blendShapes.eyeLookUpRight - blendShapes.eyeLookDownRight
        val gazeYTarget = ((leftEyeY + rightEyeY) * 0.5f).coerceIn(-1f, 1f)

        val pitchValue = smoothPitch.update(pitchTarget, deltaMs)
        val yawValue = smoothYaw.update(yawTarget, deltaMs)
        val rollValue = smoothRoll.update(rollTarget, deltaMs)
        val eyeLeft = smoothEyeLeft.update(eyeLeftTarget, deltaMs)
        val eyeRight = smoothEyeRight.update(eyeRightTarget, deltaMs)
        val mouthForm = smoothMouthForm.update(mouthFormTarget, deltaMs)
        val mouthOpen = smoothMouthOpen.update(mouthOpenTarget, deltaMs)
        val gazeX = smoothGazeX.update(gazeXTarget, deltaMs)
        val gazeY = smoothGazeY.update(gazeYTarget, deltaMs)

        dispatchToGl {
            JniBridgeJava.nativeAutoBlinkEyes(false)
            JniBridgeJava.nativeProjectManualEyeBall(true)
            JniBridgeJava.nativeProjectEyeLOpen(eyeLeft)
            JniBridgeJava.nativeProjectEyeROpen(eyeRight)
            JniBridgeJava.nativeProjectMouthOpenY(mouthOpen)
            JniBridgeJava.nativeProjectMouthForm(mouthForm)
            JniBridgeJava.nativeModelEulerParameters(pitchValue, yawValue, rollValue)
            JniBridgeJava.nativeProjectEyeBallX(gazeX)
            JniBridgeJava.nativeProjectEyeBallY(gazeY)
        }
    }

    fun reset() {
        pitch.reset()
        yaw.reset()
        roll.reset()
        smoothPitch.reset()
        smoothYaw.reset()
        smoothRoll.reset()
        smoothMouthForm.reset()
        smoothMouthOpen.reset()
        smoothEyeLeft.reset()
        smoothEyeRight.reset()
        smoothGazeX.reset()
        smoothGazeY.reset()
        lastFrameNanos = 0L
    }
}
