/**
 * Copyright(c) Live2D Inc. All rights reserved.
 *
 * Use of this source code is governed by the Live2D Open Software license
 * that can be found at https://www.live2d.com/eula/live2d-open-software-license-agreement_en.html.
 */

#include "LAppTextureManager.hpp"
#include <iostream>
#include <climits>
#define STBI_NO_STDIO
#define STBI_ONLY_PNG
#define STB_IMAGE_IMPLEMENTATION
#include "stb_image.h"
#include "LAppPal.hpp"

LAppTextureManager::LAppTextureManager() : LAppTextureManager_Common()
{
}

LAppTextureManager::~LAppTextureManager()
{
    ReleaseTextures();
}

LAppTextureManager::TextureInfo* LAppTextureManager::CreateTextureFromPngFile(std::string fileName)
{
    //search loaded texture already.
    for (Csm::csmUint32 i = 0; i < _texturesInfo.GetSize(); i++)
    {
        if (_texturesInfo[i]->fileName == fileName)
        {
            return _texturesInfo[i];
        }
    }

    GLuint textureId = 0;
    int width = 0;
    int height = 0;
    int channels = 0;
    unsigned int size = 0;
    unsigned char* png = nullptr;
    unsigned char* address = LAppPal::LoadFileAsBytes(fileName, &size);

    if (address == nullptr || size == 0 || size > static_cast<unsigned int>(INT_MAX))
    {
        LAppPal::PrintLogLn("[Live2D] Texture file is missing or invalid: %s", fileName.c_str());
        LAppPal::ReleaseBytes(address);
        return nullptr;
    }

    png = stbi_load_from_memory(
        address,
        static_cast<int>(size),
        &width,
        &height,
        &channels,
        STBI_rgb_alpha);

    if (png == nullptr || width <= 0 || height <= 0)
    {
        LAppPal::PrintLogLn("[Live2D] Failed to decode PNG texture: %s", fileName.c_str());
        if (png != nullptr) stbi_image_free(png);
        LAppPal::ReleaseBytes(address);
        return nullptr;
    }

    {
#ifdef PREMULTIPLIED_ALPHA_ENABLE
        unsigned int* fourBytes = reinterpret_cast<unsigned int*>(png);
        for (int i = 0; i < width * height; i++)
        {
            unsigned char* p = png + i * 4;
            fourBytes[i] = LAppTextureManager_Common::Premultiply(p[0], p[1], p[2], p[3]);
        }
#endif
    }

    // OpenGL用のテクスチャを生成する
    glGenTextures(1, &textureId);
    if (textureId == 0)
    {
        LAppPal::PrintLogLn("[Live2D] OpenGL could not allocate texture: %s", fileName.c_str());
        stbi_image_free(png);
        LAppPal::ReleaseBytes(address);
        return nullptr;
    }
    glBindTexture(GL_TEXTURE_2D, textureId);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, png);
    glGenerateMipmap(GL_TEXTURE_2D);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glBindTexture(GL_TEXTURE_2D, 0);

    const GLenum textureError = glGetError();
    if (textureError != GL_NO_ERROR)
    {
        LAppPal::PrintLogLn("[Live2D] OpenGL texture upload failed (%u): %s", textureError, fileName.c_str());
        glDeleteTextures(1, &textureId);
        stbi_image_free(png);
        LAppPal::ReleaseBytes(address);
        return nullptr;
    }

    // 解放処理
    stbi_image_free(png);
    LAppPal::ReleaseBytes(address);

    LAppTextureManager::TextureInfo* textureInfo = new LAppTextureManager::TextureInfo();
    if (textureInfo != NULL)
    {
        textureInfo->fileName = fileName;
        textureInfo->width = width;
        textureInfo->height = height;
        textureInfo->id = textureId;

        _texturesInfo.PushBack(textureInfo);
    }

    return textureInfo;

}

void LAppTextureManager::ReleaseTextures()
{
    for (Csm::csmUint32 i = 0; i < _texturesInfo.GetSize(); i++)
    {
        glDeleteTextures(1, &(_texturesInfo[i]->id));
    }

    ReleaseTexturesInfo();
}

void LAppTextureManager::ReleaseInvalidTextures()
{
    ReleaseTexturesInfo();
}

void LAppTextureManager::ReleaseTexture(Csm::csmUint32 textureId)
{
    for (Csm::csmUint32 i = 0; i < _texturesInfo.GetSize(); i++)
    {
        if (_texturesInfo[i]->id != textureId)
        {
            continue;
        }
        glDeleteTextures(1, &(_texturesInfo[i]->id));
        delete _texturesInfo[i];
        _texturesInfo.Remove(i);
        break;
    }
}

void LAppTextureManager::ReleaseTexture(std::string fileName)
{
    for (Csm::csmUint32 i = 0; i < _texturesInfo.GetSize(); i++)
    {
        if (_texturesInfo[i]->fileName == fileName)
        {
            glDeleteTextures(1, &(_texturesInfo[i]->id));
            delete _texturesInfo[i];
            _texturesInfo.Remove(i);
            break;
        }
    }
}
