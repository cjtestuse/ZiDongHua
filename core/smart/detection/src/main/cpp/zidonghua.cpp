/*
 * Copyright (C) 2025 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include <android/bitmap.h>
#include <jni.h>
#include <opencv2/imgproc/imgproc.hpp>
#include <string>
#include <map>

#include "jni/jni.hpp"
#include "detector/detector.hpp"

using namespace zidonghua;

namespace {
    // Release pinned UTF buffers on every return and when C++ allocation throws.
    class UtfChars {
        JNIEnv* env;
        jstring source;
        const char* value;
    public:
        UtfChars(JNIEnv* environment, jstring text) : env(environment), source(text),
            value(text == nullptr ? nullptr : environment->GetStringUTFChars(text, nullptr)) {}
        ~UtfChars() { if (value != nullptr) env->ReleaseStringUTFChars(source, value); }
        const char* get() const { return value; }
        UtfChars(const UtfChars&) = delete;
        UtfChars& operator=(const UtfChars&) = delete;
    };
}

extern "C" {

    JNIEXPORT jlong JNICALL Java_com_xm_zidonghua_core_detection_NativeDetector_newDetector(
            JNIEnv *env,
            jobject self
    ) {
        try { return reinterpret_cast<jlong>(new Detector()); }
        catch (...) {
            throwRuntimeException(env, "Cannot allocate detector");
            return 0;
        }
    }

    JNIEXPORT jboolean JNICALL Java_com_xm_zidonghua_core_detection_NativeDetector_loadDetectionModels(
            JNIEnv* env,
            jobject self,
            jstring detectionModelPath,
            jobjectArray recognitionModelIds,
            jobjectArray recognitionModelPaths
    ) {
        if (detectionModelPath == nullptr || recognitionModelIds == nullptr || recognitionModelPaths == nullptr)
            return JNI_FALSE;
        const jsize length = env->GetArrayLength(recognitionModelIds);
        if (length != env->GetArrayLength(recognitionModelPaths)) return JNI_FALSE;
        UtfChars detectionPath(env, detectionModelPath);
        if (detectionPath.get() == nullptr) return JNI_FALSE;
        try {
            std::map<std::string, std::string> recognitionModels;
            for (jsize i = 0; i < length; i++) {
                auto key = (jstring) env->GetObjectArrayElement(recognitionModelIds, i);
                if (env->ExceptionCheck()) return JNI_FALSE;
                auto value = (jstring) env->GetObjectArrayElement(recognitionModelPaths, i);
                if (env->ExceptionCheck()) { env->DeleteLocalRef(key); return JNI_FALSE; }
                bool valid;
                {
                    UtfChars nativeKey(env, key);
                    if (nativeKey.get() == nullptr) { env->DeleteLocalRef(key); env->DeleteLocalRef(value); return JNI_FALSE; }
                    UtfChars nativeValue(env, value);
                    valid = nativeValue.get() != nullptr;
                    if (valid) recognitionModels[nativeKey.get()] = nativeValue.get();
                }
                env->DeleteLocalRef(key);
                env->DeleteLocalRef(value);
                if (!valid) return JNI_FALSE;
            }
            auto detector = getDetectorFromJavaRef(env, self);
            return detector && detector->loadModels(detectionPath.get(), recognitionModels) ? JNI_TRUE : JNI_FALSE;
        } catch (...) {
            throwRuntimeException(env, "Cannot load detection models");
            return JNI_FALSE;
        }
    }

    JNIEXPORT void JNICALL Java_com_xm_zidonghua_core_detection_NativeDetector_setScreenImage(
            JNIEnv *env,
            jobject self,
            jobject screenBitmap
    ) {
        auto detector = getDetectorFromJavaRef(env, self);
        if (!detector) return;

        std::unique_ptr<cv::Mat> screenMat = loadMatFromRGBA8888Bitmap(env, screenBitmap);
        if (!screenMat) return;

        try { detector->setScreenImage(std::move(screenMat)); }
        catch (...) {
            releaseBitmapLock(env, screenBitmap);
            throwRuntimeException(env, "Cannot set screen image");
        }
    }

    JNIEXPORT jdoubleArray JNICALL Java_com_xm_zidonghua_core_detection_NativeDetector_detectImageNative(
            JNIEnv *env,
            jobject self,
            jobject conditionBitmap,
            jint conditionWidth,
            jint conditionHeight,
            jint x,
            jint y,
            jint width,
            jint height,
            jint threshold, jint maximumSearchSide
    ) {
        auto detector = getDetectorFromJavaRef(env, self);
        if (!detector) return nullptr;

        std::unique_ptr<cv::Mat> conditionMat = loadMatFromRGBA8888Bitmap(env, conditionBitmap);
        if (!conditionMat) return nullptr;

        DetectionResult* result = nullptr;
        try {
            result = detector->detectImage(
                    std::move(conditionMat),
                    conditionWidth,
                    conditionHeight,
                    cv::Rect(x, y, width, height),
                    threshold, maximumSearchSide);
        } catch (...) {
            releaseBitmapLock(env, conditionBitmap);
            throwRuntimeException(env, "Invalid detection arguments for image detection");
            return nullptr;
        }

        // Unlock before any Java exception is pending, including NewDoubleArray OOM.
        releaseBitmapLock(env, conditionBitmap);
        if (env->ExceptionCheck()) return nullptr;
        return toJniResult(env, result);
    }

    JNIEXPORT jdoubleArray JNICALL Java_com_xm_zidonghua_core_detection_NativeDetector_detectColorNative(
            JNIEnv *env,
            jobject self,
            jint conditionColor,
            jint x,
            jint y,
            jint width,
            jint height,
            jint threshold
    ) {
        auto detector = getDetectorFromJavaRef(env, self);
        if (!detector) return nullptr;

        try {
            return toJniResult(env, detector->detectColor(
                    conditionColor,
                    cv::Rect(x, y, width, height),
                    threshold));
        } catch (...) {
            throwRuntimeException(env, "Invalid detection arguments for color detection");
            return nullptr;
        }
    }

    JNIEXPORT jdoubleArray JNICALL Java_com_xm_zidonghua_core_detection_NativeDetector_detectTextNative(
            JNIEnv *env,
            jobject self,
            jstring conditionText,
            jstring recognitionModelId,
            jint x,
            jint y,
            jint width,
            jint height,
            jint threshold
    ) {
        auto detector = getDetectorFromJavaRef(env, self);
        if (!detector) return nullptr;

        UtfChars nativeConditionText(env, conditionText);
        if (nativeConditionText.get() == nullptr) return nullptr;
        UtfChars nativeRecognitionModelId(env, recognitionModelId);
        if (nativeRecognitionModelId.get() == nullptr) return nullptr;

        jdoubleArray result = nullptr;
        try {
            result = toJniResult(env, detector->detectText(
                    nativeConditionText.get(),
                    nativeRecognitionModelId.get(),
                    cv::Rect(x, y, width, height),
                    threshold));
        } catch (...) {
            throwRuntimeException(env, "Invalid detection arguments for text detection");
        }

        return result;
    }

    JNIEXPORT jdoubleArray JNICALL Java_com_xm_zidonghua_core_detection_NativeDetector_detectNumberNative(
            JNIEnv *env,
            jobject self,
            jint x,
            jint y,
            jint width,
            jint height,
            jint threshold,
            jint numberFormat
    ) {
        auto detector = getDetectorFromJavaRef(env, self);
        if (!detector) return nullptr;

        try {
            return toJniResult(env, detector->detectNumber(
                    cv::Rect(x, y, width, height),
                    threshold,
                    static_cast<NumberFormat>(numberFormat)));
        } catch (...) {
            throwRuntimeException(env, "Invalid detection arguments for number detection");
        }

        return nullptr;
    }

    JNIEXPORT void JNICALL Java_com_xm_zidonghua_core_detection_NativeDetector_releaseScreenImage(
            JNIEnv *env,
            jobject self,
            jobject screenBitmap
    ) {
        releaseBitmapLock(env, screenBitmap);
    }

    JNIEXPORT void JNICALL Java_com_xm_zidonghua_core_detection_NativeDetector_deleteDetector(
            JNIEnv *env,
            jobject self
    ) {
        auto detector = getDetectorFromJavaRef(env, self);
        if (!detector) return;

        delete detector;
    }
}
