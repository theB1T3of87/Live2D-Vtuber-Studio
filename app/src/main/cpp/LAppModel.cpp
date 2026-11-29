/**
 * Copyright(c) Live2D Inc. All rights reserved.
 *
 * Use of this source code is governed by the Live2D Open Software license
 * that can be found at https://www.live2d.com/eula/live2d-open-software-license-agreement_en.html.
 */

#include "LAppModel.hpp"
#include <fstream>
#include <vector>
#include <CubismModelSettingJson.hpp>
#include <Motion/CubismMotion.hpp>
#include <Physics/CubismPhysics.hpp>
#include <CubismDefaultParameterId.hpp>
#include <Rendering/OpenGL/CubismRenderer_OpenGLES2.hpp>
#include <Utils/CubismString.hpp>
#include <Id/CubismIdManager.hpp>
#include <Motion/CubismMotionQueueEntry.hpp>
#include "LAppDefine.hpp"
#include "JniBridgeC.hpp"
#include "LAppPal.hpp"
#include "LAppTextureManager.hpp"
#include "LAppDelegate.hpp"
#include "Motion/CubismBreathUpdater.hpp"
#include "Motion/CubismLookUpdater.hpp"
#include "Motion/CubismExpressionUpdater.hpp"
#include "Motion/CubismEyeBlinkUpdater.hpp"
#include "Motion/CubismPhysicsUpdater.hpp"
#include "Motion/CubismPoseUpdater.hpp"

using namespace Live2D::Cubism::Framework;
using namespace Live2D::Cubism::Framework::DefaultParameterId;
using namespace LAppDefine;

LAppModel::LAppModel()
    : LAppModel_Common()
    , _modelSetting(NULL)
    , _userTimeSeconds(0.0f)
    , _motionUpdated(false)
    , _texturesReady(false)
    , _faceTrackingActive(false)
{
    if (DebugLogEnable)
    {
        _debugMode = true;
    }

    _idParamAngleX = CubismFramework::GetIdManager()->GetId(ParamAngleX);
    _idParamAngleY = CubismFramework::GetIdManager()->GetId(ParamAngleY);
    _idParamAngleZ = CubismFramework::GetIdManager()->GetId(ParamAngleZ);
    _idParamBodyAngleX = CubismFramework::GetIdManager()->GetId(ParamBodyAngleX);
    _idParamEyeBallX = CubismFramework::GetIdManager()->GetId(ParamEyeBallX);
    _idParamEyeBallY = CubismFramework::GetIdManager()->GetId(ParamEyeBallY);
    _idParamEyeLOpen = CubismFramework::GetIdManager()->GetId("ParamEyeLOpen");
    _idParamEyeROpen = CubismFramework::GetIdManager()->GetId("ParamEyeROpen");
    _idParamMouthForm = CubismFramework::GetIdManager()->GetId("ParamMouthForm");
    _idParamMouthOpenY = CubismFramework::GetIdManager()->GetId("ParamMouthOpenY");
    _idParamMouthSmile = CubismFramework::GetIdManager()->GetId("ParamMouthSmile");
    _idParamEyeLSmile = CubismFramework::GetIdManager()->GetId("ParamEyeLSmile");
    _idParamEyeRSmile = CubismFramework::GetIdManager()->GetId("ParamEyeRSmile");

    _indexParamAngleX = -1;
    _indexParamAngleY = -1;
    _indexParamAngleZ = -1;
    _indexParamBodyAngleX = -1;
    _indexParamEyeLOpen = -1;
    _indexParamEyeROpen = -1;
    _indexParamEyeBallX = -1;
    _indexParamEyeBallY = -1;
    _indexParamMouthForm = -1;
    _indexParamMouthOpenY = -1;
    _indexParamMouthSmile = -1;
    _indexParamEyeLSmile = -1;
    _indexParamEyeRSmile = -1;
}

