#include <jni.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <android/log.h>
#include "cactus.h"

#define LOG_TAG "SkydroidNeedle"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static pthread_mutex_t g_cactus_mutex = PTHREAD_MUTEX_INITIALIZER;
static unsigned char* g_model_buf = NULL;
static size_t g_model_size = 0;

static jstring make_jstring(JNIEnv* env, const char* s) {
    return (*env)->NewStringUTF(env, s ? s : "");
}

static unsigned char* read_file_all(const char* path, size_t* out_size) {
    FILE* f = fopen(path, "rb");
    if (!f) {
        LOGE("Failed to open %s: %s", path, strerror(errno));
        return NULL;
    }
    if (fseek(f, 0, SEEK_END) != 0) {
        fclose(f);
        return NULL;
    }
    long len = ftell(f);
    if (len <= 0) {
        fclose(f);
        return NULL;
    }
    if (fseek(f, 0, SEEK_SET) != 0) {
        fclose(f);
        return NULL;
    }
    unsigned char* buf = (unsigned char*)malloc((size_t)len);
    if (!buf) {
        fclose(f);
        return NULL;
    }
    size_t read_total = 0;
    while (read_total < (size_t)len) {
        size_t n = fread(buf + read_total, 1, (size_t)len - read_total, f);
        if (n == 0) break;
        read_total += n;
    }
    fclose(f);
    if (read_total != (size_t)len) {
        free(buf);
        return NULL;
    }
    *out_size = read_total;
    return buf;
}

JNIEXPORT jint JNICALL
Java_com_skydroid_offline_NeedleNative_nativeLoadFile(JNIEnv* env, jclass clazz, jstring pathObj) {
    (void)clazz;
    if (!pathObj) return -1;
    const char* path = (*env)->GetStringUTFChars(env, pathObj, NULL);
    if (!path) return -1;

    pthread_mutex_lock(&g_cactus_mutex);
    size_t size = 0;
    unsigned char* buf = read_file_all(path, &size);
    (*env)->ReleaseStringUTFChars(env, pathObj, path);
    if (!buf) {
        pthread_mutex_unlock(&g_cactus_mutex);
        return -2;
    }
    int rc = cactus_load(buf, (unsigned long long)size);
    if (rc >= 0) {
        /* Keep buffer alive in case engine references memory directly. */
        unsigned char* old = g_model_buf;
        g_model_buf = buf;
        g_model_size = size;
        if (old) free(old);
        LOGI("Loaded .cact archive (%zu bytes), models mask=%d", size, cactus_models());
    } else {
        LOGE("cactus_load failed (%d): %s", rc, cactus_last_error() ? cactus_last_error() : "unknown");
        free(buf);
    }
    pthread_mutex_unlock(&g_cactus_mutex);
    return rc;
}

JNIEXPORT jint JNICALL
Java_com_skydroid_offline_NeedleNative_nativeLoadExtraFile(JNIEnv* env, jclass clazz, jstring pathObj) {
    (void)clazz;
    if (!pathObj) return -1;
    const char* path = (*env)->GetStringUTFChars(env, pathObj, NULL);
    if (!path) return -1;

    pthread_mutex_lock(&g_cactus_mutex);
    size_t size = 0;
    unsigned char* buf = read_file_all(path, &size);
    (*env)->ReleaseStringUTFChars(env, pathObj, path);
    if (!buf) {
        pthread_mutex_unlock(&g_cactus_mutex);
        return -2;
    }
    int rc = cactus_load(buf, (unsigned long long)size);
    if (rc < 0) {
        LOGE("cactus_load extra failed (%d): %s", rc, cactus_last_error() ? cactus_last_error() : "unknown");
        free(buf);
    } else {
        LOGI("Loaded extra .cact (%zu bytes), models mask=%d", size, cactus_models());
    }
    pthread_mutex_unlock(&g_cactus_mutex);
    return rc;
}

JNIEXPORT jint JNICALL
Java_com_skydroid_offline_NeedleNative_nativeModels(JNIEnv* env, jclass clazz) {
    (void)env; (void)clazz;
    pthread_mutex_lock(&g_cactus_mutex);
    int mask = cactus_models();
    pthread_mutex_unlock(&g_cactus_mutex);
    return mask;
}

JNIEXPORT jstring JNICALL
Java_com_skydroid_offline_NeedleNative_nativeLastError(JNIEnv* env, jclass clazz) {
    (void)clazz;
    pthread_mutex_lock(&g_cactus_mutex);
    const char* err = cactus_last_error();
    jstring out = make_jstring(env, err ? err : "");
    pthread_mutex_unlock(&g_cactus_mutex);
    return out;
}

