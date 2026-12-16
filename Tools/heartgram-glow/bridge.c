#include <jni.h>
#include <stdint.h>
#include <stdlib.h>

extern int32_t hg_blur(uint32_t *, size_t, size_t, size_t, size_t);

JNIEXPORT jboolean JNICALL Java_app_heartgram_animations_GlowNative_tryBlur(
        JNIEnv *env, jclass type, jintArray in, jintArray out, jint w, jint h, jint pad) {
    (void)type;
    if (!in || !out || w<1 || w>64 || h<1 || h>128 ||
        !(pad==12 || pad==22 || pad==36 || pad==56 || pad==76)) return JNI_FALSE;
    const jint src = w*h, dst = (w+2*pad)*(h+2*pad);
    if ((*env)->GetArrayLength(env,in) != src ||
        (*env)->GetArrayLength(env,out) != dst) return JNI_FALSE;
    // One JNI entry, one input copy, one output copy. No managed array pinned
    // across the blur. Scratch lives on one call and is always freed here.
    size_t count = (size_t)src + 2u*(size_t)dst;
    uint32_t *buffer = calloc(count,sizeof(uint32_t));
    if (!buffer) return JNI_FALSE;
    jboolean ok = JNI_FALSE;
    (*env)->GetIntArrayRegion(env,in,0,src,(jint *)buffer);
    if (!(*env)->ExceptionCheck(env) && hg_blur(buffer,count,w,h,pad)) {
        (*env)->SetIntArrayRegion(env,out,0,dst,(const jint *)(buffer+src));
        ok = !(*env)->ExceptionCheck(env);
    }
    free(buffer);
    return ok;
}
