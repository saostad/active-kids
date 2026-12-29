#include <jni.h>
#include <stdint.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <stdarg.h>
#include <pthread.h>
#include <android/log.h>

#include "libretro.h"

extern bool g_classic_collection_bcc_mode;

static uint32_t read_be32(const uint8_t *p) {
    return ((uint32_t)p[0] << 24) | ((uint32_t)p[1] << 16) | ((uint32_t)p[2] << 8) | (uint32_t)p[3];
}

/**
 * Detects Nintendo DS "Sonic Classic Collection" ROM dumps, which patch 68K Bcc.S (0x6xxx)
 * loops to Line-A (0xAxxx) / Line-F (0xFxxx) hints while leaving the Line-A/F exception
 * vectors pointed at the dummy error-halt trap.
 */
static bool detect_classic_collection_rom(const uint8_t *rom, size_t len) {
    if (!rom || len < 0x4000) return false;
    if (memcmp(rom + 0x100, "SEGA", 4) != 0) return false;
    uint32_t vec_bus = read_be32(rom + 0x08);
    uint32_t vec_a = read_be32(rom + 0x28);
    uint32_t vec_f = read_be32(rom + 0x2C);
    if (vec_a != vec_bus || vec_f != vec_bus) return false;
    /* Check for known jEnesisDS Line-A / Line-F branch replacements in boot/engine code */
    size_t scan_end = len < 0x4000 ? len - 8 : 0x4000 - 8;
    for (size_t i = 0x200; i <= scan_end; i += 2) {
        if ((rom[i] == 0xD2 && rom[i+1] == 0x58 && rom[i+2] == 0xB0 && rom[i+3] == 0x88 && rom[i+4] == 0xF4 && rom[i+5] == 0xFA) ||
            (rom[i] == 0x32 && rom[i+1] == 0x15 && rom[i+2] == 0x08 && rom[i+3] == 0x01 && rom[i+4] == 0x00 && rom[i+5] == 0x01 && rom[i+6] == 0xA6 && rom[i+7] == 0xF8) ||
            (rom[i] == 0x4A && rom[i+1] == 0x38 && rom[i+4] == 0xA6 && rom[i+5] == 0xFA && rom[i+6] == 0x4E && rom[i+7] == 0x75) ||
            (rom[i] == 0x02 && rom[i+1] == 0x40 && rom[i+2] == 0x00 && rom[i+3] == 0x08 && rom[i+4] == 0xA7 && rom[i+5] == 0xF4) ||
            (rom[i] == 0x0C && rom[i+1] == 0x00 && rom[i+2] == 0x00 && rom[i+3] == 0x80 && rom[i+4] == 0xF4 && rom[i+5] == 0xEE)) {
            return true;
        }
    }
    return false;
}

#define LOG_TAG "GenesisCore"
#define MAX_VIDEO_W 720
#define MAX_VIDEO_H 576
#define MAX_AUDIO_SHORTS (8192 * 2)

/* Bit positions shared with Kotlin GenesisButtons */
#define BTN_UP     (1 << 0)
#define BTN_DOWN   (1 << 1)
#define BTN_LEFT   (1 << 2)
#define BTN_RIGHT  (1 << 3)
#define BTN_B      (1 << 4)
#define BTN_C      (1 << 5)
#define BTN_A      (1 << 6)
#define BTN_START  (1 << 7)
#define BTN_X      (1 << 8)
#define BTN_Y      (1 << 9)
#define BTN_Z      (1 << 10)
#define BTN_MODE   (1 << 11)

static pthread_mutex_t g_mutex = PTHREAD_MUTEX_INITIALIZER;
static bool g_initialized = false;
static bool g_rom_loaded = false;

static uint16_t g_video_buf[MAX_VIDEO_W * MAX_VIDEO_H];
static int g_video_w = 320;
static int g_video_h = 224;
static bool g_video_dirty = false;

static int16_t g_audio_buf[MAX_AUDIO_SHORTS];
static int g_audio_count = 0;
static int g_sample_rate = 44100;
static double g_fps = 60.0;

static int g_input_mask[2] = {0, 0};

