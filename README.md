# Live2D VTuber Studio

<p align="center">
  <strong>A native Android Live2D companion and face-tracking studio.</strong><br>
  Bring a Cubism avatar to your screen as a floating character, or test it in the built-in Studio.
</p>

<p align="center">
  <em>Created and maintained by <strong>Fox Girl Supremacy</strong></em><br>
  <em>Open-source application code · Android · Live2D Cubism · On-device face tracking</em>
</p>

> **Development build:** This repository is the current development workspace. Features and compatibility may change while the app is being tested. The final public release and official download page will be announced separately.

---

## Overview

**Live2D VTuber Studio** is an Android application for loading Live2D Cubism models, displaying them in a movable floating overlay, and driving their expressions and head movement with on-device facial tracking.

The project combines a native Android companion/overlay system with the Live2D Cubism renderer and the face-tracking pipeline from [VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN).

The app is designed around two main experiences:

- **Floating Companion:** keep a Live2D character visible above other Android apps, interact with it, and let it move around the screen.
- **Studio:** preview a model, activate or stop face tracking, check tracking status and FPS, recalibrate, and manually test supported model parameters.

This is an Android application. It is not a desktop VTubing program, a VTube Studio plugin, or a streaming/broadcasting service.

## Features

### Live2D models

- Import a model folder using Android's system file picker.
- Detect Cubism model configuration files (`.model3.json`) in the imported folder structure.
- Keep imported model files in the app's private storage.
- Choose between available bundled and imported models.
- Render models using the integrated Live2D Cubism renderer.
- Preview the selected model in the Studio and floating overlay.

**Model compatibility:** use a complete Live2D Cubism model package, including its `.model3.json`, MOC3, textures, physics, motions, expressions, and other referenced files. A model may not use every optional asset. Model creators' own terms still apply.

### Floating Companion

- Display the selected character above other apps using Android's overlay permission.
- Drag the character around the screen.
- Save and restore its last screen position.
- Adjust character size.
- Enable or disable companion mode.
- Enable or disable automatic wandering.
- Enable or disable interaction reactions.
- Use a long-press radial menu for companion actions.
- Enter and leave pet mode.
- Feed the character using the on-screen snack interaction.
- Trigger supported model motions and expressions.
- Play configured idle animations.

### Animation and interaction mapping

The app reads the motions and expressions available in the selected model and lets the user:

- Preview a motion or expression.
- Assign it to one or more companion actions.
- Configure a relative selection weight.
- Map animations to **Idle**, **Pet**, **Feed**, and **Talk** actions.

The available motions and expressions depend on the imported model.

### Face tracking

The active face-tracking pipeline is provided by **VirtualFaceCapture-MNN** and runs locally on the Android device.

Supported tracking signals include:

- Head rotation: pitch, yaw, and roll.
- Left and right eye blinking / openness.
- Eye gaze direction: horizontal and vertical.
- Mouth opening.
- Smile and frown expression signals.
- Smile-related eye narrowing.

The app maps these signals to supported Live2D Cubism parameters. The model must contain compatible parameter IDs for each movement to be visible.

The avatar adapter includes adaptive head-angle normalization and time-based smoothing for head movement, eye movement, gaze, and mouth signals. Smile-related eye narrowing is applied through the eye-open controls; it is not a separate, independently exposed eye-smile parameter.

### Studio

- Preview the currently selected Live2D model.
- Start and stop face tracking.
- View tracking status.
- View the reported tracking FPS.
- View calibration status.
- Recalibrate the neutral head-pose baseline.
- Manually test head angles X/Y/Z.
- Manually test left and right eye openness.
- Manually test mouth form and mouth opening.
- Manually test horizontal and vertical eye gaze.

The Studio is also useful for checking whether a model exposes the parameters required by the tracking adapter.

## Face-tracking pipeline

The current integration uses the following high-level flow:

```text
Android Camera2
      |
      v
VirtualFaceCapture-MNN
      |
      +--> MNN face detection
      +--> 478-point facial landmarks
      +--> Head-pose estimation and calibration
      +--> ARKit-52 blendshape signals
      |
      v
Live2DAvatarAdapter
      |
      +--> Adaptive head-angle normalization
      +--> Time-based smoothing
      +--> Cubism parameter mapping
      |
      v
VirtualFaceCapture Cubism renderer
      |
      +--> Floating Companion overlay
      +--> Studio preview
```

The overlay and Studio use the same integrated renderer implementation. Native Cubism operations are dispatched to the renderer's OpenGL thread.

For implementation details and the current parameter mapping, see [Face Tracking documentation](docs/FACE_TRACKING.md).

## Integrations and technologies

