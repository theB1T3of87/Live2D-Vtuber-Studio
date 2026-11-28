package com.foxgirlsupremacy.companion

import com.example.commondata.ARKitBlendShapes
import com.example.commondata.HeadPoseData
import com.live2d.demo.JniBridgeJava
import kotlin.math.max

/**
 * Converts VirtualFaceCapture's ARKit blendshapes into stable Cubism inputs.
 * Eye closure uses hysteresis-like thresholds and asymmetric smoothing:
 * closing is quick, while reopening is deliberately steadier to avoid jitter.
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
            val safe = value.takeIf { it.isFinite() } ?: 0f
            samples++
            if (safe < 0f) negative += ((-safe) - negative) * adaptationRate
            else positive += (safe - positive) * adaptationRate

            val blend = (samples / 100f).coerceIn(0f, 1f)
            val negRange = max(minRange, defaultNegativeRange * (1f - blend) + negative * blend)
            val posRange = max(minRange, defaultPositiveRange * (1f - blend) + positive * blend)
            return if (safe < 0f) (safe / negRange).coerceIn(-1f, 0f)
            else (safe / posRange).coerceIn(0f, 1f)
        }

        fun reset() {
            negative = 0f
            positive = 0f
            samples = 0
        }
    }

    private val pitch = AdaptiveAngleNormalizer(20f, 40f, 10f)
    private val yaw = AdaptiveAngleNormalizer(45f, 45f, 15f)
    private val roll = AdaptiveAngleNormalizer(30f, 30f, 10f)

    @Volatile private var filteredLeftEye = 1f
    @Volatile private var filteredRightEye = 1f
    @Volatile private var filteredMouthOpen = 0f
    @Volatile private var filteredMouthForm = 0f

    private fun finiteUnit(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

    /**
     * MediaPipe/ARKit blink values are noisy around the open-eye baseline.
     * Ignore small fluctuations, reserve full closure for a clear blink, and
     * smooth the result so one bad frame cannot make the avatar wink.
     */
    private fun eyeOpenFromBlink(blinkValue: Float, wideValue: Float): Float {
        val blink = finiteUnit(blinkValue)
        val wide = finiteUnit(wideValue)
        val open = when {
            blink <= 0.22f -> 1f
            blink >= 0.78f -> 0f
            else -> (0.78f - blink) / (0.78f - 0.22f)
        }
        return max(open, wide * 0.25f).coerceIn(0f, 1f)
    }

    private fun smoothEye(previous: Float, target: Float): Float {
        val alpha = if (target < previous) 0.72f else 0.24f
        return (previous + (target - previous) * alpha).coerceIn(0f, 1f)
    }

    private fun smooth(previous: Float, target: Float, alpha: Float): Float =
        (previous + (target - previous) * alpha).let {
            if (it.isFinite()) it else target
        }

    fun onFrame(blendShapes: ARKitBlendShapes, headPose: HeadPoseData) {
        val leftTarget = eyeOpenFromBlink(blendShapes.eyeBlinkLeft, blendShapes.eyeWideLeft)
        val rightTarget = eyeOpenFromBlink(blendShapes.eyeBlinkRight, blendShapes.eyeWideRight)
        filteredLeftEye = smoothEye(filteredLeftEye, leftTarget)
        filteredRightEye = smoothEye(filteredRightEye, rightTarget)

        val smile = (finiteUnit(blendShapes.mouthSmileLeft) + finiteUnit(blendShapes.mouthSmileRight)) * 0.5f
        val frown = (finiteUnit(blendShapes.mouthFrownLeft) + finiteUnit(blendShapes.mouthFrownRight)) * 0.5f
        val dimple = (finiteUnit(blendShapes.mouthDimpleLeft) + finiteUnit(blendShapes.mouthDimpleRight)) * 0.5f
        val mouthFormTarget = ((smile - frown + dimple * 0.12f) * 2.0f).coerceIn(-1f, 1f)
        val mouthOpenTarget = (finiteUnit(blendShapes.jawOpen) * 1.25f).coerceIn(0f, 1f)
        filteredMouthForm = smooth(filteredMouthForm, mouthFormTarget, 0.38f)
        filteredMouthOpen = smooth(filteredMouthOpen, mouthOpenTarget, 0.42f)

        val pitchValue = -pitch.normalize(headPose.pitch)
        val yawValue = -yaw.normalize(headPose.yaw)
        val rollValue = roll.normalize(headPose.roll)

        val leftEyeX = blendShapes.eyeLookOutLeft - blendShapes.eyeLookInLeft
        val rightEyeX = blendShapes.eyeLookInRight - blendShapes.eyeLookOutRight
        val gazeX = ((leftEyeX + rightEyeX) * 0.5f).takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
        val leftEyeY = blendShapes.eyeLookUpLeft - blendShapes.eyeLookDownLeft
        val rightEyeY = blendShapes.eyeLookUpRight - blendShapes.eyeLookDownRight
        val gazeY = ((leftEyeY + rightEyeY) * 0.5f).takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f

        dispatchToGl {
            JniBridgeJava.nativeAutoBlinkEyes(false)
            JniBridgeJava.nativeProjectManualEyeBall(true)
            JniBridgeJava.nativeProjectEyeLOpen(filteredLeftEye)
            JniBridgeJava.nativeProjectEyeROpen(filteredRightEye)
            JniBridgeJava.nativeProjectMouthOpenY(filteredMouthOpen)
            JniBridgeJava.nativeProjectMouthForm(filteredMouthForm)
            JniBridgeJava.nativeModelEulerParameters(pitchValue, yawValue, rollValue)
            JniBridgeJava.nativeProjectEyeBallX(gazeX)
            JniBridgeJava.nativeProjectEyeBallY(gazeY)
        }
    }

    fun reset() {
        pitch.reset()
        yaw.reset()
        roll.reset()
        filteredLeftEye = 1f
        filteredRightEye = 1f
        filteredMouthOpen = 0f
        filteredMouthForm = 0f
    }
}