static void retro_log_cb(enum retro_log_level level, const char *fmt, ...) {
    int prio = ANDROID_LOG_INFO;
    switch (level) {
        case RETRO_LOG_DEBUG: prio = ANDROID_LOG_DEBUG; break;
        case RETRO_LOG_INFO:  prio = ANDROID_LOG_INFO;  break;
        case RETRO_LOG_WARN:  prio = ANDROID_LOG_WARN;  break;
        case RETRO_LOG_ERROR: prio = ANDROID_LOG_ERROR; break;
        default: break;
    }
    va_list args;
    va_start(args, fmt);
    __android_log_vprint(prio, LOG_TAG, fmt, args);
    va_end(args);
}

static bool env_cb(unsigned cmd, void *data) {
    switch (cmd) {
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
            const enum retro_pixel_format *fmt = (const enum retro_pixel_format *)data;
            return fmt && (*fmt == RETRO_PIXEL_FORMAT_RGB565);
        }
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE: {
            struct retro_log_callback *cb = (struct retro_log_callback *)data;
            if (cb) {
                cb->log = retro_log_cb;
                return true;
            }
            return false;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            struct retro_variable *var = (struct retro_variable *)data;
            if (!var || !var->key) return false;
            var->value = NULL;
            if (strcmp(var->key, "genesis_plus_gx_system_hw") == 0) {
                var->value = "auto";
                return true;
            }
            if (strcmp(var->key, "genesis_plus_gx_region_detect") == 0) {
                var->value = "auto";
                return true;
            }
            if (strcmp(var->key, "genesis_plus_gx_overscan") == 0) {
                var->value = "disabled";
                return true;
            }
            if (strcmp(var->key, "genesis_plus_gx_blargg_ntsc_filter") == 0) {
                var->value = "disabled";
                return true;
            }
            if (strcmp(var->key, "genesis_plus_gx_audio_filter") == 0) {
                var->value = "disabled";
                return true;
            }
            return false;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE: {
            bool *updated = (bool *)data;
            if (updated) *updated = false;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY: {
            const char **dir = (const char **)data;
            if (dir) *dir = NULL;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_CAN_DUPE: {
            bool *can_dupe = (bool *)data;
            if (can_dupe) *can_dupe = true;
            return true;
        }
        default:
            return false;
    }
}

static void video_refresh_cb(const void *data, unsigned width, unsigned height, size_t pitch) {
    if (!data || width == 0 || height == 0) return;
    if (width > MAX_VIDEO_W) width = MAX_VIDEO_W;
    if (height > MAX_VIDEO_H) height = MAX_VIDEO_H;

    const uint8_t *src = (const uint8_t *)data;
    uint16_t *dst = g_video_buf;
    size_t row_bytes = (size_t)width * sizeof(uint16_t);
    for (unsigned y = 0; y < height; y++) {
        memcpy(dst, src, row_bytes);
        src += pitch;
        dst += width;
    }
    g_video_w = (int)width;
    g_video_h = (int)height;
    g_video_dirty = true;
}

static void audio_sample_cb(int16_t left, int16_t right) {
    if (g_audio_count + 2 <= MAX_AUDIO_SHORTS) {
        g_audio_buf[g_audio_count++] = left;
        g_audio_buf[g_audio_count++] = right;
    }
}

static size_t audio_sample_batch_cb(const int16_t *data, size_t frames) {
    if (!data || frames == 0) return 0;
    int shorts = (int)(frames * 2);
    int avail = MAX_AUDIO_SHORTS - g_audio_count;
    if (shorts > avail) shorts = avail & ~1;
    if (shorts > 0) {
        memcpy(g_audio_buf + g_audio_count, data, (size_t)shorts * sizeof(int16_t));
        g_audio_count += shorts;
    }
    return frames;
}

static void input_poll_cb(void) {
    /* Input state is pushed from Kotlin before nativeRunFrame(). */
}

static int16_t input_state_cb(unsigned port, unsigned device, unsigned index, unsigned id) {
    (void)index;
    if (port > 1) return 0;
    if (device != RETRO_DEVICE_JOYPAD) return 0;
    int mask = g_input_mask[port];
    /* Genesis Plus GX maps Genesis B->RETRO_B, C->RETRO_A, A->RETRO_Y, Start->RETRO_START */
    switch (id) {
        case RETRO_DEVICE_ID_JOYPAD_UP:     return (mask & BTN_UP)    ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_DOWN:   return (mask & BTN_DOWN)  ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_LEFT:   return (mask & BTN_LEFT)  ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_RIGHT:  return (mask & BTN_RIGHT) ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_B:      return (mask & BTN_B)     ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_A:      return (mask & BTN_C)     ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_Y:      return (mask & BTN_A)     ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_START:  return (mask & BTN_START) ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_X:      return (mask & BTN_Y)     ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_L:      return (mask & BTN_X)     ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_R:      return (mask & BTN_Z)     ? 1 : 0;
        case RETRO_DEVICE_ID_JOYPAD_SELECT: return (mask & BTN_MODE)  ? 1 : 0;
        default: return 0;
    }
}

static void unload_locked(void) {
    if (g_rom_loaded) {
        retro_unload_game();
        g_rom_loaded = false;
    }
    if (g_initialized) {
        retro_deinit();
        g_initialized = false;
    }
    g_audio_count = 0;
    g_video_dirty = false;
    g_classic_collection_bcc_mode = false;
    g_input_mask[0] = 0;
    g_input_mask[1] = 0;
}

JNIEXPORT jboolean JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeLoadRom(
        JNIEnv *env, jclass clazz, jstring jpath, jbyteArray jromData) {
    (void)clazz;
    pthread_mutex_lock(&g_mutex);
    unload_locked();

    retro_set_environment(env_cb);
    retro_set_video_refresh(video_refresh_cb);
    retro_set_audio_sample(audio_sample_cb);
    retro_set_audio_sample_batch(audio_sample_batch_cb);
    retro_set_input_poll(input_poll_cb);
    retro_set_input_state(input_state_cb);

    retro_init();
    g_initialized = true;

    const char *path = jpath ? (*env)->GetStringUTFChars(env, jpath, NULL) : NULL;
    jsize len = (*env)->GetArrayLength(env, jromData);
    jbyte *bytes = (*env)->GetByteArrayElements(env, jromData, NULL);

    g_classic_collection_bcc_mode = detect_classic_collection_rom((const uint8_t *)bytes, (size_t)len);
    if (g_classic_collection_bcc_mode) {
        __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "Detected Sonic Classic Collection DS ROM — enabling 68K Bcc Line-A/F compatibility mode");
    }

    struct retro_game_info info;
    memset(&info, 0, sizeof(info));
    info.path = path ? path : "game.md";
    info.data = bytes;
    info.size = (size_t)len;
    info.meta = NULL;

    bool ok = retro_load_game(&info);

    (*env)->ReleaseByteArrayElements(env, jromData, bytes, JNI_ABORT);
    if (path) (*env)->ReleaseStringUTFChars(env, jpath, path);

    if (!ok) {
        unload_locked();
        pthread_mutex_unlock(&g_mutex);
        return JNI_FALSE;
    }

    g_rom_loaded = true;
    struct retro_system_av_info av;
    memset(&av, 0, sizeof(av));
    retro_get_system_av_info(&av);
    if (av.timing.sample_rate > 8000.0) {
        g_sample_rate = (int)(av.timing.sample_rate + 0.5);
    } else {
        g_sample_rate = 44100;
    }
    g_fps = (av.timing.fps > 20.0 && av.timing.fps < 120.0) ? av.timing.fps : 60.0;
    g_video_w = (av.geometry.base_width > 0) ? (int)av.geometry.base_width : 320;
    g_video_h = (av.geometry.base_height > 0) ? (int)av.geometry.base_height : 224;
    g_audio_count = 0;
    g_video_dirty = false;

    pthread_mutex_unlock(&g_mutex);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeSetInput(
        JNIEnv *env, jclass clazz, jint port, jint mask) {
    (void)env;
    (void)clazz;
    if (port < 0 || port > 1) return;
    pthread_mutex_lock(&g_mutex);
    g_input_mask[port] = (int)mask;
    pthread_mutex_unlock(&g_mutex);
}

JNIEXPORT void JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeRunFrame(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_mutex);
    if (g_rom_loaded) {
        retro_run();
    }
    pthread_mutex_unlock(&g_mutex);
}

JNIEXPORT jint JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeGetVideoWidth(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_mutex);
    int w = g_video_w;
    pthread_mutex_unlock(&g_mutex);
    return w;
}

