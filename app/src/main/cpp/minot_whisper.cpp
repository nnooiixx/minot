#include <jni.h>
#include <whisper.h>

#include <algorithm>
#include <cctype>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <iterator>
#include <limits>
#include <memory>
#include <stdexcept>
#include <string>
#include <thread>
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

struct ContextDeleter {
    void operator()(whisper_context *context) const {
        if (context != nullptr) {
            whisper_free(context);
        }
    }
};

uint16_t readU16(const unsigned char *data) {
    return static_cast<uint16_t>(data[0]) |
           static_cast<uint16_t>(data[1] << 8);
}

uint32_t readU32(const unsigned char *data) {
    return static_cast<uint32_t>(data[0]) |
           (static_cast<uint32_t>(data[1]) << 8) |
           (static_cast<uint32_t>(data[2]) << 16) |
           (static_cast<uint32_t>(data[3]) << 24);
}

std::vector<float> readWav(const std::string &path) {
    std::ifstream input(path, std::ios::binary);
    if (!input) {
        throw std::runtime_error("Impossible d’ouvrir le fichier WAV");
    }
    std::vector<unsigned char> bytes(
            (std::istreambuf_iterator<char>(input)),
            std::istreambuf_iterator<char>());
    if (bytes.size() < 44 || std::memcmp(bytes.data(), "RIFF", 4) != 0 ||
        std::memcmp(bytes.data() + 8, "WAVE", 4) != 0) {
        throw std::runtime_error("En-tête WAV invalide");
    }

    bool validFormat = false;
    const unsigned char *audioData = nullptr;
    uint32_t audioSize = 0;
    size_t offset = 12;
    while (offset + 8 <= bytes.size()) {
        const unsigned char *chunk = bytes.data() + offset;
        const uint32_t chunkSize = readU32(chunk + 4);
        const size_t contentOffset = offset + 8;
        if (chunkSize > bytes.size() - contentOffset) {
            throw std::runtime_error("Chunk WAV tronqué");
        }
        if (std::memcmp(chunk, "fmt ", 4) == 0 && chunkSize >= 16) {
            const unsigned char *format = bytes.data() + contentOffset;
            validFormat = readU16(format) == 1 &&
                          readU16(format + 2) == 1 &&
                          readU32(format + 4) == 16000 &&
                          readU16(format + 14) == 16;
        } else if (std::memcmp(chunk, "data", 4) == 0) {
            audioData = bytes.data() + contentOffset;
            audioSize = chunkSize;
        }
        offset = contentOffset + chunkSize + (chunkSize & 1);
    }

    if (!validFormat || audioData == nullptr || audioSize == 0 || audioSize % 2 != 0) {
        throw std::runtime_error("WAV attendu: PCM 16 bits, mono, 16 kHz");
    }
    const size_t sampleCount = audioSize / 2;
    if (sampleCount > static_cast<size_t>(std::numeric_limits<int>::max())) {
        throw std::runtime_error("Enregistrement trop long");
    }

    std::vector<float> samples;
    samples.reserve(sampleCount);
    for (size_t index = 0; index < sampleCount; ++index) {
        const uint16_t raw = readU16(audioData + index * 2);
        const int32_t signedValue = raw >= 32768 ? static_cast<int32_t>(raw) - 65536 : raw;
        samples.push_back(static_cast<float>(signedValue) / 32768.0f);
    }
    return samples;
}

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

std::string transcribe(const std::string &modelPath, const std::string &audioPath, const std::string &language) {
    const std::vector<float> samples = readWav(audioPath);
    whisper_context_params contextParams = whisper_context_default_params();
    contextParams.use_gpu = false;
    contextParams.flash_attn = false;
    std::unique_ptr<whisper_context, ContextDeleter> context(
            whisper_init_from_file_with_params(modelPath.c_str(), contextParams));
    if (!context) {
        throw std::runtime_error("Chargement du modèle Whisper impossible");
    }

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    const unsigned int hardwareThreads = std::thread::hardware_concurrency();
    params.n_threads = static_cast<int>(std::max(1u, std::min(4u, hardwareThreads)));
    params.language = language.empty() ? "auto" : language.c_str();
    params.detect_language = false;
    params.translate = false;
    params.no_context = true;
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;

    if (whisper_full(context.get(), params, samples.data(), static_cast<int>(samples.size())) != 0) {
        throw std::runtime_error("Échec de l’inférence Whisper");
    }

    std::string transcript;
    const int segmentCount = whisper_full_n_segments(context.get());
    for (int index = 0; index < segmentCount; ++index) {
        const char *segment = whisper_full_get_segment_text(context.get(), index);
        if (segment == nullptr) {
            continue;
        }
        if (!transcript.empty()) {
            transcript += ' ';
        }
        transcript += segment;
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

JNIEXPORT jstring JNICALL
Java_fr_minot_ai_WhisperNative_nativeTranscribe(
        JNIEnv *env,
        jobject,
        jstring modelPath,
        jstring audioPath,
        jstring language) {
    try {
        UtfChars model(env, modelPath);
        UtfChars audio(env, audioPath);
        UtfChars lang(env, language);
        if (model.chars == nullptr || audio.chars == nullptr || lang.chars == nullptr) {
            return nullptr;
        }
        const std::string result = transcribe(model.chars, audio.chars, lang.chars);
        return env->NewStringUTF(result.c_str());
    } catch (const std::exception &error) {
        throwJava(env, error.what());
        return nullptr;
    } catch (...) {
        throwJava(env, "Erreur native inattendue");
        return nullptr;
    }
}
