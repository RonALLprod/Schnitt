#include <jni.h>

#include <atomic>
#include <memory>
#include <new>
#include <vector>

#include "bs_roformer/inference.h"

namespace {

struct Job {
    std::unique_ptr<Inference> engine;
    std::atomic<bool> cancel{false};
};

Job *job(jlong handle) { return reinterpret_cast<Job *>(handle); }

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_app_absentmotion_audio_StemsNative_nativeLoad(JNIEnv *env, jclass, jstring path) {
    const char *chars = path ? env->GetStringUTFChars(path, nullptr) : nullptr;
    if (!chars) return 0;
    Job *result = nullptr;
    try {
        auto engine = std::make_unique<Inference>(chars);
        result = new (std::nothrow) Job{std::move(engine)};
    } catch (...) {
        result = nullptr;
    }
    env->ReleaseStringUTFChars(path, chars);
    return reinterpret_cast<jlong>(result);
}

extern "C" JNIEXPORT jintArray JNICALL
Java_app_absentmotion_audio_StemsNative_nativeDefaults(JNIEnv *env, jclass, jlong handle) {
    Job *j = job(handle);
    if (!j) return nullptr;
    jintArray out = env->NewIntArray(2);
    if (!out) return nullptr;
    jint values[2] = {j->engine->GetDefaultChunkSize(), j->engine->GetDefaultNumOverlap()};
    env->SetIntArrayRegion(out, 0, 2, values);
    return out;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_app_absentmotion_audio_StemsNative_nativeProcess(JNIEnv *env, jclass, jlong handle, jfloatArray pcm,
                                                      jint chunk, jint overlap, jobject progress) {
    Job *j = job(handle);
    if (!j || !pcm) return nullptr;
    const jsize length = env->GetArrayLength(pcm);
    jfloat *data = env->GetFloatArrayElements(pcm, nullptr);
    if (!data) return nullptr;
    std::vector<float> input(data, data + length);
    env->ReleaseFloatArrayElements(pcm, data, JNI_ABORT);

    jmethodID accept = nullptr;
    if (progress) {
        jclass listener = env->GetObjectClass(progress);
        accept = listener ? env->GetMethodID(listener, "accept", "(I)V") : nullptr;
        if (listener) env->DeleteLocalRef(listener);
    }

    // The engine calls the progress callback from its postprocessor thread,
    // which is not attached to the JVM, so that thread only stores the value.
    // The cancel callback runs on this (JVM) thread and delivers it there.
    std::atomic<int> pending{-1};
    const auto deliver = [&]() {
        const int value = pending.exchange(-1);
        if (value >= 0 && accept) env->CallVoidMethod(progress, accept, value);
    };
    std::vector<std::vector<float>> stems;
    try {
        stems = j->engine->Process(input, chunk, overlap,
            [&](float value) { pending.store(static_cast<int>(value * 1000.0f)); },
            [&]() { deliver(); return j->cancel.load(); });
        deliver();
    } catch (...) {
        return nullptr;
    }

    jclass array = env->FindClass("[F");
    if (!array) return nullptr;
    jobjectArray out = env->NewObjectArray(static_cast<jsize>(stems.size()), array, nullptr);
    for (size_t i = 0; i < stems.size() && out; i++) {
        jfloatArray stem = env->NewFloatArray(static_cast<jsize>(stems[i].size()));
        if (!stem) break;
        env->SetFloatArrayRegion(stem, 0, static_cast<jsize>(stems[i].size()), stems[i].data());
        env->SetObjectArrayElement(out, static_cast<jsize>(i), stem);
        env->DeleteLocalRef(stem);
    }
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_app_absentmotion_audio_StemsNative_nativeCancel(JNIEnv *, jclass, jlong handle) {
    Job *j = job(handle);
    if (j) j->cancel.store(true);
}

extern "C" JNIEXPORT void JNICALL
Java_app_absentmotion_audio_StemsNative_nativeClose(JNIEnv *, jclass, jlong handle) {
    delete job(handle);
}
