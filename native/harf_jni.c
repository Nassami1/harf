// Harf — JNI bridge to tinyasr (GPL-3.0-or-later)
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>
#include "tinyasr.h"

#define TAG "HarfNative"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static int pin_to_big_cores(void) {
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
}

static jstring jstr(JNIEnv *env, const char *s) {
    if (s == NULL) return NULL;
    return (*env)->NewStringUTF(env, s);
}

JNIEXPORT jint JNICALL
Java_app_harf_voice_NativeAsr_pinBigCores(JNIEnv *env, jclass cls) {
    return pin_to_big_cores();
}

JNIEXPORT jlong JNICALL
Java_app_harf_voice_NativeAsr_load(JNIEnv *env, jclass cls, jstring asr, jstring vad, jstring par, jint threads) {
    char err[512] = {0};
    const char *a = (*env)->GetStringUTFChars(env, asr, NULL);
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    tinyasr_models *m = tinyasr_load_file(a, v, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, asr, a);
    (*env)->ReleaseStringUTFChars(env, vad, v);
    if (m == NULL) { LOGE("load failed: %s", err); return 0; }
    if (par != NULL) {
        const char *p = (*env)->GetStringUTFChars(env, par, NULL);
        if (!tinyasr_set_para_file(m, p, err, sizeof err)) LOGE("para failed: %s", err);
        (*env)->ReleaseStringUTFChars(env, par, p);
    }
    tinyasr_set_threads(m, threads > 0 ? (uint32_t) threads : 1);
    return (jlong) (intptr_t) m;
}

JNIEXPORT void JNICALL
Java_app_harf_voice_NativeAsr_free(JNIEnv *env, jclass cls, jlong m) {
    tinyasr_free((tinyasr_models *) (intptr_t) m);
}

JNIEXPORT jlong JNICALL
Java_app_harf_voice_NativeAsr_sessionNew(JNIEnv *env, jclass cls, jlong m, jstring lang, jint beam, jboolean lowCpu) {
    char err[512] = {0};
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    tinyasr_session *s = tinyasr_session_new((tinyasr_models *) (intptr_t) m, l, NULL, (uint32_t) beam,
                                             lowCpu ? 1 : 0, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    if (s == NULL) LOGE("session failed: %s", err);
    return (jlong) (intptr_t) s;
}

JNIEXPORT jstring JNICALL
Java_app_harf_voice_NativeAsr_push(JNIEnv *env, jclass cls, jlong s, jfloatArray pcm, jint n) {
    jfloat *buf = (*env)->GetFloatArrayElements(env, pcm, NULL);
    const char *r = tinyasr_session_push((tinyasr_session *) (intptr_t) s, buf, (size_t) n);
    (*env)->ReleaseFloatArrayElements(env, pcm, buf, JNI_ABORT);
    return jstr(env, r);
}

JNIEXPORT jstring JNICALL
Java_app_harf_voice_NativeAsr_finish(JNIEnv *env, jclass cls, jlong s) {
    return jstr(env, tinyasr_session_finish((tinyasr_session *) (intptr_t) s));
}

JNIEXPORT void JNICALL
Java_app_harf_voice_NativeAsr_setContext(JNIEnv *env, jclass cls, jlong s, jstring title) {
    if (title == NULL) { tinyasr_session_set_context((tinyasr_session *) (intptr_t) s, NULL, NULL, NULL, 0); return; }
    const char *t = (*env)->GetStringUTFChars(env, title, NULL);
    tinyasr_session_set_context((tinyasr_session *) (intptr_t) s, t, NULL, NULL, 0);
    (*env)->ReleaseStringUTFChars(env, title, t);
}

JNIEXPORT void JNICALL
Java_app_harf_voice_NativeAsr_sessionFree(JNIEnv *env, jclass cls, jlong s) {
    tinyasr_session_free((tinyasr_session *) (intptr_t) s);
}
