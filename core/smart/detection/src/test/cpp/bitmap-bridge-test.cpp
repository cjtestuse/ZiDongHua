// Fault injection for the production JNI bitmap bridge, independent of Android/OpenCV runtimes.
#include <cassert>
#include <cstddef>
#include <memory>
#include <stdexcept>
#define ZIDONGHUA_JNI_HPP
#define ZIDONGHUA_LOG_H
#define LOGE(...) ((void)0)
#define CV_8UC4 4
#define CV_Assert(value) do { if (!(value)) throw std::runtime_error("fixture"); } while (false)
#define ANDROID_BITMAP_FORMAT_RGBA_8888 1
using jobject = void*;
using jclass = void*;
struct JNIEnv {
    bool pending = false;
    bool ExceptionCheck() { return pending; }
    jclass FindClass(const char*) { return this; }
    void ThrowNew(jclass, const char*) { pending = true; }
};
struct AndroidBitmapInfo { unsigned width, height, stride; int format; };
static int infoResult, lockResult, locks, unlocks;
static bool matFailure;
static AndroidBitmapInfo info{3, 2, 32, ANDROID_BITMAP_FORMAT_RGBA_8888};
int AndroidBitmap_getInfo(JNIEnv*, jobject, AndroidBitmapInfo* target) { *target = info; return infoResult; }
int AndroidBitmap_lockPixels(JNIEnv*, jobject, void** pixels) { ++locks; *pixels = &info; return lockResult; }
int AndroidBitmap_unlockPixels(JNIEnv*, jobject) { ++unlocks; return 0; }
namespace zidonghua {}
namespace cv {
    struct Mat {
        std::size_t step;
        Mat(int, int, int, void*, std::size_t stride) : step(stride) {
            if (matFailure) throw std::bad_alloc();
        }
    };
}
#include "../../main/cpp/jni/jni_bitmap.cpp"
int main() {
    JNIEnv env;
    auto reset = [&] { infoResult = lockResult = locks = unlocks = 0; matFailure = false; env.pending = false; };
    reset();
    auto mat = loadMatFromRGBA8888Bitmap(&env, &env);
    assert(mat && mat->step == 32 && locks == 1 && unlocks == 0);
    releaseBitmapLock(&env, &env); assert(unlocks == 1);
    reset(); infoResult = -1;
    assert(!loadMatFromRGBA8888Bitmap(&env, &env) && locks == 0 && unlocks == 0 && env.pending);
    reset(); lockResult = -1;
    assert(!loadMatFromRGBA8888Bitmap(&env, &env) && unlocks == 0 && env.pending);
    reset(); matFailure = true;
    assert(!loadMatFromRGBA8888Bitmap(&env, &env) && locks == 1 && unlocks == 1 && env.pending);
    reset(); env.pending = true; lockResult = -1;
    assert(!loadMatFromRGBA8888Bitmap(&env, &env) && unlocks == 0 && env.pending);
}