| Component | Role in this project |
|---|---|
| [VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN) | Integrated Android face-tracking pipeline, camera processing, facial landmarks, head pose, calibration, and ARKit-52 blendshape output. |
| [Alibaba MNN](https://github.com/alibaba/MNN) | Neural-network inference engine used by the upstream face-tracking project. |
| [Live2D Cubism SDK](https://www.live2d.com/en/sdk/) | Live2D model runtime, Cubism framework, and rendering integration. |
| [AndroidX](https://developer.android.com/jetpack/androidx) | Android compatibility and application support libraries. |
| [Material Components for Android](https://github.com/material-components/material-components-android) | Material UI components used in the native Android interface. |
| Android Camera2 / Android overlay APIs | Camera access and the floating character window. |
| OpenGL ES 2.0 | Native Live2D rendering surface. |

### Related upstream references

VirtualFaceCapture-MNN credits and draws on work from:

- [OpenSeeFace](https://github.com/emilianavt/OpenSeeFace) — reference for face-tracking post-processing approaches.
- [Google MediaPipe](https://github.com/google/mediapipe) — upstream project reference for the face-landmark approach.

**Important:** the active pipeline in this repository is VirtualFaceCapture-MNN. The app does not use the old MediaPipe Tasks Vision implementation as its active face-tracking engine.

## Device compatibility

| Requirement | Support |
|---|---|
| Platform | Android only |
| Minimum Android version | Android 8.0 (API 26) |
| CPU architecture | ARM64 (`arm64-v8a`) |
| Graphics | OpenGL ES 2.0-compatible device |
| Camera | Camera access required for face tracking |
| Floating character | Android “Display over other apps” permission required |
| Notifications | Notification permission may be required on Android 13 and newer |

The current Gradle configuration builds the application for **ARM64**. x86 and x86_64 devices/emulators are not included in the configured ABI filters.

### Not currently supported

- Windows, macOS, or Linux desktop.
- iOS or iPadOS.
- x86 / x86_64 Android builds.
- Direct streaming to Twitch, YouTube, or other platforms.
- A virtual webcam output for desktop streaming software.

A compatible Android device is required. Performance and tracking quality depend on the device's camera, processor, graphics hardware, lighting, and the selected Live2D model.

## Permissions

The app may request:

- **Camera:** required to run face tracking.
- **Display over other apps:** required to show the floating companion.
- **Notifications:** used for the persistent foreground-service notification on supported Android versions.

Face tracking is processed on-device. The app does not implement a cloud face-tracking service or upload a live camera feed to a project server. The integrated upstream tracker may write a debug frame to the app's private cache, as documented by the upstream project; Android can clear this cache.

## Build from source

### Requirements

- JDK 17
- Android SDK Platform 36
- Android NDK `28.2.13676358`
- Gradle wrapper 8.14.3
- CMake 3.22.1 (and any additional CMake version required by the pinned upstream modules)
- Git with submodule support

### Clone the repository

Clone with submodules enabled. The VirtualFaceCapture-MNN submodule is required for the face-tracking and Live2D integration.

```bash
git clone --recurse-submodules https://github.com/theB1T3of87/repo-final.git
cd repo-final
```

If the repository was cloned without submodules, initialize them with:

```bash
git submodule update --init --recursive
```

### Build a debug APK

On macOS or Linux:

```bash
./gradlew :app:assembleDebug
```

On Windows:

```bat
gradlew.bat :app:assembleDebug
```

The generated APK is normally located at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Open the project in Android Studio to inspect, build, or install it on a connected compatible Android device.

## Credits and acknowledgements

**Fox Girl Supremacy** is the creator and maintainer identity behind Live2D VTuber Studio. The application-specific code, Android interface, companion features, and integration work are developed as part of this project.

This project also builds on the work of other developers and organizations. Their software, SDKs, models, and licenses remain theirs.

| Project / creator | Contribution |
|---|---|
| **Fox Girl Supremacy** | Original application project, Android app development, interface, companion system, and integration work. |
| [Voine — VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN) | Upstream Android face-capture pipeline and integrated Live2D renderer reference. |
| [Alibaba — MNN](https://github.com/alibaba/MNN) | Neural-network inference engine used by VirtualFaceCapture-MNN. |
| [Live2D Inc.](https://www.live2d.com/) | Live2D Cubism SDK, Core, framework, and official sample resources. |
| [EmilianAvt — OpenSeeFace](https://github.com/emilianavt/OpenSeeFace) | Upstream reference acknowledged by VirtualFaceCapture-MNN. |
| [Google — MediaPipe](https://github.com/google/mediapipe) | Upstream reference acknowledged by VirtualFaceCapture-MNN; not the active runtime pipeline here. |

Thank you to the maintainers and contributors of these projects for making their work available.

### Third-party assets

The repository includes or references Live2D sample model assets, including the Hiyori sample. These assets are not original artwork from this application and remain subject to Live2D's applicable sample-data terms.

If you import a third-party model, you are responsible for complying with its creator's license and usage conditions.

## License

The application-authored source code is distributed under the [MIT License](LICENSE), except for third-party components, SDKs, sample assets, and files carrying their own license or copyright notices.

In particular:

- VirtualFaceCapture-MNN is distributed under its upstream [Apache License 2.0](https://github.com/Voine/VirtualFaceCapture-MNN/blob/main/LICENSE).
- Live2D Cubism SDK and Core are governed by Live2D's applicable [Open Software License Agreement](https://www.live2d.com/eula/live2d-open-software-license-agreement_en.html) and related SDK terms.
- MNN and all other third-party dependencies remain subject to their respective license terms.
- Sample models and imported Live2D content remain subject to their own usage permissions.

The MIT license for this repository does **not** replace or override third-party licenses. Review the original license and notice files before redistributing builds or bundled assets.

## Project status

This repository is an active development workspace. The feature set, supported models, device compatibility, and release process may change as testing continues.

The final repository will be prepared after development and validation are complete.

## Download

**Official download: coming soon.**

The official release link will be added here after the application is ready for public distribution. Until then, APKs produced from this development repository should be treated as development builds.

## Contributing and bug reports

Bug reports, compatibility feedback, and suggestions are welcome through the repository's [Issues](https://github.com/theB1T3of87/repo-final/issues).

When reporting a problem, include:

- Device model and Android version.
- Whether the issue occurs in Studio, the floating overlay, or both.
- The Live2D model being used (if relevant).
- Steps to reproduce the issue.
- Relevant build or runtime logs, if available.

---

<p align="center">
  Made with care for the Live2D and VTuber community.
</p>
