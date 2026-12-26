#include <jni.h>
#include <whisper.h>

#include <algorithm>
#include <atomic>
#include <cctype>
#include <stdexcept>
#include <string>
#include <vector>

namespace {

struct UtfChars {
    JNIEnv *env;
    jstring value;
    const char *chars;

    UtfChars(JNIEnv *env, jstring value) : env(env), value(value), chars(env->GetStringUTFChars(value, nullptr)) {}

    ~UtfChars() {
        if (chars != nullptr) {
            env->ReleaseStringUTFChars(value, chars);
        }
    }
};

std::string trim(std::string value) {
    const auto first = std::find_if_not(value.begin(), value.end(), [](unsigned char character) {
        return std::isspace(character) != 0;
    });
    const auto last = std::find_if_not(value.rbegin(), value.rend(), [](unsigned char character) {
        return std::isspace(character) != 0;
    }).base();
    if (first >= last) {
        return {};
    }
    return std::string(first, last);
}

std::atomic<bool> aborted{false};

// La taille du contexte audio suit la durée : 1500 trames pour 30 s, avec une marge.
// Une phrase de trois secondes n’est donc plus encodée comme une demi-minute de silence.
int audioContext(size_t samples) {
    const double seconds = static_cast<double>(samples) / WHISPER_SAMPLE_RATE;
    if (seconds >= 24.0) {
        return 0;
    }
    const int frames = static_cast<int>(seconds * 50.0) + 192;
    return std::min(1500, std::max(512, (frames + 63) / 64 * 64));
}

std::string transcribe(whisper_context *context, const float *samples, size_t count,
                       const std::string &language, int threads, bool quick) {
    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::max(1, threads);
    params.language = language.empty() ? "auto" : language.c_str();
    params.detect_language = false;
    params.translate = false;
    params.no_context = true;
    params.no_timestamps = quick;
    params.suppress_nst = true;
    params.audio_ctx = quick ? audioContext(count) : 0;
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.abort_callback = [](void *) { return aborted.load(); };
    if (whisper_full(context, params, samples, static_cast<int>(count)) != 0) {
        throw std::runtime_error(aborted.load() ? "Transcription interrompue" : "Échec de l’inférence Whisper");
    }
    std::string transcript;
    const int segments = whisper_full_n_segments(context);
    for (int index = 0; index < segments; ++index) {
        const char *text = whisper_full_get_segment_text(context, index);
        if (text != nullptr) {
            transcript += text;
        }
    }
    return trim(transcript);
}

void throwJava(JNIEnv *env, const std::string &message) {
    if (env->ExceptionCheck()) {
        return;
    }
    jclass exceptionClass = env->FindClass("java/lang/IllegalStateException");
    if (exceptionClass != nullptr) {
        env->ThrowNew(exceptionClass, message.c_str());
        env->DeleteLocalRef(exceptionClass);
    }
}

}

extern "C" {

JNIEXPORT jlong JNICALL
Java_fr_minot_ai_WhisperNative_nativeOpen(JNIEnv *env, jobject, jstring modelPath) {
    UtfChars model(env, modelPath);
    if (model.chars == nullptr) {
        return 0;
    }
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    params.flash_attn = false;
    whisper_context *context = whisper_init_from_file_with_params(model.chars, params);
    if (context == nullptr) {
        throwJava(env, "Chargement du modèle Whisper impossible");
    }
    return reinterpret_cast<jlong>(context);
}

JNIEXPORT void JNICALL
Java_fr_minot_ai_WhisperNative_nativeClose(JNIEnv *, jobject, jlong handle) {
    whisper_free(reinterpret_cast<whisper_context *>(handle));
}

JNIEXPORT void JNICALL
Java_fr_minot_ai_WhisperNative_nativeAbort(JNIEnv *, jobject, jboolean value) {
    aborted.store(value == JNI_TRUE);
}

// Le texte revient en octets UTF-8 : NewStringUTF n’accepte pas les caractères hors du plan de base.
JNIEXPORT jbyteArray JNICALL
Java_fr_minot_ai_WhisperNative_nativeRun(JNIEnv *env, jobject, jlong handle, jfloatArray audio,
                                         jstring language, jint threads, jboolean quick) {
    try {
        auto *context = reinterpret_cast<whisper_context *>(handle);
        if (context == nullptr || audio == nullptr) {
            throw std::runtime_error("Moteur Whisper indisponible");
        }
        UtfChars lang(env, language);
        const jsize count = env->GetArrayLength(audio);
        std::vector<float> samples(static_cast<size_t>(count));
        env->GetFloatArrayRegion(audio, 0, count, samples.data());
        const std::string text = transcribe(context, samples.data(), samples.size(),
                                            lang.chars == nullptr ? "auto" : lang.chars, threads, quick == JNI_TRUE);
        jbyteArray result = env->NewByteArray(static_cast<jsize>(text.size()));
        if (result != nullptr) {
            env->SetByteArrayRegion(result, 0, static_cast<jsize>(text.size()),
                                    reinterpret_cast<const jbyte *>(text.data()));
        }
        return result;
    } catch (const std::exception &error) {
        throwJava(env, error.what());
    } catch (...) {
        throwJava(env, "Erreur native inattendue");
    }
    return nullptr;
}

}
