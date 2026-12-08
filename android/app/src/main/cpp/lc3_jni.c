// 안경 마이크 LC3 → PCM. google/liblc3를 감싼 얇은 JNI.
#include <jni.h>
#include <stdlib.h>
#include "lc3.h"

typedef struct { lc3_decoder_t dec; int samples; void *mem; } Dec;

JNIEXPORT jlong JNICALL Java_com_cortana_nungil_audio_Lc3_nativeNew(JNIEnv *env, jclass cls, jint dtUs, jint srHz) {
    unsigned size = lc3_decoder_size(dtUs, srHz);
    if (size == 0) return 0;
    Dec *d = (Dec *)calloc(1, sizeof(Dec));
    d->mem = malloc(size);
    d->dec = lc3_setup_decoder(dtUs, srHz, 0, d->mem);
    d->samples = lc3_frame_samples(dtUs, srHz);
    if (!d->dec) { free(d->mem); free(d); return 0; }
    return (jlong)(intptr_t)d;
}

/** in == null 이면 잃어버린 프레임을 메운다(PLC). 반환: 0 성공, 1 PLC로 채움, <0 오류 */
JNIEXPORT jint JNICALL Java_com_cortana_nungil_audio_Lc3_nativeDecode(JNIEnv *env, jclass cls, jlong h, jbyteArray in, jint off, jint len, jshortArray out, jint outOff) {
    Dec *d = (Dec *)(intptr_t)h;
    if (!d) return -10;
    if (out == NULL || (*env)->GetArrayLength(env, out) < outOff + d->samples) return -11;
    jshort *pcm = (*env)->GetShortArrayElements(env, out, NULL);
    int r;
    if (in == NULL) {
        r = lc3_decode(d->dec, NULL, 0, LC3_PCM_FORMAT_S16, pcm + outOff, 1);
    } else {
        if ((*env)->GetArrayLength(env, in) < off + len) { (*env)->ReleaseShortArrayElements(env, out, pcm, JNI_ABORT); return -12; }
        jbyte *b = (*env)->GetByteArrayElements(env, in, NULL);
        r = lc3_decode(d->dec, b + off, len, LC3_PCM_FORMAT_S16, pcm + outOff, 1);
        (*env)->ReleaseByteArrayElements(env, in, b, JNI_ABORT);
    }
    (*env)->ReleaseShortArrayElements(env, out, pcm, 0);
    return r;
}

JNIEXPORT jint JNICALL Java_com_cortana_nungil_audio_Lc3_nativeFrameSamples(JNIEnv *env, jclass cls, jlong h) {
    Dec *d = (Dec *)(intptr_t)h;
    return d ? d->samples : 0;
}

JNIEXPORT void JNICALL Java_com_cortana_nungil_audio_Lc3_nativeFree(JNIEnv *env, jclass cls, jlong h) {
    Dec *d = (Dec *)(intptr_t)h;
    if (!d) return;
    free(d->mem); free(d);
}
