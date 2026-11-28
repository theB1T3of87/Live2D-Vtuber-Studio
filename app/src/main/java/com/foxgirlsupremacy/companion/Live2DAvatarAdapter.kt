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
    private val settings: Settings,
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
        private var current = 0f
        private var initialized = false

        fun update(target: Float, deltaMs: Float, smoothing: Float): Float {
            if (!initialized) {
                current = target
                initialized = true
                return current
            }
            val timeConstantMs = baseTimeConstantMs * smoothing.coerceIn(0f, 4f)
            if (timeConstantMs <= 0.01f) {
                current = target
                return current
            }
            val alpha = (1f - exp(-deltaMs.coerceIn(1f, 100f) / timeConstantMs))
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
        val mouthFormTarget = (smileMouth - frownMouth).coerceIn(-1f, 1f)

        val pitchTarget = -pitch.normalize(headPose.pitch)
        val yawTarget = -yaw.normalize(headPose.yaw)
        val rollTarget = roll.normalize(headPose.roll)

        val leftEyeX = blendShapes.eyeLookOutLeft - blendShapes.eyeLookInLeft
        val rightEyeX = blendShapes.eyeLookInRight - blendShapes.eyeLookOutRight
        val gazeXTarget = ((leftEyeX + rightEyeX) * 0.5f).coerceIn(-1f, 1f)
        val leftEyeY = blendShapes.eyeLookUpLeft - blendShapes.eyeLookDownLeft
        val rightEyeY = blendShapes.eyeLookUpRight - blendShapes.eyeLookDownRight
        val gazeYTarget = ((leftEyeY + rightEyeY) * 0.5f).coerceIn(-1f, 1f)

        // 50% keeps the original filter response. 0% is immediate; 100%
        // increases the filter time constant without touching tracking input.
        val overall = settings.smoothingOverall / 50f
        val headSmooth = overall * settings.smoothingHead / 50f
        val eyeSmooth = overall * settings.smoothingEyes / 50f
        val mouthSmooth = overall * settings.smoothingMouth / 50f
        val gazeSmooth = overall * settings.smoothingGaze / 50f

        val pitchValue = smoothPitch.update(pitchTarget, deltaMs, headSmooth)
        val yawValue = smoothYaw.update(yawTarget, deltaMs, headSmooth)
        val rollValue = smoothRoll.update(rollTarget, deltaMs, headSmooth)
        val eyeLeft = smoothEyeLeft.update(eyeLeftTarget, deltaMs, eyeSmooth)
        val eyeRight = smoothEyeRight.update(eyeRightTarget, deltaMs, eyeSmooth)
        val mouthForm = smoothMouthForm.update(mouthFormTarget, deltaMs, mouthSmooth)
        val mouthOpen = smoothMouthOpen.update(mouthOpenTarget, deltaMs, mouthSmooth)
        val gazeX = smoothGazeX.update(gazeXTarget, deltaMs, gazeSmooth)
        val gazeY = smoothGazeY.update(gazeYTarget, deltaMs, gazeSmooth)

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