LAppModel::~LAppModel()
{
    _renderBuffer.DestroyRenderTarget();

    ReleaseMotions();
    ReleaseExpressions();

    if (_modelSetting != NULL)
    {
        for (csmInt32 i = 0; i < _modelSetting->GetMotionGroupCount(); i++)
        {
            const csmChar* group = _modelSetting->GetMotionGroupName(i);
            ReleaseMotionGroup(group);
        }
        delete _modelSetting;
        _modelSetting = NULL;
    }
}

void LAppModel::LoadAssets(const csmChar* dir, const csmChar* fileName)
{
    _modelHomeDir = dir;

    if (_debugMode)
    {
        LAppPal::PrintLogLn("[APP]load model setting: %s", fileName);
    }

    csmSizeInt size = 0;
    const csmString path = csmString(dir) + fileName;

    csmByte* buffer = CreateBuffer(path.GetRawString(), &size);
    if (buffer == NULL || size <= 0)
    {
        LAppPal::PrintLogLn("[Live2D] Could not read model settings: %s", path.GetRawString());
        if (buffer != NULL) DeleteBuffer(buffer, path.GetRawString());
        return;
    }

    ICubismModelSetting* setting = new CubismModelSettingJson(buffer, size);
    DeleteBuffer(buffer, path.GetRawString());
    if (setting == NULL)
    {
        LAppPal::PrintLogLn("[Live2D] Could not parse model settings: %s", path.GetRawString());
        return;
    }

    SetupModel(setting);

    if (_model == NULL || !_initialized)
    {
        LAppPal::PrintLogLn("Failed to LoadAssets().");
        return;
    }

    CreateRenderer(LAppDelegate::GetInstance()->GetWindowWidth(), LAppDelegate::GetInstance()->GetWindowHeight());

    SetupTextures();
}


