/*
 * Yosemite Arcade — low-latency sound output for streams (AAudio, Android 8+).
 *
 * The TV's normal HDMI sound path (Dolby MS12 mixer, "deep buffer") adds ~230 ms, and Android
 * refuses AudioTrack its fast output on the Google TV Streamer. AAudio in low-latency mode can use
 * the MMAP / fast output instead. Java decodes Opus to 16-bit PCM and writes it here; AAudio's
 * callback pulls it from a small ring buffer.
 *
 * Ring: single writer (Java decode thread), single reader (AAudio callback), lock-free.
 * Level control: the callback starts playing once `target` frames are queued; if the queue grows
 * past `high` (sender clock a bit fast, or a burst after a network hiccup) it drops back to target.
 */
#include <jni.h>
#include <aaudio/AAudio.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <android/log.h>

#define TAG "ArcadeTV"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

typedef struct {
    AAudioStream *stream;
    int channels, rate;
    int16_t *ring;          /* capacity frames * channels */
    int capacity;           /* frames, power of two */
    /* Frame counters (monotonic). 32 bits on armeabi-v7a, so they wrap after about 24.8 h at 48 kHz:
     * harmless, because only the unsigned difference wr - rd is used, and the ring index is masked by
     * a power-of-two capacity, which divides 2^32. */
    atomic_ulong wr, rd;
    atomic_int target, high;
    atomic_int playing;     /* 0 = filling up to target, 1 = playing */
    /* Totals handed to Java: 64 bits on every ABI. A 32-bit long would go negative after about 12 h. */
    atomic_llong underruns;  /* callbacks that ran out */
    atomic_llong silentFrames;
    atomic_llong dropped;    /* frames dropped to bring the level down */
    atomic_llong played;
    atomic_int gainQ8;      /* volume 0..256 */
    atomic_int quiet;       /* the server said the game went silent: running dry isn't a dropout */
    atomic_int disconnected; /* the output device went away (HDMI re-sync, receiver switched): reopen */
} Out;

/* The sound callback must never take a lock: 64-bit atomics have to be lock-free on every ABI built
 * (armv7-a does them with ldrexd/strexd). */
_Static_assert(ATOMIC_LLONG_LOCK_FREE == 2, "64-bit atomics would take a lock in the sound callback");

