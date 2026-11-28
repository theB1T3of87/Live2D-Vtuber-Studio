package com.foxgirlsupremacy.companion

import com.example.commondata.ARKitBlendShapes
import com.example.commondata.HeadPoseData
import com.live2d.demo.JniBridgeJava
import kotlin.math.max

/**
 * Maps VirtualFaceCapture's calibrated ARKit-52 output to the Cubism parameters
 * exposed by the VirtualFaceCapture Live2D module.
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

    private val pitch = AdaptiveAngleNormalizer(20f, 40f, 10f)
    private val yaw = AdaptiveAngleNormalizer(45f, 45f, 15f)
    private val roll = AdaptiveAngleNormalizer(30f, 30f, 10f)

    fun onFrame(blendShapes: ARKitBlendShapes, headPose: HeadPoseData) {
        val eyeLeft = (1f - blendShapes.eyeBlinkLeft).coerceIn(0f, 1f)
        val eyeRight = (1f - blendShapes.eyeBlinkRight).coerceIn(0f, 1f)
        val mouthOpen = blendShapes.jawOpen.coerceIn(0f, 1f)
        val mouthForm = (
            (blendShapes.mouthSmileLeft + blendShapes.mouthSmileRight) * 0.5f -
                (blendShapes.mouthFrownLeft + blendShapes.mouthFrownRight) * 0.5f
            ).coerceIn(-1f, 1f)

        val pitchValue = -pitch.normalize(headPose.pitch)
        val yawValue = -yaw.normalize(headPose.yaw)
        val rollValue = roll.normalize(headPose.roll)

        val leftEyeX = blendShapes.eyeLookOutLeft - blendShapes.eyeLookInLeft
        val rightEyeX = blendShapes.eyeLookInRight - blendShapes.eyeLookOutRight
        val gazeX = ((leftEyeX + rightEyeX) * 0.5f).coerceIn(-1f, 1f)
        val leftEyeY = blendShapes.eyeLookUpLeft - blendShapes.eyeLookDownLeft
        val rightEyeY = blendShapes.eyeLookUpRight - blendShapes.eyeLookDownRight
        val gazeY = ((leftEyeY + rightEyeY) * 0.5f).coerceIn(-1f, 1f)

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
    }
}
