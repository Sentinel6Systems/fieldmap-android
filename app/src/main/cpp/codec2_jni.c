/*
 * Fieldmap's push-to-talk: Codec 2 for voice/Codec2.kt. One encoder or decoder per handle; each
 * call takes or gives whole frames (8 kHz, 16-bit mono samples in, packed bits out, and back).
 */
#include <jni.h>
#include <stdlib.h>
#include "codec2.h"

JNIEXPORT jlong JNICALL
Java_io_github_sentinel6systems_fieldmap_voice_Codec2_create(JNIEnv *env, jclass cls, jint mode) {
    return (jlong)(intptr_t)codec2_create(mode);
}

JNIEXPORT void JNICALL
Java_io_github_sentinel6systems_fieldmap_voice_Codec2_destroy(JNIEnv *env, jclass cls, jlong h) {
    if (h) codec2_destroy((struct CODEC2 *)(intptr_t)h);
}

JNIEXPORT jint JNICALL
Java_io_github_sentinel6systems_fieldmap_voice_Codec2_samplesPerFrame(JNIEnv *env, jclass cls, jlong h) {
    return codec2_samples_per_frame((struct CODEC2 *)(intptr_t)h);
}

JNIEXPORT jint JNICALL
Java_io_github_sentinel6systems_fieldmap_voice_Codec2_bytesPerFrame(JNIEnv *env, jclass cls, jlong h) {
    return codec2_bytes_per_frame((struct CODEC2 *)(intptr_t)h);
}

/* One frame of samples (samplesPerFrame long) to one frame of bytes. */
JNIEXPORT jbyteArray JNICALL
Java_io_github_sentinel6systems_fieldmap_voice_Codec2_encode(JNIEnv *env, jclass cls, jlong h, jshortArray pcm) {
    struct CODEC2 *c2 = (struct CODEC2 *)(intptr_t)h;
    int n = codec2_samples_per_frame(c2), b = codec2_bytes_per_frame(c2);
    if ((*env)->GetArrayLength(env, pcm) < n) return NULL;
    jshort *in = (*env)->GetShortArrayElements(env, pcm, NULL);
    unsigned char out[16];
    codec2_encode(c2, out, in);
    (*env)->ReleaseShortArrayElements(env, pcm, in, JNI_ABORT);
    jbyteArray bytes = (*env)->NewByteArray(env, b);
    (*env)->SetByteArrayRegion(env, bytes, 0, b, (const jbyte *)out);
    return bytes;
}

/* One frame of bytes (bytesPerFrame long, from `offset`) to one frame of samples. */
JNIEXPORT jshortArray JNICALL
Java_io_github_sentinel6systems_fieldmap_voice_Codec2_decode(JNIEnv *env, jclass cls, jlong h, jbyteArray frame, jint offset) {
    struct CODEC2 *c2 = (struct CODEC2 *)(intptr_t)h;
    int n = codec2_samples_per_frame(c2), b = codec2_bytes_per_frame(c2);
    if (offset < 0 || (*env)->GetArrayLength(env, frame) < offset + b) return NULL;
    unsigned char in[16];
    (*env)->GetByteArrayRegion(env, frame, offset, b, (jbyte *)in);
    short *out = malloc(n * sizeof(short));
    if (out == NULL) return NULL;
    codec2_decode(c2, out, in);
    jshortArray pcm = (*env)->NewShortArray(env, n);
    (*env)->SetShortArrayRegion(env, pcm, 0, n, out);
    free(out);
    return pcm;
}
