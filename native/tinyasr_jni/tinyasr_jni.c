/*
 * JNI bridge from com.formom.app.asr.TinyAsrNative to the tinyasr C API
 * (include/tinyasr.h and include/tinylid.h).
 *
 * This file is compiled into libtinyasr_jni.so for each Android ABI (and, for
 * host unit tests, for the build machine) and statically linked with
 * libtinyasr.a built from the tinyasr crate.
 */
#include <jni.h>
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "tinyasr.h"
#include "tinylid.h"

static __thread char g_err[512] = "";

static void set_err(const char *msg) {
    snprintf(g_err, sizeof g_err, "%s", msg ? msg : "");
}

/* Monotonic clock in seconds for tinyasr live sessions. */
static double mono_clock(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double) ts.tv_sec + (double) ts.tv_nsec / 1e9;
}

static char *copy_jstring(JNIEnv *env, jstring s) {
    if (s == NULL) return NULL;
    const char *chars = (*env)->GetStringUTFChars(env, s, NULL);
    if (chars == NULL) return NULL;
    char *out = strdup(chars);
    (*env)->ReleaseStringUTFChars(env, s, chars);
    return out;
}

static jstring new_jstring(JNIEnv *env, const char *s) {
    if (s == NULL) return NULL;
    return (*env)->NewStringUTF(env, s);
}

static unsigned char *read_file(const char *path, size_t *len_out) {
    FILE *f = fopen(path, "rb");
    if (f == NULL) return NULL;
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); return NULL; }
    long len = ftell(f);
    if (len <= 0) { fclose(f); return NULL; }
    if (fseek(f, 0, SEEK_SET) != 0) { fclose(f); return NULL; }
    unsigned char *buf = (unsigned char *) malloc((size_t) len);
    if (buf == NULL) { fclose(f); return NULL; }
    size_t got = fread(buf, 1, (size_t) len, f);
    fclose(f);
    if (got != (size_t) len) { free(buf); return NULL; }
    *len_out = got;
    return buf;
}

/* --- model loading ------------------------------------------------------- */

JNIEXPORT jint JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeVersion(JNIEnv *env, jclass cls) {
    (void) env; (void) cls;
    return (jint) tinyasr_version();
}

JNIEXPORT jlong JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeLoad(
    JNIEnv *env, jclass cls, jstring asr_path, jstring vad_path, jstring para_path, jint threads) {
    (void) cls;
    char *asr = copy_jstring(env, asr_path);
    char *vad = copy_jstring(env, vad_path);
    char *para = copy_jstring(env, para_path);
    if (asr == NULL || vad == NULL) {
        set_err("missing model path");
        free(asr); free(vad); free(para);
        return 0;
    }
    char err[512] = "";
    tinyasr_models *m = tinyasr_load_file(asr, vad, err, sizeof err);
    if (m == NULL) {
        set_err(err[0] ? err : "tinyasr_load_file failed");
        free(asr); free(vad); free(para);
        return 0;
    }
    if (para != NULL && para[0] != '\0') {
        if (!tinyasr_set_para_file(m, para, err, sizeof err)) {
            /* Paragraph model is optional: keep going without it. */
            set_err(err);
        }
    }
    tinyasr_set_threads(m, (uint32_t) (threads < 1 ? 1 : threads));
    free(asr); free(vad); free(para);
    set_err("");
    return (jlong) (intptr_t) m;
}

JNIEXPORT void JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeModelsFree(JNIEnv *env, jclass cls, jlong models) {
    (void) env; (void) cls;
    tinyasr_free((tinyasr_models *) (intptr_t) models);
}

JNIEXPORT jint JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeLangCount(JNIEnv *env, jclass cls, jlong models) {
    (void) env; (void) cls;
    return (jint) tinyasr_lang_count((const tinyasr_models *) (intptr_t) models);
}

JNIEXPORT jstring JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeLang(JNIEnv *env, jclass cls, jlong models, jint index) {
    (void) cls;
    return new_jstring(env, tinyasr_lang((const tinyasr_models *) (intptr_t) models, (uint32_t) index));
}

/* --- language identification (tinylid) ----------------------------------- */

JNIEXPORT jlong JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeLidLoad(
    JNIEnv *env, jclass cls, jstring lid_path, jstring vad_path, jint threads) {
    (void) cls;
    char *lid_p = copy_jstring(env, lid_path);
    char *vad_p = copy_jstring(env, vad_path);
    if (lid_p == NULL || vad_p == NULL) {
        set_err("missing tinylid path");
        free(lid_p); free(vad_p);
        return 0;
    }
    size_t lid_len = 0, vad_len = 0;
    unsigned char *lid_bytes = read_file(lid_p, &lid_len);
    unsigned char *vad_bytes = read_file(vad_p, &vad_len);
    free(lid_p); free(vad_p);
    if (lid_bytes == NULL || vad_bytes == NULL) {
        set_err("cannot read tinylid model or VAD model");
        free(lid_bytes); free(vad_bytes);
        return 0;
    }
    TinylidModel *m = tinylid_load(lid_bytes, lid_len);
    free(lid_bytes);
    if (m == NULL) {
        set_err("tinylid_load failed: invalid model file");
        free(vad_bytes);
        return 0;
    }
    if (tinylid_set_vad(m, vad_bytes, vad_len) != 0) {
        set_err("tinylid_set_vad failed: invalid VAD file");
        tinylid_free(m);
        free(vad_bytes);
        return 0;
    }
    free(vad_bytes);
    tinylid_set_threads(m, (uint32_t) (threads < 1 ? 1 : threads));
    set_err("");
    return (jlong) (intptr_t) m;
}

JNIEXPORT void JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeLidFree(JNIEnv *env, jclass cls, jlong lid) {
    (void) env; (void) cls;
    tinylid_free((TinylidModel *) (intptr_t) lid);
}

