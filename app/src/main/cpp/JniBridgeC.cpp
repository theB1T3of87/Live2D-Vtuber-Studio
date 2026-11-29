/**
 * Copyright(c) Live2D Inc. All rights reserved.
 *
 * Use of this source code is governed by the Live2D Open Software license
 * that can be found at https://www.live2d.com/eula/live2d-open-software-license-agreement_en.html.
 */

#include "JniBridgeC.hpp"
#include <algorithm>
#include <mutex>
#include <new>
#include <jni.h>
#include "LAppDelegate.hpp"
#include "LAppPal.hpp"
#include "LAppLive2DManager.hpp"
#include "LAppModel.hpp"
#include "LAppDefine.hpp"

using namespace Csm;

static JavaVM* g_JVM; // JavaVM is valid for all threads, so just save it globally
static jclass  g_JniBridgeJavaClass;
static jmethodID g_GetAssetsMethodId;
static jmethodID g_LoadFileMethodId;
static jmethodID g_MoveTaskToBackMethodId;
static jmethodID g_GetModelDirectoryMethodId;
static jmethodID g_GetModelJsonFileMethodId;
static JniBridgeC::FaceTrackingData g_faceTracking = {false, 0, 0, 0, 1, 1, 0, 0, 0, 0};
static std::mutex g_faceTrackingMutex;
static float g_modelOpacity = 1.0f;

static thread_local bool g_attachedByGetEnv = false;

JNIEnv* GetEnv()
{
    if (g_JVM == NULL) return NULL;

    JNIEnv* env = NULL;
    const jint result = g_JVM->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
    if (result == JNI_OK) return env;
    if (result != JNI_EDETACHED) return NULL;

    // Cubism is driven by a dedicated native render thread, which is not
    // automatically attached to the Java VM. Asset reads call back into Kotlin.
    if (g_JVM->AttachCurrentThread(&env, NULL) != JNI_OK) return NULL;
    g_attachedByGetEnv = true;
    return env;
}

void DetachCurrentThread()
{
    if (g_JVM != NULL && g_attachedByGetEnv)
    {
        g_JVM->DetachCurrentThread();
        g_attachedByGetEnv = false;
    }
}

// The VM calls JNI_OnLoad when the native library is loaded
jint JNICALL JNI_OnLoad(JavaVM* vm, void* reserved)
{
    g_JVM = vm;

    JNIEnv *env;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK)
    {
        return JNI_ERR;
    }

    jclass clazz = env->FindClass("com/foxgirlsupremacy/companion/NativeCubismBridge");
    g_JniBridgeJavaClass = reinterpret_cast<jclass>(env->NewGlobalRef(clazz));
    g_GetAssetsMethodId = env->GetStaticMethodID(g_JniBridgeJavaClass, "getAssetList", "(Ljava/lang/String;)[Ljava/lang/String;");
    g_LoadFileMethodId = env->GetStaticMethodID(g_JniBridgeJavaClass, "loadFile", "(Ljava/lang/String;)[B");
    g_MoveTaskToBackMethodId = env->GetStaticMethodID(g_JniBridgeJavaClass, "moveTaskToBack", "()V");

    g_GetModelDirectoryMethodId = env->GetStaticMethodID(g_JniBridgeJavaClass, "getModelDirectory", "()Ljava/lang/String;");
    g_GetModelJsonFileMethodId = env->GetStaticMethodID(g_JniBridgeJavaClass, "getModelJsonFile", "()Ljava/lang/String;");
    return JNI_VERSION_1_6;
}

void JNICALL JNI_OnUnload(JavaVM *vm, void *reserved)
{
    JNIEnv *env = GetEnv();
    if (env != NULL && g_JniBridgeJavaClass != NULL) env->DeleteGlobalRef(g_JniBridgeJavaClass);
    DetachCurrentThread();
}