void LAppModel::SetupModel(ICubismModelSetting* setting)
{
    _updating = true;
    _initialized = false;

    _modelSetting = setting;
    if (_modelSetting == NULL)
    {
        LAppPal::PrintLogLn("[Live2D] Model settings are null.");
        _updating = false;
        return;
    }

    csmByte* buffer = NULL;
    csmSizeInt size = 0;

    //Cubism Model
    if (strcmp(_modelSetting->GetModelFileName(), "") != 0)
    {
        csmString path = _modelSetting->GetModelFileName();
        path = _modelHomeDir + path;

        if (_debugMode)
        {
            LAppPal::PrintLogLn("[APP]create model: %s", setting->GetModelFileName());
        }

        buffer = CreateBuffer(path.GetRawString(), &size);
        if (buffer == NULL || size <= 0)
        {
            LAppPal::PrintLogLn("[Live2D] Could not read model file: %s", path.GetRawString());
            if (buffer != NULL) DeleteBuffer(buffer, path.GetRawString());
            _updating = false;
            return;
        }
        LoadModel(buffer, size);
        DeleteBuffer(buffer, path.GetRawString());
        if (_model == NULL)
        {
            LAppPal::PrintLogLn("[Live2D] Cubism model failed to load: %s", path.GetRawString());
            _updating = false;
            return;
        }

        // Resolve model parameter indices once after loading. Parameter ordering is
        // stable for this model instance, so the render loop avoids repeated ID lookups.
        if (_model != NULL)
        {
            _indexParamAngleX = _model->GetParameterIndex(_idParamAngleX);
            _indexParamAngleY = _model->GetParameterIndex(_idParamAngleY);
            _indexParamAngleZ = _model->GetParameterIndex(_idParamAngleZ);
            _indexParamBodyAngleX = _model->GetParameterIndex(_idParamBodyAngleX);
            _indexParamEyeLOpen = _model->GetParameterIndex(_idParamEyeLOpen);
            _indexParamEyeROpen = _model->GetParameterIndex(_idParamEyeROpen);
            _indexParamEyeBallX = _model->GetParameterIndex(_idParamEyeBallX);
            _indexParamEyeBallY = _model->GetParameterIndex(_idParamEyeBallY);
            _indexParamMouthForm = _model->GetParameterIndex(_idParamMouthForm);
            _indexParamMouthOpenY = _model->GetParameterIndex(_idParamMouthOpenY);
            _indexParamMouthSmile = _model->GetParameterIndex(_idParamMouthSmile);
            _indexParamEyeLSmile = _model->GetParameterIndex(_idParamEyeLSmile);
            _indexParamEyeRSmile = _model->GetParameterIndex(_idParamEyeRSmile);
        }
    }

    if (_model == NULL)
    {
        LAppPal::PrintLogLn("[Live2D] Model settings do not reference a loadable .moc3 model.");
        _updating = false;
        return;
    }

    //Expression
    if (_modelSetting->GetExpressionCount() > 0)
    {
        const csmInt32 count = _modelSetting->GetExpressionCount();
        for (csmInt32 i = 0; i < count; i++)
        {
            csmString name = _modelSetting->GetExpressionName(i);
            csmString path = _modelSetting->GetExpressionFileName(i);
            path = _modelHomeDir + path;

            size = 0;
            buffer = CreateBuffer(path.GetRawString(), &size);
            ACubismMotion* motion = (buffer != NULL && size > 0)
                ? LoadExpression(buffer, size, name.GetRawString()) : NULL;

            if (motion)
            {
                if (_expressions[name] != NULL)
                {
                    ACubismMotion::Delete(_expressions[name]);
                    _expressions[name] = NULL;
                }
                _expressions[name] = motion;
            }

            if (buffer != NULL) DeleteBuffer(buffer, path.GetRawString());
        }

        CubismExpressionUpdater* expression = CSM_NEW CubismExpressionUpdater(*_expressionManager);
        _updateScheduler.AddUpdatableList(expression);
    }

    //Physics
    if (strcmp(_modelSetting->GetPhysicsFileName(), "") != 0)
    {
        csmString path = _modelSetting->GetPhysicsFileName();
        path = _modelHomeDir + path;

        size = 0;
        buffer = CreateBuffer(path.GetRawString(), &size);
        if (buffer != NULL && size > 0) LoadPhysics(buffer, size);
        if (_physics != nullptr)
        {
            CubismPhysicsUpdater* physics = CSM_NEW CubismPhysicsUpdater(*_physics);
            _updateScheduler.AddUpdatableList(physics);
        }
        if (buffer != NULL) DeleteBuffer(buffer, path.GetRawString());
    }

    //Pose
    if (strcmp(_modelSetting->GetPoseFileName(), "") != 0)
    {
        csmString path = _modelSetting->GetPoseFileName();
        path = _modelHomeDir + path;

        size = 0;
        buffer = CreateBuffer(path.GetRawString(), &size);
        if (buffer != NULL && size > 0) LoadPose(buffer, size);
        if (_pose != nullptr)
        {
            CubismPoseUpdater* pose = CSM_NEW CubismPoseUpdater(*_pose);
            _updateScheduler.AddUpdatableList(pose);
        }
        if (buffer != NULL) DeleteBuffer(buffer, path.GetRawString());
    }

    //EyeBlink
    {
        if (_modelSetting->GetEyeBlinkParameterCount() > 0)
        {
            _eyeBlink = CubismEyeBlink::Create(_modelSetting);

            CubismEyeBlinkUpdater* eyeBlink = CSM_NEW CubismEyeBlinkUpdater(_motionUpdated, *_eyeBlink);
            _updateScheduler.AddUpdatableList(eyeBlink);
        }
    }

    //Breath
    {
        _breath = CubismBreath::Create();

        csmVector<CubismBreath::BreathParameterData> breathParameters;

        breathParameters.PushBack(CubismBreath::BreathParameterData(_idParamAngleX, 0.0f, 15.0f, 6.5345f, 0.5f));
        breathParameters.PushBack(CubismBreath::BreathParameterData(_idParamAngleY, 0.0f, 8.0f, 3.5345f, 0.5f));
        breathParameters.PushBack(CubismBreath::BreathParameterData(_idParamAngleZ, 0.0f, 10.0f, 5.5345f, 0.5f));
        breathParameters.PushBack(CubismBreath::BreathParameterData(_idParamBodyAngleX, 0.0f, 4.0f, 15.5345f, 0.5f));
        breathParameters.PushBack(CubismBreath::BreathParameterData(CubismFramework::GetIdManager()->GetId(ParamBreath), 0.5f, 0.5f, 3.2345f, 0.5f));

        _breath->SetParameters(breathParameters);

        CubismBreathUpdater* breath = CSM_NEW CubismBreathUpdater(*_breath);
        _updateScheduler.AddUpdatableList(breath);
    }

    //UserData
    if (strcmp(_modelSetting->GetUserDataFile(), "") != 0)
    {
        csmString path = _modelSetting->GetUserDataFile();
        path = _modelHomeDir + path;
        size = 0;
        buffer = CreateBuffer(path.GetRawString(), &size);
        if (buffer != NULL && size > 0) LoadUserData(buffer, size);
        if (buffer != NULL) DeleteBuffer(buffer, path.GetRawString());
    }

    // EyeBlinkIds
    {
        csmInt32 eyeBlinkIdCount = _modelSetting->GetEyeBlinkParameterCount();
        for (csmInt32 i = 0; i < eyeBlinkIdCount; ++i)
        {
            _eyeBlinkIds.PushBack(_modelSetting->GetEyeBlinkParameterId(i));
        }
    }

    // LipSyncIds
    {
        csmInt32 lipSyncIdCount = _modelSetting->GetLipSyncParameterCount();
        for (csmInt32 i = 0; i < lipSyncIdCount; ++i)
        {
            _lipSyncIds.PushBack(_modelSetting->GetLipSyncParameterId(i));
        }
    }

    // Look
    {
        _look = CubismLook::Create();

        csmVector<CubismLook::LookParameterData> lookParameters;

        lookParameters.PushBack(CubismLook::LookParameterData(_idParamAngleX, 30.0f));
        lookParameters.PushBack(CubismLook::LookParameterData(_idParamAngleY, 0.0f, 30.0f));
        lookParameters.PushBack(CubismLook::LookParameterData(_idParamAngleZ, 0.0f, 0.0f, -30.0f));
        lookParameters.PushBack(CubismLook::LookParameterData(_idParamBodyAngleX, 10.0f));
        lookParameters.PushBack(CubismLook::LookParameterData(_idParamEyeBallX, 1.0f));
        lookParameters.PushBack(CubismLook::LookParameterData(_idParamEyeBallY, 0.0f, 1.0f));

        _look->SetParameters(lookParameters);

        CubismLookUpdater* look = CSM_NEW CubismLookUpdater(*_look, *_dragManager);
        _updateScheduler.AddUpdatableList(look);
    }

    _updateScheduler.SortUpdatableList();

    if (_modelSetting == NULL || _modelMatrix == NULL)
    {
        LAppPal::PrintLogLn("Failed to SetupModel().");
        return;
    }

    //Layout
    csmMap<csmString, csmFloat32> layout;
    _modelSetting->GetLayoutMap(layout);
    _modelMatrix->SetupFromLayout(layout);

    _model->SaveParameters();

    for (csmInt32 i = 0; i < _modelSetting->GetMotionGroupCount(); i++)
    {
        const csmChar* group = _modelSetting->GetMotionGroupName(i);
        PreloadMotionGroup(group);
    }

    _motionManager->StopAllMotions();

    _updating = false;
    _initialized = true;
}

