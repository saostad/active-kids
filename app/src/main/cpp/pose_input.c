#include <android/bitmap.h>
#include <jni.h>
#include "pose_pixels.h"

JNIEXPORT jboolean JNICALL
Java_com_activekids_pose_YoloInput_pack(JNIEnv *env, jobject self, jobject bitmap,
                                      jint rotation, jfloat scale, jfloat pad_x, jfloat pad_y,
                                      jfloatArray output) {
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || !info.width || !info.height ||
        info.stride < 4 * info.width || (*env)->GetArrayLength(env, output) != 3 * YOLO_EDGE * YOLO_EDGE)
        return JNI_FALSE;

    void *pixels;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS)
        return JNI_FALSE;

    // No allocation, blocking or other JNI calls while the output array is pinned.
    float *out = (*env)->GetPrimitiveArrayCritical(env, output, NULL);
    if (out) {
        pack_pose_pixels(pixels, info.width, info.height, info.stride, rotation, scale, pad_x, pad_y, out);
        (*env)->ReleasePrimitiveArrayCritical(env, output, out, 0);
    }
    int status = AndroidBitmap_unlockPixels(env, bitmap);
    return out && status == ANDROID_BITMAP_RESULT_SUCCESS;
}