Csm::csmVector<Csm::csmString> JniBridgeC::GetAssetList(const Csm::csmString& path)
{
    JNIEnv* env = GetEnv();
    if (env == NULL || g_JniBridgeJavaClass == NULL || g_GetAssetsMethodId == NULL)
    {
        return Csm::csmVector<Csm::csmString>();
    }

    jstring javaPath = env->NewStringUTF(path.GetRawString());
    if (javaPath == NULL) return Csm::csmVector<Csm::csmString>();

    jobjectArray obj = reinterpret_cast<jobjectArray>(
        env->CallStaticObjectMethod(g_JniBridgeJavaClass, g_GetAssetsMethodId, javaPath));
    env->DeleteLocalRef(javaPath);

    if (env->ExceptionCheck())
    {
        env->ExceptionClear();
        if (obj != NULL) env->DeleteLocalRef(obj);
        return Csm::csmVector<Csm::csmString>();
    }
    if (obj == NULL) return Csm::csmVector<Csm::csmString>();

    const jsize size = env->GetArrayLength(obj);
    Csm::csmVector<Csm::csmString> list(static_cast<unsigned int>(size));
    for (jsize i = 0; i < size; i++)
    {
        jstring jstr = reinterpret_cast<jstring>(env->GetObjectArrayElement(obj, i));
        if (jstr == NULL) continue;
        const char* chars = env->GetStringUTFChars(jstr, nullptr);
        if (chars != nullptr)
        {
            list.PushBack(Csm::csmString(chars));
            env->ReleaseStringUTFChars(jstr, chars);
        }
        env->DeleteLocalRef(jstr);
    }
    env->DeleteLocalRef(obj);
    return list;
}

char* JniBridgeC::LoadFileAsBytesFromJava(const char* filePath, unsigned int* outSize)
{
    if (outSize == NULL) return NULL;
    *outSize = 0;

    JNIEnv* env = GetEnv();
    if (env == NULL || g_JniBridgeJavaClass == NULL || g_LoadFileMethodId == NULL || filePath == NULL)
    {
        return NULL;
    }

    jstring javaPath = env->NewStringUTF(filePath);
    if (javaPath == NULL) return NULL;

    jbyteArray obj = reinterpret_cast<jbyteArray>(
        env->CallStaticObjectMethod(g_JniBridgeJavaClass, g_LoadFileMethodId, javaPath));
    env->DeleteLocalRef(javaPath);

    if (env->ExceptionCheck())
    {
        env->ExceptionClear();
        if (obj != NULL) env->DeleteLocalRef(obj);
        return NULL;
    }
    if (obj == NULL) return NULL;

    const jsize length = env->GetArrayLength(obj);
    if (length <= 0)
    {
        env->DeleteLocalRef(obj);
        return NULL;
    }

    char* buffer = new (std::nothrow) char[length];
    if (buffer == NULL)
    {
        env->DeleteLocalRef(obj);
        return NULL;
    }

    env->GetByteArrayRegion(obj, 0, length, reinterpret_cast<jbyte*>(buffer));
    env->DeleteLocalRef(obj);
    if (env->ExceptionCheck())
    {
        env->ExceptionClear();
        delete[] buffer;
        return NULL;
    }

    *outSize = static_cast<unsigned int>(length);
    return buffer;
}


Csm::csmString JniBridgeC::GetModelDirectory()
{
    JNIEnv* env = GetEnv();
    jstring value = static_cast<jstring>(env->CallStaticObjectMethod(g_JniBridgeJavaClass, g_GetModelDirectoryMethodId));
    const char* chars = env->GetStringUTFChars(value, nullptr);
    Csm::csmString result(chars);
    env->ReleaseStringUTFChars(value, chars);
    env->DeleteLocalRef(value);
    return result;
}

Csm::csmString JniBridgeC::GetModelJsonFile()
{
    JNIEnv* env = GetEnv();
    jstring value = static_cast<jstring>(env->CallStaticObjectMethod(g_JniBridgeJavaClass, g_GetModelJsonFileMethodId));
    const char* chars = env->GetStringUTFChars(value, nullptr);
    Csm::csmString result(chars);
    env->ReleaseStringUTFChars(value, chars);
    env->DeleteLocalRef(value);
    return result;
}

void JniBridgeC::SetModelOpacity(float opacity)
{
    g_modelOpacity = (std::max)(0.0f, (std::min)(1.0f, opacity));
}

float JniBridgeC::GetModelOpacity()
{
    return g_modelOpacity;
}

JniBridgeC::FaceTrackingData JniBridgeC::GetFaceTrackingData()
{
    std::lock_guard<std::mutex> lock(g_faceTrackingMutex);
    return g_faceTracking;
}

void JniBridgeC::MoveTaskToBack()
{
    JNIEnv *env = GetEnv();

    // アプリ終了
    env->CallStaticVoidMethod(g_JniBridgeJavaClass, g_MoveTaskToBackMethodId, NULL);
}

