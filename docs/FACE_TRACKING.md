# Face tracking

## Active pipeline

`OverlayService.updateFaceTracking()` owns the tracker lifecycle. When the face-tracking preference is enabled and camera permission is granted, it creates `FaceTrackingController(this, this, ...)`.

The controller uses:

1. CameraX `ImageAnalysis` with the front camera.
2. MediaPipe Tasks Vision `FaceLandmarker` in `LIVE_STREAM` mode.
3. The `face_landmarker.task` model downloaded by `downloadFaceLandmarkerModel` and verified by SHA-256.
4. A smoothing and neutral-pose stage before values are sent to the renderer.
5. `Live2DRenderer.setFaceTrackingData()` and the JNI bridge.
6. `LAppModel::Update()`, which applies the camera values after Cubism motion and physics updates.

The MNN/VirtualFaceCapture experiment from the reference repository is intentionally not wired into this project. There is only one active camera pipeline.

## Signal mapping

| MediaPipe signal | Cubism parameter |
|---|---|
| Facial transformation matrix | `ParamAngleX`, `ParamAngleY`, `ParamAngleZ` |
| `eyeBlinkLeft`, `eyeBlinkRight` | `ParamEyeLOpen`, `ParamEyeROpen` |
| `eyeLook*` blendshapes | `ParamEyeBallX`, `ParamEyeBallY` |
| `jawOpen` | `ParamMouthOpenY` |
| `mouthSmile*`, `mouthFrown*` | `ParamMouthForm` |

A model must contain the corresponding parameter IDs for each movement to be visible. The native model loader logs when a conventional parameter ID is missing.

## Camera and lifecycle

- Frames are rotated upright and intentionally not mirrored before inference.
- `STRATEGY_KEEP_ONLY_LATEST` and an in-flight guard prevent stale-frame backlogs.
- The controller reports camera, detector and face-detection status to the overlay.
- Camera frames are processed locally.
- The service must be started while Android permits camera foreground-service access.

## Validation still required

The code path is connected, but successful compilation is not proof of working tracking. Test on the target Android phone with an imported model that exposes the conventional Cubism parameters. Verify head X/Y/Z, both eye blinks, gaze, mouth opening and mouth form independently. Record Logcat output if any signal remains static.
