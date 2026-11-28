# Live2D Vtuber Studio

Android app for rendering an imported Live2D Cubism model in a floating overlay, with optional front-camera face tracking.

## Current architecture

- Kotlin Android app and a foreground overlay service.
- Live2D Cubism Native 5 R5 renderer through JNI and OpenGL ES 2.
- Model import through Android's Storage Access Framework.
- MediaPipe Face Landmarker in CameraX `LIVE_STREAM` mode for local face tracking.
- Face pose, eye openness, gaze and mouth values are passed to Cubism after motion and physics updates.
- The experimental MNN/VirtualFaceCapture integration from the reference repository is intentionally not included in this clean migration.

Camera frames are processed locally and are not saved or uploaded by the app.

## Build requirements

- JDK 17+
- Android SDK Platform 35
- Android NDK `26.3.11579264`
- CMake `3.22.1`
- Gradle 8.14.3
- Live2D Cubism SDK for Native 5 R5, supplied separately under its own license.

Place the licensed SDK folder at the repository root as:

`CubismSdkForNative-5-r.5/`

Run `bash scripts/provision-build-assets.sh` before a local build. It downloads the licensed SDK archive and the two Hiyori sample textures from a pinned revision of `repo-base`; it downloads only those files and never clones the base repository.

Then open the project in Android Studio and build the `:app:assembleDebug` task, or run:

```sh
gradle :app:assembleDebug
```

The SDK is a third-party dependency and is not covered by this repository's MIT license. Keep its license and notice files with the SDK.

## Face tracking

The service starts `FaceTrackingController` directly and binds CameraX to the service lifecycle. The experimental MNN controller is deliberately excluded to avoid having two competing camera pipelines.

See [docs/FACE_TRACKING.md](docs/FACE_TRACKING.md) for the data path and current validation notes.

## License

Application source code is licensed under the MIT License. Third-party SDKs and sample model assets retain their own licenses and terms.
