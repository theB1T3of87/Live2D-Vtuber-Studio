# Base repository audit and migration decisions

This document records what was reviewed and why each part was migrated, corrected, or intentionally excluded. The base repository is read-only; all changes are made in `repo-final`.

## Migrated application code

- Android activity, settings, model import, animation mapping, companion controller, radial menu and overlay service.
- Live2D renderer, JNI bridge and native Cubism application sources.
- Hiyori sample model metadata, motion data, model binary and branding.
- Android resources, manifest, Gradle configuration and model-download task.
- Face tracking controller and documentation.

Each file addition or correction is committed separately in the destination repository.

## Tracking architecture correction

The base contained two competing face-tracking paths:

- `OverlayService` instantiated `MnnFaceTrackingController`.
- The documented and maintained path was `FaceTrackingController`, using CameraX and MediaPipe Tasks Vision.

The experimental MNN/VirtualFaceCapture integration depended on a separate native integration tree and MNN submodule. It was not a reliable replacement for the MediaPipe Tasks Vision path, so it was excluded from the clean destination. The overlay now binds the MediaPipe controller to the `LifecycleService` lifecycle.

## Native rendering corrections

- Initialize EGL surface width and height before loading a Cubism model.
- Defer the first model load until `OnSurfaceChanged` supplies valid dimensions.
- Reject missing model settings and missing `.moc3` files before parsing.
- Skip missing or invalid textures instead of dereferencing null texture data.
- Guard motion, hit-test and draw operations when the model or renderer is unavailable.
- Release JNI local references after asset and file reads.
- Queue renderer commands received before the TextureView surface is ready.
- Log EGL initialization, swap and native render-thread failures instead of silently swallowing them.

## Build-system corrections

- Removed MNN source sets and native targets from the destination.
- Removed duplicate shader asset directories; the two required sprite shaders live in the app asset directory.
- Configured the Cubism Framework's OpenGL backend before adding its CMake project.
- Added a pinned asset-provisioning script. It downloads the SDK archive and copies the Hiyori sample textures from that archive. It does not clone the base repository.

## Intentionally excluded base content

- `tracking-integration/` and `ThirdParty/MNN/`: experimental MNN/VirtualFaceCapture integration, not used by the selected MediaPipe pipeline.
- `.github/workflows/import-flope.yml`: workflow that imports another project and can replace the working tree; unsafe for this migration.
- Nested `FoxGirlSupremacy/app/`: legacy application project, not the destination app.
- `cubismFramework/`: separate/unused module not included by the root Gradle settings.
- Stale status and handoff documents that describe older build arrangements; replaced with current project documentation.

The Live2D Native SDK and Hiyori sample assets retain Live2D's own license terms. The repository's MIT license does not override them.

## Validation status

The workflow has successfully provisioned the SDK archive and reached Gradle configuration. Earlier runs exposed and fixed duplicate shader assets and a missing Cubism OpenGL CMake variable. A clean build of the latest commit is still pending; no APK is being described as verified until that run succeeds.
