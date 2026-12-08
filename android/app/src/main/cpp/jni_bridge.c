// Java <-> C. Class com.sunky.doom.Native.
#include <jni.h>
#include <stdlib.h>
#include "port.h"

#define JNI(ret, name) JNIEXPORT ret JNICALL Java_com_sunky_doom_Native_##name

JNI(void, start)(JNIEnv *env, jclass cls, jstring waddir, jstring homedir)
{
    const char *w = (*env)->GetStringUTFChars(env, waddir, NULL);
    const char *h = (*env)->GetStringUTFChars(env, homedir, NULL);
    (void)cls;
    port_start(w, h);	// copies both strings
    (*env)->ReleaseStringUTFChars(env, waddir, w);
    (*env)->ReleaseStringUTFChars(env, homedir, h);
}

JNI(void, key)(JNIEnv *e, jclass c, jboolean down, jint key) { (void)e; (void)c; port_key(down, key); }
JNI(void, turn)(JNIEnv *e, jclass c, jint dx) { (void)e; (void)c; port_turn(dx); }
JNI(void, move)(JNIEnv *e, jclass c, jfloat f, jfloat s) { (void)e; (void)c; port_move(f, s); }
JNI(void, weapon)(JNIEnv *e, jclass c, jint d) { (void)e; (void)c; port_weapon(d); }
JNI(void, pause)(JNIEnv *e, jclass c, jboolean p) { (void)e; (void)c; port_pause(p); }
JNI(jint, state)(JNIEnv *e, jclass c) { (void)e; (void)c; return port_state(); }

JNI(jint, frame)(JNIEnv *env, jclass cls, jintArray pixels, jint last)
{
    static uint32_t buf[PORT_W * PORT_H];
    int n;
    (void)cls;
    n = port_frame(buf, last);
    if (n != last)
	(*env)->SetIntArrayRegion(env, pixels, 0, PORT_W * PORT_H, (const jint *)buf);
    return n;
}

JNI(void, audio)(JNIEnv *env, jclass cls, jshortArray out)
{
    static int16_t buf[4096];
    int len = (*env)->GetArrayLength(env, out);
    (void)cls;
    if (len > 4096)
	len = 4096;
    port_audio(buf, len / 2);
    (*env)->SetShortArrayRegion(env, out, 0, len, buf);
}