extern "C"
{
    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeDetachCurrentThread(JNIEnv *env, jclass type)
    {
        DetachCurrentThread();
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeOnStart(JNIEnv *env, jclass type)
    {
        LAppDelegate::GetInstance()->OnStart();
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeOnPause(JNIEnv *env, jclass type)
    {
        LAppDelegate::GetInstance()->OnPause();
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeOnStop(JNIEnv *env, jclass type)
    {
        LAppDelegate::GetInstance()->OnStop();
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeOnDestroy(JNIEnv *env, jclass type)
    {
        LAppDelegate::GetInstance()->OnDestroy();
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeOnSurfaceCreated(JNIEnv *env, jclass type)
    {
        LAppDelegate::GetInstance()->OnSurfaceCreate();
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeOnSurfaceChanged(JNIEnv *env, jclass type, jint width, jint height)
    {
        LAppDelegate::GetInstance()->OnSurfaceChanged(width, height);
    }

    JNIEXPORT void JNICALL
    Java_com_live2d_demo_JniBridgeJava_nativeSetModelOpacity(JNIEnv* env, jclass type, jfloat opacity)
    {
        JniBridgeC::SetModelOpacity(opacity);
    }

    JNIEXPORT jboolean JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeIsModelLoaded(JNIEnv *env, jclass type)
    {
        LAppModel* model = LAppLive2DManager::GetInstance()->GetModel(0);
        return (model != NULL && model->IsRenderable()) ? JNI_TRUE : JNI_FALSE;
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeOnDrawFrame(JNIEnv *env, jclass type)
    {
        LAppDelegate::GetInstance()->Run();
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeOnTouchesBegan(JNIEnv *env, jclass type, jfloat pointX, jfloat pointY)
    {
        LAppDelegate::GetInstance()->OnTouchBegan(pointX, pointY);
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeOnTouchesEnded(JNIEnv *env, jclass type, jfloat pointX, jfloat pointY)
    {
        LAppDelegate::GetInstance()->OnTouchEnded(pointX, pointY);
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeOnTouchesMoved(JNIEnv *env, jclass type, jfloat pointX, jfloat pointY)
    {
        LAppDelegate::GetInstance()->OnTouchMoved(pointX, pointY);
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeSetFaceTrackingData(JNIEnv *env, jclass type, jboolean enabled,
        jfloat angleX, jfloat angleY, jfloat angleZ, jfloat eyeLOpen, jfloat eyeROpen, jfloat mouthForm, jfloat mouthOpen, jfloat gazeX, jfloat gazeY)
    {
        std::lock_guard<std::mutex> lock(g_faceTrackingMutex);
        g_faceTracking.enabled = enabled == JNI_TRUE;
        g_faceTracking.angleX = angleX; g_faceTracking.angleY = angleY; g_faceTracking.angleZ = angleZ;
        g_faceTracking.eyeLOpen = eyeLOpen; g_faceTracking.eyeROpen = eyeROpen; g_faceTracking.mouthForm = mouthForm; g_faceTracking.mouthOpen = mouthOpen;
        g_faceTracking.gazeX = gazeX; g_faceTracking.gazeY = gazeY;
        static unsigned int diagnosticFrame = 0;
        if ((++diagnosticFrame % 30) == 1)
        {
            LAppPal::PrintLogLn("[FaceTracking JNI] enabled=%d angle=(%.2f,%.2f,%.2f) eyes=(%.2f,%.2f) mouth=(%.2f,%.2f) gaze=(%.2f,%.2f)",
                g_faceTracking.enabled ? 1 : 0, angleX, angleY, angleZ,
                eyeLOpen, eyeROpen, mouthForm, mouthOpen, gazeX, gazeY);
        }
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativePlayMotion(JNIEnv *env, jclass type, jstring group, jint index)
    {
        const char* chars = env->GetStringUTFChars(group, nullptr);
        LAppModel* model = LAppLive2DManager::GetInstance()->GetModel(0);
        if (model != nullptr) model->StartMotion(chars, index, LAppDefine::PriorityForce);
        env->ReleaseStringUTFChars(group, chars);
    }

    JNIEXPORT void JNICALL
    Java_com_foxgirlsupremacy_companion_NativeCubismBridge_nativeSetExpression(JNIEnv *env, jclass type, jstring expression)
    {
        const char* chars = env->GetStringUTFChars(expression, nullptr);
        LAppModel* model = LAppLive2DManager::GetInstance()->GetModel(0);
        if (model != nullptr) model->SetExpression(chars);
        env->ReleaseStringUTFChars(expression, chars);
    }
}