JNIEXPORT void JNICALL
Java_com_skydroid_offline_NeedleNative_nativeSetThreads(JNIEnv* env, jclass clazz, jint threads) {
    (void)env; (void)clazz;
    pthread_mutex_lock(&g_cactus_mutex);
    cactus_set_threads((int)threads);
    pthread_mutex_unlock(&g_cactus_mutex);
}

JNIEXPORT void JNICALL
Java_com_skydroid_offline_NeedleNative_nativeReset(JNIEnv* env, jclass clazz) {
    (void)env; (void)clazz;
    pthread_mutex_lock(&g_cactus_mutex);
    cactus_reset();
    pthread_mutex_unlock(&g_cactus_mutex);
}

JNIEXPORT jint JNICALL
Java_com_skydroid_offline_NeedleNative_nativeInit(
    JNIEnv* env, jclass clazz,
    jstring systemPromptObj, jstring toolsJsonObj, jstring toolIndexPathObj
) {
    (void)clazz;
    const char* sys = systemPromptObj ? (*env)->GetStringUTFChars(env, systemPromptObj, NULL) : "";
    const char* tools = toolsJsonObj ? (*env)->GetStringUTFChars(env, toolsJsonObj, NULL) : "[]";
    const char* idx = toolIndexPathObj ? (*env)->GetStringUTFChars(env, toolIndexPathObj, NULL) : NULL;

    pthread_mutex_lock(&g_cactus_mutex);
    int rc = cactus_init(sys, tools, idx);
    pthread_mutex_unlock(&g_cactus_mutex);

    if (systemPromptObj && sys) (*env)->ReleaseStringUTFChars(env, systemPromptObj, sys);
    if (toolsJsonObj && tools) (*env)->ReleaseStringUTFChars(env, toolsJsonObj, tools);
    if (toolIndexPathObj && idx) (*env)->ReleaseStringUTFChars(env, toolIndexPathObj, idx);
    return rc;
}

JNIEXPORT jstring JNICALL
Java_com_skydroid_offline_NeedleNative_nativeComplete(
    JNIEnv* env, jclass clazz, jstring inputObj, jint maxNewTokens
) {
    (void)clazz;
    if (!inputObj) return NULL;
    const char* input = (*env)->GetStringUTFChars(env, inputObj, NULL);
    if (!input) return NULL;

    const int cap = 65536;
    char* out = (char*)calloc(1, (size_t)cap);
    if (!out) {
        (*env)->ReleaseStringUTFChars(env, inputObj, input);
        return NULL;
    }

    pthread_mutex_lock(&g_cactus_mutex);
    int rc = cactus_complete(input, NULL, 0, (int)maxNewTokens, out, cap);
    const char* err = (rc < 0) ? cactus_last_error() : NULL;
    pthread_mutex_unlock(&g_cactus_mutex);

    (*env)->ReleaseStringUTFChars(env, inputObj, input);

    jstring result;
    if (rc < 0) {
        LOGE("cactus_complete failed (%d): %s", rc, err ? err : "unknown");
        result = NULL;
    } else {
        result = make_jstring(env, out);
    }
    free(out);
    return result;
}

JNIEXPORT jfloatArray JNICALL
Java_com_skydroid_offline_NeedleNative_nativeEmbed(JNIEnv* env, jclass clazz, jstring inputObj) {
    (void)clazz;
    if (!inputObj) return NULL;
    const char* input = (*env)->GetStringUTFChars(env, inputObj, NULL);
    if (!input) return NULL;

    const int cap = 2048;
    float* out = (float*)calloc((size_t)cap, sizeof(float));
    if (!out) {
        (*env)->ReleaseStringUTFChars(env, inputObj, input);
        return NULL;
    }

    pthread_mutex_lock(&g_cactus_mutex);
    int count = cactus_embed(input, NULL, 0, out, cap);
    pthread_mutex_unlock(&g_cactus_mutex);

    (*env)->ReleaseStringUTFChars(env, inputObj, input);

    if (count <= 0) {
        free(out);
        return NULL;
    }
    if (count > cap) count = cap;
    jfloatArray arr = (*env)->NewFloatArray(env, (jsize)count);
    if (arr) {
        (*env)->SetFloatArrayRegion(env, arr, 0, (jsize)count, out);
    }
    free(out);
    return arr;
}

