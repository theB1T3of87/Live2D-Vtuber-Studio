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