static aaudio_data_callback_result_t onData(AAudioStream *s, void *user, void *audio, int32_t n) {
    Out *o = (Out *) user;
    int16_t *dst = (int16_t *) audio;
    int ch = o->channels;
    unsigned long r = atomic_load_explicit(&o->rd, memory_order_relaxed);
    unsigned long w = atomic_load_explicit(&o->wr, memory_order_acquire);
    long level = (long) (w - r);
    if (!atomic_load(&o->playing)) {
        if (level >= atomic_load(&o->target)) { atomic_store(&o->playing, 1); atomic_store(&o->quiet, 0); } /* sound again */
        else { memset(dst, 0, (size_t) n * ch * 2); atomic_fetch_add(&o->silentFrames, n); return AAUDIO_CALLBACK_RESULT_CONTINUE; }
    }
    int high = atomic_load(&o->high), target = atomic_load(&o->target);
    if (level > high) { /* far too much queued (a burst after a hiccup): skip straight back to the target */
        long drop = level - target;
        r += drop; level -= drop;
        atomic_fetch_add(&o->dropped, drop);
    } else if (level > target + o->rate / 100 && level > n) {
        /* a bit above target (more than 10 ms): leave out one sample per callback (~0.5%, inaudible)
           so the delay creeps back to the target instead of staying high */
        r += 1; level -= 1;
        atomic_fetch_add(&o->dropped, 1);
    }
    int take = level < n ? (int) level : n;
    int mask = o->capacity - 1, gain = atomic_load(&o->gainQ8);
    for (int i = 0; i < take; i++) {
        const int16_t *src = o->ring + ((r + i) & mask) * ch;
        if (gain >= 256) memcpy(dst + i * ch, src, (size_t) ch * 2);
        else for (int c = 0; c < ch; c++) dst[i * ch + c] = (int16_t) ((src[c] * gain) >> 8);
    }
    if (take < n) { /* ran dry: silence, and wait for the queue to refill to the target */
        memset(dst + take * ch, 0, (size_t) (n - take) * ch * 2);
        if (!atomic_load(&o->quiet)) atomic_fetch_add(&o->underruns, 1);
        atomic_fetch_add(&o->silentFrames, n - take);
        atomic_store(&o->playing, 0);
    }
    atomic_store_explicit(&o->rd, r + take, memory_order_release);
    atomic_fetch_add(&o->played, take);
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

static void onError(AAudioStream *s, void *user, aaudio_result_t error) {
    Out *o = (Out *) user;
    atomic_store(&o->disconnected, 1); /* the Java side closes this output and opens a new one */
    LOGI("audio: output lost (%s)", AAudio_convertResultToText(error));
}

/* plain: no low-latency path (test only: the slow output a device gives when its fast one is taken). */
static AAudioStream *openStream(Out *o, aaudio_sharing_mode_t share, int plain) {
    AAudioStreamBuilder *b;
    if (AAudio_createStreamBuilder(&b) != AAUDIO_OK) return NULL;
    AAudioStreamBuilder_setDirection(b, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setPerformanceMode(b, plain ? AAUDIO_PERFORMANCE_MODE_NONE : AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setSharingMode(b, share);
    AAudioStreamBuilder_setFormat(b, AAUDIO_FORMAT_PCM_I16);
    AAudioStreamBuilder_setChannelCount(b, o->channels);
    AAudioStreamBuilder_setSampleRate(b, o->rate);
    /* No usage (GAME) or content type: those calls are Android 9's, and this library is built for API 26, so the
       stream has AAudio's defaults. Setting them would take __builtin_available and weak symbols, and a listen on
       a real TV, since the usage can change which output the device picks. */
    AAudioStreamBuilder_setDataCallback(b, onData, o);
    AAudioStreamBuilder_setErrorCallback(b, onError, o);
    AAudioStream *s = NULL;
    aaudio_result_t res = AAudioStreamBuilder_openStream(b, &s);
    AAudioStreamBuilder_delete(b);
    if (res != AAUDIO_OK) { LOGI("audio: open (%s) failed: %s", share == AAUDIO_SHARING_MODE_EXCLUSIVE ? "exclusive" : "shared", AAudio_convertResultToText(res)); return NULL; }
    if (AAudioStream_getSampleRate(s) != o->rate || AAudioStream_getChannelCount(s) != o->channels) {
        LOGI("audio: device wants %d Hz / %d ch, not %d / %d", AAudioStream_getSampleRate(s), AAudioStream_getChannelCount(s), o->rate, o->channels);
        AAudioStream_close(s);
        return NULL;
    }
    return s;
}

/* Test only (debug mode): a game's first output is the slow one, as when the fast one is taken. */
static int slowFirst = 0;

JNIEXPORT void JNICALL
Java_com_yosemite_arcade_NativeAudio_debugSlowFirst(JNIEnv *env, jclass cls, jboolean on) { slowFirst = on ? 1 : 0; }

/*
 * fastOnly: only the exclusive (MMAP) output will do. Asked for exclusive, AAudio itself falls back to a shared
 * stream when the fast output is taken and still says OK, so the stream's own sharing mode is what tells. Used to
 * look for the fast output again while a game plays on the slow one: a stream that isn't it is closed unstarted,
 * and nothing is heard of the attempt.
 */
JNIEXPORT jlong JNICALL
Java_com_yosemite_arcade_NativeAudio_open(JNIEnv *env, jclass cls, jint rate, jint channels, jint targetFrames, jint highFrames, jboolean fastOnly) {
    Out *o = calloc(1, sizeof(Out));
    if (!o) return 0;
    o->rate = rate; o->channels = channels;
    o->capacity = 16384; /* ~340 ms at 48 kHz */
    o->ring = calloc((size_t) o->capacity * channels, sizeof(int16_t));
    atomic_init(&o->target, targetFrames);
    atomic_init(&o->high, highFrames);
    atomic_init(&o->gainQ8, 256);
    int plain = slowFirst && !fastOnly;
    o->stream = openStream(o, plain ? AAUDIO_SHARING_MODE_SHARED : AAUDIO_SHARING_MODE_EXCLUSIVE, plain);
    if (fastOnly && o->stream && AAudioStream_getSharingMode(o->stream) != AAUDIO_SHARING_MODE_EXCLUSIVE) {
        AAudioStream_close(o->stream);
        o->stream = NULL;
    }
    if (!o->stream && !fastOnly) o->stream = openStream(o, AAUDIO_SHARING_MODE_SHARED, 0);
    if (!o->stream || !o->ring) { if (o->stream) AAudioStream_close(o->stream); free(o->ring); free(o); return 0; }
    /* smallest buffer that holds: two bursts */
    int burst = AAudioStream_getFramesPerBurst(o->stream);
    AAudioStream_setBufferSizeInFrames(o->stream, burst * 2);
    if (AAudioStream_requestStart(o->stream) != AAUDIO_OK) { AAudioStream_close(o->stream); free(o->ring); free(o); return 0; }
    LOGI("audio: AAudio %s, %s, burst %d, buffer %d / %d frames",
         AAudioStream_getSharingMode(o->stream) == AAUDIO_SHARING_MODE_EXCLUSIVE ? "exclusive" : "shared",
         AAudioStream_getPerformanceMode(o->stream) == AAUDIO_PERFORMANCE_MODE_LOW_LATENCY ? "low latency" : "normal",
         burst, AAudioStream_getBufferSizeInFrames(o->stream), AAudioStream_getBufferCapacityInFrames(o->stream));
    return (jlong) (intptr_t) o;
}

/** Queue interleaved 16-bit samples; returns frames accepted (drops what doesn't fit). */
JNIEXPORT jint JNICALL
Java_com_yosemite_arcade_NativeAudio_write(JNIEnv *env, jclass cls, jlong h, jshortArray pcm, jint frames) {
    Out *o = (Out *) (intptr_t) h;
    if (!o) return 0;
    unsigned long w = atomic_load_explicit(&o->wr, memory_order_relaxed);
    unsigned long r = atomic_load_explicit(&o->rd, memory_order_acquire);
    int space = o->capacity - (int) (w - r);
    int n = frames < space ? frames : space;
    int held = (int) ((*env)->GetArrayLength(env, pcm) / o->channels); /* never past the end of Java's array */
    if (n > held) n = held;
    if (n <= 0) return 0;
    jshort *src = (*env)->GetPrimitiveArrayCritical(env, pcm, NULL);
    if (!src) return 0; /* (out of memory: SA-D3) */
    int mask = o->capacity - 1, ch = o->channels;
    for (int i = 0; i < n; i++) memcpy(o->ring + ((w + i) & mask) * ch, src + i * ch, (size_t) ch * 2);
    (*env)->ReleasePrimitiveArrayCritical(env, pcm, src, JNI_ABORT);
    atomic_store_explicit(&o->wr, w + n, memory_order_release);
    return n;
}

/**
 * out: [0] queued frames, [1] underruns, [2] dropped frames, [3] output latency (us, from timestamps,
 * -1 unknown), [4] exclusive (1/0), [5] low latency (1/0), [6] burst frames, [7] buffer frames,
 * [8] AAudio xruns, [9] played frames, [10] silent frames, [11] output lost (1/0).
 */
JNIEXPORT void JNICALL
Java_com_yosemite_arcade_NativeAudio_stats(JNIEnv *env, jclass cls, jlong h, jlongArray out) {
    Out *o = (Out *) (intptr_t) h;
    if (!o) return;
    jlong v[12];
    v[0] = (jlong) (long) (atomic_load(&o->wr) - atomic_load(&o->rd));
    v[1] = atomic_load(&o->underruns);
    v[2] = atomic_load(&o->dropped);
    v[3] = -1;
    int64_t pos = 0, t = 0;
    if (AAudioStream_getTimestamp(o->stream, CLOCK_MONOTONIC, &pos, &t) == AAUDIO_OK) {
        struct timespec ts; clock_gettime(CLOCK_MONOTONIC, &ts);
        int64_t now = ts.tv_sec * 1000000000LL + ts.tv_nsec;
        int64_t written = AAudioStream_getFramesWritten(o->stream);
        /* frames handed to the device but not yet heard, minus the time since that timestamp */
        int64_t us = (written - pos) * 1000000LL / o->rate - (now - t) / 1000;
        v[3] = us < 0 ? 0 : us;
    }
    v[4] = AAudioStream_getSharingMode(o->stream) == AAUDIO_SHARING_MODE_EXCLUSIVE;
    v[5] = AAudioStream_getPerformanceMode(o->stream) == AAUDIO_PERFORMANCE_MODE_LOW_LATENCY;
    v[6] = AAudioStream_getFramesPerBurst(o->stream);
    v[7] = AAudioStream_getBufferSizeInFrames(o->stream);
    v[8] = AAudioStream_getXRunCount(o->stream);
    v[9] = atomic_load(&o->played);
    v[10] = atomic_load(&o->silentFrames);
    v[11] = atomic_load(&o->disconnected);
    (*env)->SetLongArrayRegion(env, out, 0, 12, v);
}

JNIEXPORT void JNICALL
Java_com_yosemite_arcade_NativeAudio_setLevels(JNIEnv *env, jclass cls, jlong h, jint targetFrames, jint highFrames) {
    Out *o = (Out *) (intptr_t) h;
    if (!o) return;
    atomic_store(&o->target, targetFrames);
    atomic_store(&o->high, highFrames);
}

JNIEXPORT void JNICALL
Java_com_yosemite_arcade_NativeAudio_setGain(JNIEnv *env, jclass cls, jlong h, jint gainQ8) {
    Out *o = (Out *) (intptr_t) h;
    if (o) atomic_store(&o->gainQ8, gainQ8 < 0 ? 0 : gainQ8 > 256 ? 256 : gainQ8);
}

JNIEXPORT void JNICALL
Java_com_yosemite_arcade_NativeAudio_setQuiet(JNIEnv *env, jclass cls, jlong h) {
    Out *o = (Out *) (intptr_t) h;
    if (o) atomic_store(&o->quiet, 1);
}

JNIEXPORT void JNICALL
Java_com_yosemite_arcade_NativeAudio_close(JNIEnv *env, jclass cls, jlong h) {
    Out *o = (Out *) (intptr_t) h;
    if (!o) return;
    AAudioStream_requestStop(o->stream);
    /* requestStop doesn't wait: on some Android 8/9 builds a data callback still running would read o->ring after
       the free below (SA-D1). Wait (at most 200 ms) until it has stopped, as Oboe does. */
    aaudio_stream_state_t st = AAudioStream_getState(o->stream);
    for (int i = 0; i < 2 && (st == AAUDIO_STREAM_STATE_STARTED || st == AAUDIO_STREAM_STATE_STOPPING); i++) {
        if (AAudioStream_waitForStateChange(o->stream, st, &st, 100 * 1000000LL) != AAUDIO_OK) break;
    }
    AAudioStream_close(o->stream);
    free(o->ring);
    free(o);
}