JNIEXPORT jstring JNICALL
Java_com_skydroid_offline_NeedleNative_nativeTranscribe(
    JNIEnv* env, jclass clazz, jfloatArray pcmObj, jstring languageObj, jstring keywordsObj
) {
    (void)clazz;
    if (!pcmObj) return NULL;
    jsize len = (*env)->GetArrayLength(env, pcmObj);
    jfloat* pcm = (*env)->GetFloatArrayElements(env, pcmObj, NULL);
    if (!pcm) return NULL;

    const char* lang = languageObj ? (*env)->GetStringUTFChars(env, languageObj, NULL) : NULL;
    const char* kw = keywordsObj ? (*env)->GetStringUTFChars(env, keywordsObj, NULL) : NULL;

    const int cap = 65536;
    char* out = (char*)calloc(1, (size_t)cap);
    jstring result = NULL;
    if (out) {
        pthread_mutex_lock(&g_cactus_mutex);
        int rc = cactus_transcribe(pcm, (int)len, lang, kw, 0, out, cap);
        pthread_mutex_unlock(&g_cactus_mutex);
        if (rc >= 0) result = make_jstring(env, out);
        free(out);
    }

    if (languageObj && lang) (*env)->ReleaseStringUTFChars(env, languageObj, lang);
    if (keywordsObj && kw) (*env)->ReleaseStringUTFChars(env, keywordsObj, kw);
    (*env)->ReleaseFloatArrayElements(env, pcmObj, pcm, JNI_ABORT);
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_skydroid_offline_NeedleNative_nativeStreamTranscribeProcess(
    JNIEnv* env, jclass clazz, jfloatArray pcmObj, jstring languageObj, jstring keywordsObj
) {
    (void)clazz;
    if (!pcmObj) return NULL;
    jsize len = (*env)->GetArrayLength(env, pcmObj);
    jfloat* pcm = (*env)->GetFloatArrayElements(env, pcmObj, NULL);
    if (!pcm) return NULL;

    const char* lang = languageObj ? (*env)->GetStringUTFChars(env, languageObj, NULL) : NULL;
    const char* kw = keywordsObj ? (*env)->GetStringUTFChars(env, keywordsObj, NULL) : NULL;

    const int cap = 32768;
    char* out = (char*)calloc(1, (size_t)cap);
    jstring result = NULL;
    if (out) {
        pthread_mutex_lock(&g_cactus_mutex);
        int rc = cactus_stream_transcribe_process(pcm, (int)len, lang, kw, out, cap);
        pthread_mutex_unlock(&g_cactus_mutex);
        if (rc >= 0) result = make_jstring(env, out);
        free(out);
    }

    if (languageObj && lang) (*env)->ReleaseStringUTFChars(env, languageObj, lang);
    if (keywordsObj && kw) (*env)->ReleaseStringUTFChars(env, keywordsObj, kw);
    (*env)->ReleaseFloatArrayElements(env, pcmObj, pcm, JNI_ABORT);
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_skydroid_offline_NeedleNative_nativeStreamTranscribeStop(JNIEnv* env, jclass clazz) {
    (void)clazz;
    const int cap = 32768;
    char* out = (char*)calloc(1, (size_t)cap);
    if (!out) return NULL;

    pthread_mutex_lock(&g_cactus_mutex);
    int rc = cactus_stream_transcribe_stop(out, cap);
    pthread_mutex_unlock(&g_cactus_mutex);

    jstring result = (rc >= 0) ? make_jstring(env, out) : NULL;
    free(out);
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_skydroid_offline_NeedleNative_nativeDescribe(
    JNIEnv* env, jclass clazz, jbyteArray rgbObj, jint width, jint height, jstring optionsObj
) {
    (void)clazz;
    if (!rgbObj || width <= 0 || height <= 0) return NULL;
    jbyte* rgb = (*env)->GetByteArrayElements(env, rgbObj, NULL);
    if (!rgb) return NULL;
    const char* opts = optionsObj ? (*env)->GetStringUTFChars(env, optionsObj, NULL) : NULL;

    const int cap = 65536;
    char* out = (char*)calloc(1, (size_t)cap);
    jstring result = NULL;
    if (out) {
        pthread_mutex_lock(&g_cactus_mutex);
        int rc = cactus_describe((const unsigned char*)rgb, (int)width, (int)height, opts, "en", NULL, out, cap);
        pthread_mutex_unlock(&g_cactus_mutex);
        if (rc >= 0) result = make_jstring(env, out);
        free(out);
    }

    if (optionsObj && opts) (*env)->ReleaseStringUTFChars(env, optionsObj, opts);
    (*env)->ReleaseByteArrayElements(env, rgbObj, rgb, JNI_ABORT);
    return result;
}
