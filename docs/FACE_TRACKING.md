# Face tracking

## Active pipeline

`OverlayService.updateFaceTracking()` creates `VirtualFaceCaptureController` when the face-tracking preference is enabled and camera permission is granted. The controller wraps the pinned `PipelineFaceTracker` from the VirtualFaceCapture-MNN submodule.

The active data path is:

`Camera2 → direct YUV frames → MNN face detection → MNN 478-point landmarks → ARKit-52 blendshapes + calibrated head pose → Live2DAvatarAdapter → JNI → Cubism renderer`

The pipeline owns its Camera2 camera, YUV processing stages, inference workers, calibration and FPS reporting. It is not using the former CameraX / MediaPipe implementation.

## Signal mapping

| VirtualFaceCapture signal | Cubism parameter |
|---|---|
| Relative calibrated head pitch / yaw / roll | `ParamAngleX`, `ParamAngleY`, `ParamAngleZ` |
| `eyeBlinkLeft`, `eyeBlinkRight` | `ParamEyeLOpen`, `ParamEyeROpen` |
| `eyeLookIn/Out/Up/Down*` | `ParamEyeBallX`, `ParamEyeBallY` |
| `jawOpen` | `ParamMouthOpenY` |
| `mouthSmile*`, `mouthFrown*` | `ParamMouthForm` |

`Live2DAvatarAdapter` normalizes the three head-angle axes and dispatches native parameter updates onto the renderer's GL thread. The model must expose the corresponding Cubism parameter IDs for each movement to be visible.

## Renderer and lifecycle

- `VirtualFaceCaptureRenderer` hosts the Live2D renderer from the same pinned reference project.
- The native `LAppView` is created before Cubism initializes its OpenGL shaders; this avoids the initialization-order issue in the reference demo's activity wrapper.
- The model is loaded through the reference JNI bridge from the app's `live2d` assets or from imported model files in app-private storage.
- The same renderer implementation is used by the floating overlay and `StudioActivity`.
- The Studio preview can start and stop tracking, display FPS and calibration state, recalibrate the neutral pose, and manually test head, eye, mouth and gaze parameters.
- Frames are processed on-device and are not uploaded. The pinned upstream pipeline currently saves its first input frame in the app-private cache directory for debugging; Android may clear that cache.

## Validation

The debug APK has passed the GitHub Actions `:app:assembleDebug` build. This confirms Kotlin and native compilation, not device-level behavior. On the target Android phone, still verify:

1. The selected or imported model appears in Studio and in the floating overlay.
2. The overlay remains transparent and does not block touches outside the character.
3. Camera permission, Camera2 startup and MNN inference work on-device.
4. Head X/Y/Z, eye blinks, gaze, mouth opening and mouth form move the expected model parameters.
5. Stopping Studio or the overlay releases the camera and native renderer cleanly.