void LAppModel::PreloadMotionGroup(const csmChar* group)
{
    if (_modelSetting == NULL || _model == NULL) return;
    const csmInt32 count = _modelSetting->GetMotionCount(group);

    for (csmInt32 i = 0; i < count; i++)
    {
        //ex) idle_0
        csmString name = Utils::CubismString::GetFormatedString("%s_%d", group, i);
        csmString path = _modelSetting->GetMotionFileName(group, i);
        path = _modelHomeDir + path;

        if (_debugMode)
        {
            LAppPal::PrintLogLn("[APP]load motion: %s => [%s_%d] ", path.GetRawString(), group, i);
        }

        csmByte* buffer;
        csmSizeInt size;
        size = 0;
        buffer = CreateBuffer(path.GetRawString(), &size);
        CubismMotion* tmpMotion = (buffer != NULL && size > 0)
            ? static_cast<CubismMotion*>(LoadMotion(buffer, size, name.GetRawString(), NULL, NULL, _modelSetting, group, i))
            : NULL;

        if (tmpMotion)
        {
            tmpMotion->SetEffectIds(_eyeBlinkIds, _lipSyncIds);

            if (_motions[name] != NULL)
            {
                ACubismMotion::Delete(_motions[name]);
            }
            _motions[name] = tmpMotion;
        }

        if (buffer != NULL) DeleteBuffer(buffer, path.GetRawString());
    }
}