JNIEXPORT jint JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeGetVideoHeight(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_mutex);
    int h = g_video_h;
    pthread_mutex_unlock(&g_mutex);
    return h;
}

JNIEXPORT jboolean JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeCopyVideoRgb565(
        JNIEnv *env, jclass clazz, jobject directByteBuffer) {
    (void)clazz;
    if (!directByteBuffer) return JNI_FALSE;
    void *dst = (*env)->GetDirectBufferAddress(env, directByteBuffer);
    jlong cap = (*env)->GetDirectBufferCapacity(env, directByteBuffer);
    if (!dst || cap <= 0) return JNI_FALSE;

    pthread_mutex_lock(&g_mutex);
    if (!g_video_dirty) {
        pthread_mutex_unlock(&g_mutex);
        return JNI_FALSE;
    }
    size_t bytes = (size_t)g_video_w * (size_t)g_video_h * sizeof(uint16_t);
    if ((jlong)bytes <= cap) {
        memcpy(dst, g_video_buf, bytes);
        g_video_dirty = false;
        pthread_mutex_unlock(&g_mutex);
        return JNI_TRUE;
    }
    pthread_mutex_unlock(&g_mutex);
    return JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeDrainAudio(
        JNIEnv *env, jclass clazz, jshortArray dstArray) {
    (void)clazz;
    if (!dstArray) return 0;
    jsize cap = (*env)->GetArrayLength(env, dstArray);
    pthread_mutex_lock(&g_mutex);
    int count = g_audio_count;
    if (count > cap) count = cap;
    if (count > 0) {
        (*env)->SetShortArrayRegion(env, dstArray, 0, count, g_audio_buf);
        int remain = g_audio_count - count;
        if (remain > 0) {
            memmove(g_audio_buf, g_audio_buf + count, (size_t)remain * sizeof(int16_t));
        }
        g_audio_count = remain;
    }
    pthread_mutex_unlock(&g_mutex);
    return count;
}

JNIEXPORT jint JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeGetSampleRate(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_mutex);
    int sr = g_sample_rate;
    pthread_mutex_unlock(&g_mutex);
    return sr;
}

