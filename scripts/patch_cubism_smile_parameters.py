#!/usr/bin/env python3
"""Apply a deterministic patch to the pinned VirtualFaceCapture Cubism bridge."""
from pathlib import Path

source = Path("third_party/VirtualFaceCapture/Live2D/src/main/cpp/LAppModel.cpp")
text = source.read_text(encoding="utf-8")

marker = "    _model->AddParameterValue(_idParamMouthForm, modelParameters.mouthForm - 1.0f);"
patch_marker = "// Dedicated smile channels for models that define these standard/custom IDs."

if patch_marker not in text:
    if marker not in text:
        raise SystemExit("Could not find the expected Cubism MouthForm mapping; refusing to patch an unknown source revision.")
    replacement = marker + """

    // Dedicated smile channels for models that define these standard/custom IDs.
    // Keep mouth opening independent; smile is driven by the positive MouthForm range.
    const csmFloat32 smileValue = modelParameters.mouthForm > 1.0f
        ? (modelParameters.mouthForm - 1.0f > 1.0f ? 1.0f : modelParameters.mouthForm - 1.0f)
        : 0.0f;
    CubismIdManager* idManager = CubismFramework::GetIdManager();
    _model->SetParameterValue(idManager->GetId("ParamMouthSmile"), smileValue);
    _model->SetParameterValue(idManager->GetId("ParamEyeLSmile"), smileValue);
    _model->SetParameterValue(idManager->GetId("ParamEyeRSmile"), smileValue);
"""
    text = text.replace(marker, replacement, 1)
    source.write_text(text, encoding="utf-8")

# Add the native model-opacity entry point to the pinned Java bridge.
bridge = Path("third_party/VirtualFaceCapture/Live2D/src/main/java/com/live2d/demo/JniBridgeJava.java")
bridge_text = bridge.read_text(encoding="utf-8")
bridge_marker = "    public static native void nativeProjectManualEyeBall(boolean enabled);"
bridge_patch = "    public static native void nativeSetModelOpacity(float opacity);"
if bridge_patch not in bridge_text:
    if bridge_marker not in bridge_text:
        raise SystemExit("Could not find the expected Java Cubism bridge marker; refusing to patch an unknown source revision.")
    bridge_text = bridge_text.replace(bridge_marker, bridge_marker + chr(10) + chr(10) + bridge_patch, 1)
    bridge.write_text(bridge_text, encoding="utf-8")

# Ignore per-drawable opacity when calculating the base alpha so 100% means
# fully opaque artwork. Transparent pixels in the model textures stay transparent.
shader = Path("third_party/VirtualFaceCapture/Live2D/src/SDKRoot/Framework/src/Rendering/OpenGL/CubismShader_OpenGLES2.cpp")
shader_text = shader.read_text(encoding="utf-8")
shader_marker = "renderer->GetModelColorWithOpacity(model.GetDrawableOpacity(index))"
shader_patch = "renderer->GetModelColorWithOpacity(1.0f)"
if shader_patch not in shader_text:
    if shader_marker not in shader_text:
        raise SystemExit("Could not find the expected Cubism drawable-opacity shader expression; refusing to patch an unknown SDK revision.")
    shader_text = shader_text.replace(shader_marker, shader_patch, 1)
    shader.write_text(shader_text, encoding="utf-8")