void LAppModel::ReleaseMotionGroup(const csmChar* group) const
{
    const csmInt32 count = _modelSetting->GetMotionCount(group);
    for (csmInt32 i = 0; i < count; i++)
    {
        csmString voice = _modelSetting->GetMotionSoundFileName(group, i);
        if (strcmp(voice.GetRawString(), "") != 0)
        {
            csmString path = voice;
            path = _modelHomeDir + path;
        }
    }
}

/**
* @brief すべてのモーションデータの解放
*
* すべてのモーションデータを解放する。
*/
void LAppModel::ReleaseMotions()
{
    for (csmMap<csmString, ACubismMotion*>::const_iterator iter = _motions.Begin(); iter != _motions.End(); ++iter)
    {
        ACubismMotion::Delete(iter->Second);
    }

    _motions.Clear();
}

/**
* @brief すべての表情データの解放
*
* すべての表情データを解放する。
*/
void LAppModel::ReleaseExpressions()
{
    for (csmMap<csmString, ACubismMotion*>::const_iterator iter = _expressions.Begin(); iter != _expressions.End(); ++iter)
    {
        ACubismMotion::Delete(iter->Second);
    }

    _expressions.Clear();
}

void LAppModel::Update()
{
    if (_model == NULL || !_initialized) return;
    const csmFloat32 deltaTimeSeconds = LAppPal::GetDeltaTime();
    _userTimeSeconds += deltaTimeSeconds;

    // Face tracking takes ownership of the head pose. Stop an already-running
    // idle motion on activation and do not auto-start another idle motion until
    // tracking is disabled; explicit user-triggered motions remain available.
    const JniBridgeC::FaceTrackingData face = JniBridgeC::GetFaceTrackingData();
    if (face.enabled && !_faceTrackingActive)
    {
        _motionManager->StopAllMotions();
    }
    _faceTrackingActive = face.enabled;

    // モーションによるパラメータ更新の有無
    _motionUpdated = false;

    //-----------------------------------------------------------------
    _model->LoadParameters(); // 前回セーブされた状態をロード
    if (_motionManager->IsFinished())
    {
        if (!face.enabled)
        {
            // モーションの再生がない場合、待機モーションの中からランダムで再生する
            StartRandomMotion(MotionGroupIdle, PriorityIdle);
        }
    }
    else
    {
        _motionUpdated = _motionManager->UpdateMotion(_model, deltaTimeSeconds); // モーションを更新
    }
    _model->SaveParameters(); // 状態を保存
    //-----------------------------------------------------------------

    // 不透明度
    _opacity = _model->GetModelOpacity();

    _updateScheduler.OnLateUpdate(_model, deltaTimeSeconds);

    // Apply the live camera pose after motion/physics updates so tracking drives the final pose.
    if (face.enabled && _model != NULL)
    {
        static unsigned int faceDiagnosticFrame = 0;
        const bool logFaceFrame = (++faceDiagnosticFrame % 60) == 1;
        const auto setParam = [this, logFaceFrame](csmInt32 index, const char* id, csmFloat32 value)
        {
            if (index >= 0)
            {
                _model->SetParameterValue(index, value);
            }
            else if (logFaceFrame)
            {
                LAppPal::PrintLogLn("[FaceTracking Cubism] model has no parameter '%s'", id);
            }
        };
        setParam(_indexParamAngleX, "ParamAngleX", face.angleX);
        setParam(_indexParamAngleY, "ParamAngleY", face.angleY);
        setParam(_indexParamAngleZ, "ParamAngleZ", face.angleZ);
        setParam(_indexParamBodyAngleX, "ParamBodyAngleX", face.angleX * 0.30f);
        setParam(_indexParamEyeLOpen, "ParamEyeLOpen", face.eyeLOpen);
        setParam(_indexParamEyeROpen, "ParamEyeROpen", face.eyeROpen);
        setParam(_indexParamEyeBallX, "ParamEyeBallX", face.gazeX);
        setParam(_indexParamEyeBallY, "ParamEyeBallY", face.gazeY);
        setParam(_indexParamMouthForm, "ParamMouthForm", face.mouthForm);
        setParam(_indexParamMouthOpenY, "ParamMouthOpenY", face.mouthOpen);
        // Feed the positive half of MouthForm to dedicated smile channels too.
        // Models without these optional parameters simply keep using ParamMouthForm.
        const csmFloat32 smileValue = (face.mouthForm - 1.0f < 0.0f)
            ? 0.0f : (face.mouthForm - 1.0f > 1.0f ? 1.0f : face.mouthForm - 1.0f);
        setParam(_indexParamMouthSmile, "ParamMouthSmile", smileValue);
        setParam(_indexParamEyeLSmile, "ParamEyeLSmile", smileValue);
        setParam(_indexParamEyeRSmile, "ParamEyeRSmile", smileValue);

        if (logFaceFrame)
        {
            LAppPal::PrintLogLn("[FaceTracking Cubism] received angle=(%.2f,%.2f,%.2f) gaze=(%.2f,%.2f) eyes=(%.2f,%.2f) mouth=(%.2f,%.2f) indices=(%d,%d,%d)",
                face.angleX, face.angleY, face.angleZ, face.gazeX, face.gazeY,
                face.eyeLOpen, face.eyeROpen, face.mouthForm, face.mouthOpen,
                _indexParamAngleX, _indexParamAngleY, _indexParamAngleZ);
        }
    }

    _model->Update();

}