/* Returns "code\tprobability" (for example "fa\t0.9873") or null (no speech). */
JNIEXPORT jstring JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeLidDetect(
    JNIEnv *env, jclass cls, jlong lid, jfloatArray pcm, jint len, jstring candidates) {
    (void) cls;
    if (lid == 0 || pcm == NULL || len <= 0) return NULL;
    jfloat *buf = (jfloat *) malloc(sizeof(jfloat) * (size_t) len);
    if (buf == NULL) { set_err("out of memory"); return NULL; }
    (*env)->GetFloatArrayRegion(env, pcm, 0, len, buf);
    char *cand = copy_jstring(env, candidates);
    char lang[32] = "";
    float p = 0.0f;
    int r = tinylid_detect((const TinylidModel *) (intptr_t) lid, buf, (size_t) len,
                           cand, lang, sizeof lang, &p);
    free(cand);
    free(buf);
    if (r != 1) return NULL;
    char out[64];
    snprintf(out, sizeof out, "%s\t%.4f", lang, (double) p);
    return new_jstring(env, out);
}

/* --- live streaming session ---------------------------------------------- */

JNIEXPORT jlong JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeSessionNew(
    JNIEnv *env, jclass cls, jlong models, jstring lang, jint beam, jboolean low_cpu) {
    (void) cls;
    if (models == 0) { set_err("models are not loaded"); return 0; }
    char *l = copy_jstring(env, lang);
    if (l == NULL) { set_err("missing language"); return 0; }
    char err[512] = "";
    tinyasr_session *s = tinyasr_session_new(
        (const tinyasr_models *) (intptr_t) models, l, mono_clock, (uint32_t) beam,
        low_cpu ? 1 : 0, err, sizeof err);
    free(l);
    if (s == NULL) {
        set_err(err[0] ? err : "tinyasr_session_new failed");
        return 0;
    }
    set_err("");
    return (jlong) (intptr_t) s;
}

JNIEXPORT jstring JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeSessionPush(
    JNIEnv *env, jclass cls, jlong session, jfloatArray pcm, jint offset, jint len) {
    (void) cls;
    if (session == 0 || pcm == NULL || len <= 0) return new_jstring(env, "[]");
    jfloat *buf = (jfloat *) malloc(sizeof(jfloat) * (size_t) len);
    if (buf == NULL) { set_err("out of memory"); return NULL; }
    (*env)->GetFloatArrayRegion(env, pcm, offset, len, buf);
    const char *events = tinyasr_session_push((tinyasr_session *) (intptr_t) session, buf, (size_t) len);
    free(buf);
    return new_jstring(env, events);
}

JNIEXPORT jstring JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeSessionFinish(JNIEnv *env, jclass cls, jlong session) {
    (void) cls;
    if (session == 0) return new_jstring(env, "[]");
    return new_jstring(env, tinyasr_session_finish((tinyasr_session *) (intptr_t) session));
}

JNIEXPORT void JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeSessionFree(JNIEnv *env, jclass cls, jlong session) {
    (void) env; (void) cls;
    tinyasr_session_free((tinyasr_session *) (intptr_t) session);
}

/* --- recorded audio / segment transcription ------------------------------ */

JNIEXPORT jlong JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeFileNew(
    JNIEnv *env, jclass cls, jlong models, jstring lang, jint beam) {
    (void) cls;
    if (models == 0) { set_err("models are not loaded"); return 0; }
    char *l = copy_jstring(env, lang);
    if (l == NULL) { set_err("missing language"); return 0; }
    char err[512] = "";
    tinyasr_file *f = tinyasr_file_new(
        (const tinyasr_models *) (intptr_t) models, l, (uint32_t) beam, err, sizeof err);
    free(l);
    if (f == NULL) {
        set_err(err[0] ? err : "tinyasr_file_new failed");
        return 0;
    }
    set_err("");
    return (jlong) (intptr_t) f;
}

JNIEXPORT void JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeFilePush(
    JNIEnv *env, jclass cls, jlong file, jfloatArray pcm, jint offset, jint len) {
    (void) cls;
    if (file == 0 || pcm == NULL || len <= 0) return;
    jfloat *buf = (jfloat *) malloc(sizeof(jfloat) * (size_t) len);
    if (buf == NULL) return;
    (*env)->GetFloatArrayRegion(env, pcm, offset, len, buf);
    tinyasr_file_push((tinyasr_file *) (intptr_t) file, buf, (size_t) len);
    free(buf);
}

JNIEXPORT void JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeFileFinish(JNIEnv *env, jclass cls, jlong file) {
    (void) env; (void) cls;
    if (file != 0) tinyasr_file_finish((tinyasr_file *) (intptr_t) file);
}

JNIEXPORT jstring JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeFileNext(JNIEnv *env, jclass cls, jlong file) {
    (void) cls;
    if (file == 0) return NULL;
    return new_jstring(env, tinyasr_file_next((tinyasr_file *) (intptr_t) file));
}

JNIEXPORT jfloat JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeFilePosition(JNIEnv *env, jclass cls, jlong file) {
    (void) env; (void) cls;
    if (file == 0) return -1.0f;
    return (jfloat) tinyasr_file_position((const tinyasr_file *) (intptr_t) file);
}

JNIEXPORT void JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeFileFree(JNIEnv *env, jclass cls, jlong file) {
    (void) env; (void) cls;
    tinyasr_file_free((tinyasr_file *) (intptr_t) file);
}

JNIEXPORT jstring JNICALL
Java_com_formom_app_asr_TinyAsrNative_nativeLastError(JNIEnv *env, jclass cls) {
    (void) cls;
    return new_jstring(env, g_err);
}
