# Live2D Vtuber Studio

Android app for rendering an imported Live2D Cubism model in a floating overlay, with optional front-camera face tracking and a dedicated Studio preview.

## Current architecture

- Kotlin Android app with a foreground floating-overlay service.
- VirtualFaceCapture-MNN, pinned as a Git submodule, for Camera2 YUV capture, MNN face detection, 478-point landmarks, calibrated head pose and ARKit-52 blendshapes.
- `Live2DAvatarAdapter` maps head pose, eye openness, gaze and mouth signals to Cubism parameters.
- The VirtualFaceCapture project's Live2D Cubism renderer is hosted through JNI and OpenGL ES 2. The same renderer is used by the overlay and Studio preview.
- Model import through Android's Storage Access Framework; imported model files are read from app-private storage.
- The Studio screen previews the selected model and provides tracking start/stop, FPS, calibration status, recalibration and manual parameter controls.

Frames are processed on-device and are not uploaded. The pinned upstream tracker currently writes its first input frame to the app's private cache directory for debugging; Android may clear this cache. Tracking status hints in the overlay are temporary; detailed FPS and parameter monitoring live in Studio.

## Build requirements

- JDK 17+
- Android SDK Platform 36
- Android NDK `28.2.13676358`
- CMake `3.18.1` and `3.22.1`
- Gradle 8.14.3

Clone with submodules enabled so both VirtualFaceCapture-MNN and its nested MNN dependency are checked out:

```sh
git clone --recurse-submodules https://github.com/theB1T3of87/repo-final.git
cd repo-final
gradle :app:assembleDebug
```

The GitHub Actions workflow builds the debug APK with the pinned submodules. The app build uses third-party components with their own licenses, including VirtualFaceCapture-MNN, MNN and Live2D Cubism. Their licenses and notices remain applicable; the repository's MIT license does not replace them.

## Face tracking

See [docs/FACE_TRACKING.md](docs/FACE_TRACKING.md) for the active pipeline, parameter mapping, lifecycle and validation notes.

## License

Application source code is licensed under the MIT License. Third-party SDKs, libraries and sample model assets retain their own licenses and terms.