CubismMotionQueueEntryHandle LAppModel::StartMotion(const csmChar* group, csmInt32 no, csmInt32 priority, ACubismMotion::FinishedMotionCallback onFinishedMotionHandler, ACubismMotion::BeganMotionCallback onBeganMotionHandler)
{
    if (_modelSetting == NULL || _model == NULL || no < 0 || _modelSetting->GetMotionCount(group) <= no)
    {
        return InvalidMotionQueueEntryHandleValue;
    }

    if (priority == PriorityForce)
    {
        _motionManager->SetReservePriority(priority);
    }
    else if (!_motionManager->ReserveMotion(priority))
    {
        if (_debugMode)
        {
            LAppPal::PrintLogLn("[APP]can't start motion.");
        }
        return InvalidMotionQueueEntryHandleValue;
    }

    const csmString fileName = _modelSetting->GetMotionFileName(group, no);

    //ex) idle_0
    csmString name = Utils::CubismString::GetFormatedString("%s_%d", group, no);
    CubismMotion* motion = static_cast<CubismMotion*>(_motions[name.GetRawString()]);
    csmBool autoDelete = false;

    if (motion == NULL)
    {
        csmString path = fileName;
        path = _modelHomeDir + path;

        csmByte* buffer = NULL;
        csmSizeInt size = 0;
        buffer = CreateBuffer(path.GetRawString(), &size);
        if (buffer != NULL && size > 0)
        {
            motion = static_cast<CubismMotion*>(LoadMotion(buffer, size, NULL, onFinishedMotionHandler, onBeganMotionHandler, _modelSetting, group, no));
        }

        if (motion)
        {
            motion->SetEffectIds(_eyeBlinkIds, _lipSyncIds);
            autoDelete = true; // 終了時にメモリから削除
        }

        if (buffer != NULL) DeleteBuffer(buffer, path.GetRawString());
    }
    else
    {
        motion->SetBeganMotionHandler(onBeganMotionHandler);
        motion->SetFinishedMotionHandler(onFinishedMotionHandler);
    }

    //voice
    csmString voice = _modelSetting->GetMotionSoundFileName(group, no);
    if (strcmp(voice.GetRawString(), "") != 0)
    {
        csmString path = voice;
        path = _modelHomeDir + path;
    }

    if (motion == NULL) return InvalidMotionQueueEntryHandleValue;

    if (_debugMode)
    {
        LAppPal::PrintLogLn("[APP]start motion: [%s_%d]", group, no);
    }
    return _motionManager->StartMotionPriority(motion, autoDelete, priority);
}

