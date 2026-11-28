package com.foxgirlsupremacy.companion

import com.example.commondata.ARKitBlendShapes
import com.example.commondata.HeadPoseData
import com.live2d.demo.JniBridgeJava
import kotlin.math.max
import kotlin.math.exp
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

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
    private val smoothPitch = SmoothValue(82f)
    private val smoothYaw = SmoothValue(82f)
    private val smoothRoll = SmoothValue(72f)

    private val smoothMouthForm = SmoothValue(48f)
    private val smoothMouthOpen = SmoothValue(72f)
    private val smoothEyeLeft = SmoothValue(36f)
    private val smoothEyeRight = SmoothValue(36f)
    private val smoothGazeX = SmoothValue(52f)
    private val smoothGazeY = SmoothValue(52f)

    private var lastFrameNanos = 0L

    // Reject implausible one-frame pose jumps before normalization. The upstream
    // landmark pipeline can briefly reuse a stale face box and emit a bad pose.
    private var lastPitchRaw = 0f
    private var lastYawRaw = 0f
    private var lastRollRaw = 0f
    private var hasStablePose = false

    // Jaw tracking uses hysteresis + a short confirmation window so a single
    // noisy ARKit sample cannot make a closed mouth pop open.
    private var mouthIsOpen = false
    private var mouthOpenConfirmFrames = 0
    private var mouthClosedConfirmFrames = 0

    // Keep only the newest face sample while the GL thread is busy.
    // Camera inference can run faster than Cubism rendering; queueing every
    // sample creates an ever-growing backlog and makes the avatar lag/jitter.
    private data class NativeFrame(
        val eyeLeft: Float,
        val eyeRight: Float,
        val mouthForm: Float,
        val mouthOpen: Float,
        val pitch: Float,
        val yaw: Float,
        val roll: Float,
        val gazeX: Float,
        val gazeY: Float,
    )

    private val latestNativeFrame = AtomicReference<NativeFrame?>(null)
    private val nativeDispatchPending = AtomicBoolean(false)

    /**
     * 0 = quicker response, 0.5 = original tuning, 1 = extra smooth motion.
     * The same multiplier is applied to all channels to preserve their relative
     * response times (blinks and mouth remain faster than head movement).
     */
    fun setSmoothing(amount: Float) {
        // Keep enough filtering to suppress sensor noise without making the
        // avatar feel delayed. The default 0.5 setting is close to 1x response.
        val multiplier = (0.65f + amount.coerceIn(0f, 1f) * 0.9f)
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

        // Never let NaN/Infinity or corrupt camera output reach JNI.
        if (!headPose.pitch.isFinite() || !headPose.yaw.isFinite() ||
            !headPose.roll.isFinite() || !blendShapes.jawOpen.isFinite()
        ) return

        fun limitStep(target: Float, previous: Float): Float {
            val maxStep = (deltaMs * 0.14f).coerceAtLeast(0.8f) // 140 deg/sec
            return previous + (target - previous).coerceIn(-maxStep, maxStep)
        }

        val stablePitch = if (!hasStablePose) headPose.pitch else limitStep(headPose.pitch, lastPitchRaw)
        val stableYaw = if (!hasStablePose) headPose.yaw else limitStep(headPose.yaw, lastYawRaw)
        val stableRoll = if (!hasStablePose) headPose.roll else limitStep(headPose.roll, lastRollRaw)
        lastPitchRaw = stablePitch
        lastYawRaw = stableYaw
        lastRollRaw = stableRoll
        hasStablePose = true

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

        // The tracker can report tiny jaw values while the mouth is closed.
        // Ignore that sensor noise, then preserve the full expressive range.
        val rawMouthOpen = blendShapes.jawOpen.coerceIn(0f, 1f)
        if (!mouthIsOpen) {
            mouthClosedConfirmFrames = 0
            mouthOpenConfirmFrames = if (rawMouthOpen >= 0.16f) mouthOpenConfirmFrames + 1 else 0
            if (mouthOpenConfirmFrames >= 2) {
                mouthIsOpen = true
                mouthOpenConfirmFrames = 0
            }
        } else {
            mouthOpenConfirmFrames = 0
            mouthClosedConfirmFrames = if (rawMouthOpen <= 0.095f) mouthClosedConfirmFrames + 1 else 0
            if (mouthClosedConfirmFrames >= 2) {
                mouthIsOpen = false
                mouthClosedConfirmFrames = 0
            }
        }
        val mouthOpenTarget = if (!mouthIsOpen) 0f
            else ((rawMouthOpen - 0.095f) / 0.905f).coerceIn(0f, 1f)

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

        // Small pose fluctuations around the neutral position are camera
        // noise, not intentional movement. A compact dead zone removes jitter.
        fun stabilizedAngle(value: Float): Float =
            if (kotlin.math.abs(value) < 1.6f) 0f
            else value - kotlin.math.sign(value) * 1.6f

        val pitchTarget = -pitch.normalize(stabilizedAngle(stablePitch))
        val yawTarget = -yaw.normalize(stabilizedAngle(stableYaw))
        val rollTarget = roll.normalize(stabilizedAngle(stableRoll))

        val leftEyeX = blendShapes.eyeLookOutLeft - blendShapes.eyeLookInLeft
        val rightEyeX = blendShapes.eyeLookInRight - blendShapes.eyeLookOutRight
        val rawGazeX = ((leftEyeX + rightEyeX) * 0.5f).coerceIn(-1f, 1f)
        val leftEyeY = blendShapes.eyeLookUpLeft - blendShapes.eyeLookDownLeft
        val rightEyeY = blendShapes.eyeLookUpRight - blendShapes.eyeLookDownRight
        val rawGazeY = ((leftEyeY + rightEyeY) * 0.5f).coerceIn(-1f, 1f)
        val gazeXTarget = if (kotlin.math.abs(rawGazeX) < 0.045f) 0f else rawGazeX
        val gazeYTarget = if (kotlin.math.abs(rawGazeY) < 0.045f) 0f else rawGazeY

        val pitchValue = smoothPitch.update(pitchTarget, deltaMs)
        val yawValue = smoothYaw.update(yawTarget, deltaMs)
        val rollValue = smoothRoll.update(rollTarget, deltaMs)
        val eyeLeft = smoothEyeLeft.update(eyeLeftTarget, deltaMs)
        val eyeRight = smoothEyeRight.update(eyeRightTarget, deltaMs)
        val mouthForm = smoothMouthForm.update(mouthFormTarget, deltaMs)
        val mouthOpen = smoothMouthOpen.update(mouthOpenTarget, deltaMs)
        val gazeX = smoothGazeX.update(gazeXTarget, deltaMs)
        val gazeY = smoothGazeY.update(gazeYTarget, deltaMs)

        latestNativeFrame.set(
            NativeFrame(
                eyeLeft, eyeRight, mouthForm, mouthOpen,
                pitchValue, yawValue, rollValue, gazeX, gazeY,
            ),
        )
        scheduleNativeFrameDispatch()
    }

    private fun scheduleNativeFrameDispatch() {
        if (!nativeDispatchPending.compareAndSet(false, true)) return

        dispatchToGl {
            val frame = latestNativeFrame.getAndSet(null)
            if (frame != null) {
                JniBridgeJava.nativeAutoBlinkEyes(false)
                JniBridgeJava.nativeProjectManualEyeBall(true)
                JniBridgeJava.nativeProjectEyeLOpen(frame.eyeLeft)
                JniBridgeJava.nativeProjectEyeROpen(frame.eyeRight)
                JniBridgeJava.nativeProjectMouthOpenY(frame.mouthOpen)
                JniBridgeJava.nativeProjectMouthForm(frame.mouthForm)
                JniBridgeJava.nativeModelEulerParameters(frame.pitch, frame.yaw, frame.roll)
                JniBridgeJava.nativeProjectEyeBallX(frame.gazeX)
                JniBridgeJava.nativeProjectEyeBallY(frame.gazeY)
            }

            nativeDispatchPending.set(false)
            // A newer camera sample may have arrived during the GL update.
            // Schedule exactly one more update, never one per camera frame.
            if (latestNativeFrame.get() != null) scheduleNativeFrameDispatch()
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
        lastPitchRaw = 0f
        lastYawRaw = 0f
        lastRollRaw = 0f
        hasStablePose = false
        mouthIsOpen = false
        mouthOpenConfirmFrames = 0
        mouthClosedConfirmFrames = 0
    }
}
