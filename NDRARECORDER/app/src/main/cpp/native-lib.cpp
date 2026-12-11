#include <jni.h>
#include <cmath>
#include <cstdint>
#include <ctime>
#include <algorithm>

namespace {

inline float clampFloat(float v, float lo, float hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

// Smooth hyperbolic tangent soft-clipping curve.
// Linear below 0.55 (-5.2 dBFS), smoothly saturating toward [-1.0, 1.0] above.
inline float softClipSample(float x, float drive) {
    const float absX = std::fabs(x);
    if (absX <= 0.55f) {
        return x;
    }
    const float norm = std::tanh(drive);
    const float shaped = std::tanh(x * drive) / norm;
    return clampFloat(shaped, -0.9999f, 0.9999f);
}

} // namespace

extern "C" {

/**
 * Mixes internal PCM16 and microphone PCM16 buffers in-place into outPcm,
 * applies soft-clipping limiter if enabled, and writes telemetry to outStats:
 *   outStats[0] = internalRmsDb (-60.0f .. 0.0f)
 *   outStats[1] = micRmsDb (-60.0f .. 0.0f)
 *   outStats[2] = masterPeakDb (-60.0f .. 0.0f)
 *   outStats[3] = limiterEngaged (0.0f or 1.0f)
 */
JNIEXPORT void JNICALL
Java_com_example_rec120_record_AudioEngine_nativeMixAndSoftClipPcm16(
    JNIEnv* env,
    jobject /* this */,
    jshortArray internalPcm,
    jboolean hasInternal,
    jfloat internalGain,
    jshortArray micPcm,
    jboolean hasMic,
    jfloat micGain,
    jboolean softClipEnabled,
    jint sampleCount,
    jshortArray outPcm,
    jfloatArray outStats
) {
    if (sampleCount <= 0 || outPcm == nullptr) return;

    jshort* internalPtr = (hasInternal && internalPcm != nullptr)
        ? env->GetShortArrayElements(internalPcm, nullptr)
        : nullptr;
    jshort* micPtr = (hasMic && micPcm != nullptr)
        ? env->GetShortArrayElements(micPcm, nullptr)
        : nullptr;
    jshort* outPtr = env->GetShortArrayElements(outPcm, nullptr);

    if (outPtr == nullptr) {
        if (internalPtr) env->ReleaseShortArrayElements(internalPcm, internalPtr, JNI_ABORT);
        if (micPtr) env->ReleaseShortArrayElements(micPcm, micPtr, JNI_ABORT);
        return;
    }

    double sumSqInternal = 0.0;
    double sumSqMic = 0.0;
    float masterPeak = 0.0f;
    bool limiterEngaged = false;
    constexpr float kInv32768 = 1.0f / 32768.0f;
    constexpr float kDrive = 1.45f;

    for (jint i = 0; i < sampleCount; ++i) {
        const float sInt = internalPtr != nullptr ? (static_cast<float>(internalPtr[i]) * kInv32768) : 0.0f;
        const float sMic = micPtr != nullptr ? (static_cast<float>(micPtr[i]) * kInv32768) : 0.0f;

        const float gInt = sInt * internalGain;
        const float gMic = sMic * micGain;

        sumSqInternal += static_cast<double>(gInt * gInt);
        sumSqMic += static_cast<double>(gMic * gMic);

        float mixed = gInt + gMic;
        if (softClipEnabled) {
            if (std::fabs(mixed) > 0.65f) {
                limiterEngaged = true;
            }
            mixed = softClipSample(mixed, kDrive);
        } else {
            if (std::fabs(mixed) > 0.99f) {
                limiterEngaged = true;
            }
            mixed = clampFloat(mixed, -1.0f, 1.0f);
        }

        const float absMixed = std::fabs(mixed);
        if (absMixed > masterPeak) {
            masterPeak = absMixed;
        }

        const int32_t quantized = static_cast<int32_t>(std::lrintf(mixed * 32767.0f));
        outPtr[i] = static_cast<jshort>(std::clamp(quantized, -32768, 32767));
    }

    if (internalPtr != nullptr) {
        env->ReleaseShortArrayElements(internalPcm, internalPtr, JNI_ABORT);
    }
    if (micPtr != nullptr) {
        env->ReleaseShortArrayElements(micPcm, micPtr, JNI_ABORT);
    }
    env->ReleaseShortArrayElements(outPcm, outPtr, 0);

    if (outStats != nullptr && env->GetArrayLength(outStats) >= 4) {
        auto toDb = [](double rms) -> float {
            if (rms <= 0.00001) return -60.0f;
            float db = static_cast<float>(20.0 * std::log10(rms));
            return clampFloat(db, -60.0f, 0.0f);
        };

        const double rmsInt = std::sqrt(sumSqInternal / static_cast<double>(sampleCount));
        const double rmsMic = std::sqrt(sumSqMic / static_cast<double>(sampleCount));

        float stats[4] = {
            hasInternal ? toDb(rmsInt) : -60.0f,
            hasMic ? toDb(rmsMic) : -60.0f,
            toDb(static_cast<double>(masterPeak)),
            limiterEngaged ? 1.0f : 0.0f
        };
        env->SetFloatArrayRegion(outStats, 0, 4, stats);
    }
}

JNIEXPORT jlong JNICALL
Java_com_example_rec120_record_AudioEngine_nativeGetMonotonicNanos(
    JNIEnv* /* env */,
    jobject /* this */
) {
    struct timespec ts {};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<jlong>(ts.tv_sec) * 1000000000LL + static_cast<jlong>(ts.tv_nsec);
}

} // extern "C"