CubismMotionQueueEntryHandle LAppModel::StartRandomMotion(const csmChar* group, csmInt32 priority, ACubismMotion::FinishedMotionCallback onFinishedMotionHandler, ACubismMotion::BeganMotionCallback onBeganMotionHandler)
{
    if (_modelSetting == NULL || _model == NULL || _modelSetting->GetMotionCount(group) == 0)
    {
        return InvalidMotionQueueEntryHandleValue;
    }

    csmInt32 no = rand() % _modelSetting->GetMotionCount(group);

    return StartMotion(group, no, priority, onFinishedMotionHandler, onBeganMotionHandler);
}

Csm::csmBool LAppModel::IsRenderable()
{
    return _model != NULL && _initialized && _texturesReady &&
        GetRenderer<Rendering::CubismRenderer_OpenGLES2>() != NULL;
}

void LAppModel::DoDraw()
{
    if (_model == NULL || GetRenderer<Rendering::CubismRenderer_OpenGLES2>() == NULL)
    {
        return;
    }

    GetRenderer<Rendering::CubismRenderer_OpenGLES2>()->DrawModel();
}

void LAppModel::Draw(CubismMatrix44& matrix)
{
    if (_model == NULL || _modelMatrix == NULL || GetRenderer<Rendering::CubismRenderer_OpenGLES2>() == NULL)
    {
        return;
    }

    matrix.MultiplyByMatrix(_modelMatrix);

    GetRenderer<Rendering::CubismRenderer_OpenGLES2>()->SetMvpMatrix(&matrix);

    DoDraw();
}

csmBool LAppModel::HitTest(const csmChar* hitAreaName, csmFloat32 x, csmFloat32 y)
{
    if (_modelSetting == NULL || _model == NULL) return false;
    // 透明時は当たり判定なし。
    if (_opacity < 1)
    {
        return false;
    }
    const csmInt32 count = _modelSetting->GetHitAreasCount();
    for (csmInt32 i = 0; i < count; i++)
    {
        if (strcmp(_modelSetting->GetHitAreaName(i), hitAreaName) == 0)
        {
            const CubismIdHandle drawID = _modelSetting->GetHitAreaId(i);
            return IsHit(drawID, x, y);
        }
    }
    return false; // 存在しない場合はfalse
}