JNIEXPORT jdouble JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeGetFps(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_mutex);
    double fps = g_fps;
    pthread_mutex_unlock(&g_mutex);
    return fps;
}

JNIEXPORT void JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeReset(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_mutex);
    if (g_rom_loaded) {
        retro_reset();
        g_audio_count = 0;
    }
    pthread_mutex_unlock(&g_mutex);
}

JNIEXPORT jbyteArray JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeSerialize(JNIEnv *env, jclass clazz) {
    (void)clazz;
    pthread_mutex_lock(&g_mutex);
    if (!g_rom_loaded) {
        pthread_mutex_unlock(&g_mutex);
        return NULL;
    }
    size_t size = retro_serialize_size();
    if (size == 0) {
        pthread_mutex_unlock(&g_mutex);
        return NULL;
    }
    void *buf = malloc(size);
    if (!buf) {
        pthread_mutex_unlock(&g_mutex);
        return NULL;
    }
    bool ok = retro_serialize(buf, size);
    pthread_mutex_unlock(&g_mutex);
    if (!ok) {
        free(buf);
        return NULL;
    }
    jbyteArray out = (*env)->NewByteArray(env, (jsize)size);
    if (out) {
        (*env)->SetByteArrayRegion(env, out, 0, (jsize)size, (const jbyte *)buf);
    }
    free(buf);
    return out;
}

JNIEXPORT jboolean JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeUnserialize(
        JNIEnv *env, jclass clazz, jbyteArray jdata) {
    (void)clazz;
    if (!jdata) return JNI_FALSE;
    jsize len = (*env)->GetArrayLength(env, jdata);
    jbyte *bytes = (*env)->GetByteArrayElements(env, jdata, NULL);
    pthread_mutex_lock(&g_mutex);
    bool ok = g_rom_loaded && retro_unserialize(bytes, (size_t)len);
    if (ok) g_audio_count = 0;
    pthread_mutex_unlock(&g_mutex);
    (*env)->ReleaseByteArrayElements(env, jdata, bytes, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_activekids_game_motion_GenesisCore_nativeUnload(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_mutex);
    unload_locked();
    pthread_mutex_unlock(&g_mutex);
}
