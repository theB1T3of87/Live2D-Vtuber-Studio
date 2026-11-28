package com.foxgirlsupremacy.companion

import com.example.commondata.ARKitBlendShapes
import com.example.commondata.HeadPoseData
import com.live2d.demo.JniBridgeJava
import kotlin.math.max
import kotlin.math.exp

/**
 * Maps VirtualFaceCapture's calibrated ARKit-52 output to Cubism parameters.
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

    private class SmoothValue {
        private var current = 0f
        private var initialized = false

        fun update(target: Float, deltaMs: Float, timeConstantMs: Float): Float {
            if (!initialized) {
                current = target
                initialized = true
                return current
            }
            val alpha = (1f - exp((-deltaMs.coerceIn(1f, 100f) / timeConstantMs.coerceAtLeast(1f)).toDouble()).toFloat())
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

    @Volatile private var smoothingStrength = 1f

    fun setSmoothingStrength(value: Float) {
        smoothingStrength = value.coerceIn(0.25f, 3f)
    }

    private val smoothPitch = SmoothValue()
    private val smoothYaw = SmoothValue()
    private val smoothRoll = SmoothValue()
    private val smoothMouthForm = SmoothValue()
    private val smoothMouthOpen = SmoothValue()
    private val smoothEyeLeft = SmoothValue()
    private val smoothEyeRight = SmoothValue()
    private val smoothGazeX = SmoothValue()
    private val smoothGazeY = SmoothValue()

    private var lastFrameNanos = 0L

    fun onFrame(blendShapes: ARKitBlendShapes, headPose: HeadPoseData) {
        val now = System.nanoTime()
        val deltaMs = if (lastFrameNanos == 0L) 16f
            else ((now - lastFrameNanos) / 1_000_000f).coerceIn(1f, 100f)
        lastFrameNanos = now
        val strength = smoothingStrength

        val smileEyeLeft = max(blendShapes.eyeSquintLeft, blendShapes.cheekSquintLeft * 0.55f).coerceIn(0f, 1f)
        val smileEyeRight = max(blendShapes.eyeSquintRight, blendShapes.cheekSquintRight * 0.55f).coerceIn(0f, 1f)
        val eyeLeftTarget = ((1f - blendShapes.eyeBlinkLeft) * (1f - smileEyeLeft * 0.22f)).coerceIn(0f, 1f)
        val eyeRightTarget = ((1f - blendShapes.eyeBlinkRight) * (1f - smileEyeRight * 0.22f)).coerceIn(0f, 1f)
        val mouthOpenTarget = blendShapes.jawOpen.coerceIn(0f, 1f)

        val smileMouth = ((blendShapes.mouthSmileLeft + blendShapes.mouthSmileRight) * 0.5f).coerceIn(0f, 1f)
        val frownMouth = ((blendShapes.mouthFrownLeft + blendShapes.mouthFrownRight) * 0.5f).coerceIn(0f, 1f)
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

        val pitchValue = smoothPitch.update(pitchTarget, deltaMs, 105f * strength)
        val yawValue = smoothYaw.update(yawTarget, deltaMs, 105f * strength)
        val rollValue = smoothRoll.update(rollTarget, deltaMs, 90f * strength)
        val eyeLeft = smoothEyeLeft.update(eyeLeftTarget, deltaMs, 45f * strength)
        val eyeRight = smoothEyeRight.update(eyeRightTarget, deltaMs, 45f * strength)
        val mouthForm = smoothMouthForm.update(mouthFormTarget, deltaMs, 65f * strength)
        val mouthOpen = smoothMouthOpen.update(mouthOpenTarget, deltaMs, 45f * strength)
        val gazeX = smoothGazeX.update(gazeXTarget, deltaMs, 75f * strength)
        val gazeY = smoothGazeY.update(gazeYTarget, deltaMs, 75f * strength)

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