void LAppModel::SetExpression(const csmChar* expressionID)
{
    ACubismMotion* motion = _expressions[expressionID];
    if (_debugMode)
    {
        LAppPal::PrintLogLn("[APP]expression: [%s]", expressionID);
    }

    if (motion != NULL && _expressionManager != NULL)
    {
        _expressionManager->StartMotion(motion, false);
    }
    else
    {
        if (_debugMode) LAppPal::PrintLogLn("[APP]expression[%s] is null ", expressionID);
    }
}

void LAppModel::SetRandomExpression()
{
    if (_expressions.GetSize() == 0)
    {
        return;
    }

    csmInt32 no = rand() % _expressions.GetSize();
    csmMap<csmString, ACubismMotion*>::const_iterator map_ite;
    csmInt32 i = 0;
    for (map_ite = _expressions.Begin(); map_ite != _expressions.End(); map_ite++)
    {
        if (i == no)
        {
            csmString name = (*map_ite).First;
            SetExpression(name.GetRawString());
            return;
        }
        i++;
    }
}

void LAppModel::ReloadRenderer()
{
    if (_model == NULL) return;
    DeleteRenderer();

    CreateRenderer(LAppDelegate::GetInstance()->GetWindowWidth(), LAppDelegate::GetInstance()->GetWindowHeight());

    SetupTextures();
}

void LAppModel::SetupTextures()
{
    _texturesReady = false;
    if (_modelSetting == NULL || _model == NULL) return;
    LAppTextureManager* textureManager = LAppDelegate::GetInstance()->GetTextureManager();
    Rendering::CubismRenderer_OpenGLES2* renderer = GetRenderer<Rendering::CubismRenderer_OpenGLES2>();
    if (textureManager == NULL || renderer == NULL)
    {
        LAppPal::PrintLogLn("[Live2D] Texture setup skipped because the renderer is unavailable.");
        return;
    }

    csmInt32 expectedTextures = 0;
    csmInt32 loadedTextures = 0;
    for (csmInt32 modelTextureNumber = 0; modelTextureNumber < _modelSetting->GetTextureCount(); modelTextureNumber++)
    {
        // テクスチャ名が空文字だった場合はロード・バインド処理をスキップ
        if (strcmp(_modelSetting->GetTextureFileName(modelTextureNumber), "") == 0)
        {
            continue;
        }

        //OpenGLのテクスチャユニットにテクスチャをロードする
        expectedTextures++;
        csmString texturePath = _modelSetting->GetTextureFileName(modelTextureNumber);
        texturePath = _modelHomeDir + texturePath;

        LAppTextureManager::TextureInfo* texture = textureManager->CreateTextureFromPngFile(texturePath.GetRawString());
        if (texture == NULL)
        {
            LAppPal::PrintLogLn("[Live2D] Skipping unavailable texture: %s", texturePath.GetRawString());
            continue;
        }

        renderer->BindTexture(modelTextureNumber, texture->id);
        loadedTextures++;
    }

    _texturesReady = expectedTextures > 0 && loadedTextures == expectedTextures;
    LAppPal::PrintLogLn("[Live2D] Texture binding: %d/%d", loadedTextures, expectedTextures);
    if (!_texturesReady)
    {
        LAppPal::PrintLogLn("[Live2D] Model is not renderable: one or more referenced textures are unavailable.");
    }

#ifdef PREMULTIPLIED_ALPHA_ENABLE
    renderer->IsPremultipliedAlpha(true);
#else
    renderer->IsPremultipliedAlpha(false);
#endif
}

void LAppModel::MotionEventFired(const csmString& eventValue)
{
    CubismLogInfo("%s is fired on LAppModel!!", eventValue.GetRawString());
}

Csm::Rendering::CubismRenderTarget_OpenGLES2& LAppModel::GetRenderBuffer()
{
    return _renderBuffer;
}
