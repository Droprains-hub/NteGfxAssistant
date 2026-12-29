#include <jni.h>
#include <android/bitmap.h>
#include <stdint.h>
#include <string.h>

// iOrange/bcdec 80859ed3b7afb1c527a2a99d70c61457bea72d0c, MIT.
#define BCDEC_STATIC
#define BCDEC_IMPLEMENTATION
#include "bcdec.h"

typedef void (*DecodeBlock)(const void *, void *, int);

static jboolean decode_rgba(JNIEnv *env, jbyteArray data, jint format, jobject bitmap,
                            const AndroidBitmapInfo *info) {
    if ((*env)->GetArrayLength(env, data) != info->width * info->height * 4) return JNI_FALSE;
    void *pixels;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) return JNI_FALSE;
    const int red = (format == 9 || format == 10) ? 2 : 0;
    for (unsigned y = 0; y < info->height; ++y) {
        uint8_t *dst = (uint8_t *)pixels + y * info->stride;
        (*env)->GetByteArrayRegion(env, data, y * info->width * 4, info->width * 4, (jbyte *)dst);
        for (unsigned x = 0; x < info->width; ++x, dst += 4) {
            const int alpha = format >= 10 ? 255 : dst[3];
            const int r = dst[red], b = dst[2 - red];
            dst[0] = (r * alpha + 127) / 255;
            dst[1] = (dst[1] * alpha + 127) / 255;
            dst[2] = (b * alpha + 127) / 255;
            dst[3] = alpha;
        }
    }
    AndroidBitmap_unlockPixels(env, bitmap);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_yunxi_ntegfx_wuwa_DdsDecoder_decode(JNIEnv *env, jobject self, jbyteArray data,
                                           jint format, jobject bitmap) {
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.width > 4096 ||
        info.height > 4096 || info.stride < info.width * 4) return JNI_FALSE;
    if (format >= 8 && format <= 11) return decode_rgba(env, data, format, bitmap, &info);
    DecodeBlock decode;
    switch (format) {
        case 1: decode = bcdec_bc1; break;
        case 2: decode = bcdec_bc2; break;
        case 3: decode = bcdec_bc3; break;
        case 4: decode = bcdec_bc4; break;
        case 5: decode = bcdec_bc5; break;
        case 7: decode = bcdec_bc7; break;
        default: return JNI_FALSE;
    }
    const int block_bytes = (format == 1 || format == 4) ? 8 : 16;
    const int channels = format == 4 ? 1 : format == 5 ? 2 : 4;
    const int size = ((info.width + 3) / 4) * ((info.height + 3) / 4) * block_bytes;
    if ((*env)->GetArrayLength(env, data) != size) return JNI_FALSE;
    jbyte *src = (*env)->GetByteArrayElements(env, data, NULL);
    if (!src) return JNI_FALSE;
    void *pixels = NULL;
    const int result = AndroidBitmap_lockPixels(env, bitmap, &pixels);
    if (result == ANDROID_BITMAP_RESULT_SUCCESS) {
        int offset = 0;
        for (unsigned y = 0; y < info.height; y += 4) {
            for (unsigned x = 0; x < info.width; x += 4) {
                uint64_t input[2];
                _Alignas(8) uint8_t block[64];
                memcpy(input, src + offset, block_bytes);
                offset += block_bytes;
                decode(input, block, channels * 4);
                // Crop partial blocks at mip edges. Android bitmaps store premultiplied RGBA.
                for (unsigned row = 0; row < 4 && y + row < info.height; ++row) {
                    uint8_t *dst = (uint8_t *)pixels + (y + row) * info.stride + x * 4;
                    for (unsigned col = 0; col < 4 && x + col < info.width; ++col) {
                        const uint8_t *p = block + (row * 4 + col) * channels;
                        const int alpha = channels == 4 ? p[3] : 255;
                        *dst++ = (p[0] * alpha + 127) / 255;
                        *dst++ = channels == 1 ? p[0] : (p[1] * alpha + 127) / 255;
                        *dst++ = channels == 4 ? (p[2] * alpha + 127) / 255 : channels == 1 ? p[0] : 0;
                        *dst++ = alpha;
                    }
                }
            }
        }
        AndroidBitmap_unlockPixels(env, bitmap);
    }
    (*env)->ReleaseByteArrayElements(env, data, src, JNI_ABORT);
    return result == ANDROID_BITMAP_RESULT_SUCCESS;
}
