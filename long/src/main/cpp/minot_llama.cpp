#include <jni.h>
#include <dirent.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <csignal>
#include <cstdio>
#include <ucontext.h>
#include <cstdlib>
#include <cstring>
#include <unistd.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <deque>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <vector>
#include "llama.h"
#include "ggml-backend.h"
#include "mtmd.h"
#include "mtmd-helper.h"

namespace {

std::mutex log_lock;
std::string last_error;
char tail[4096];
size_t tail_size = 0;
char crash_path[512] = "";
std::atomic<bool> gone{false};

void keep_errors(ggml_log_level level, const char *text, void *) {
    if (level != GGML_LOG_LEVEL_ERROR && level != GGML_LOG_LEVEL_WARN) return;
    std::lock_guard<std::mutex> guard(log_lock);
    if (level == GGML_LOG_LEVEL_ERROR) last_error = std::string(text).substr(0, 300);
    // Dernières lignes du moteur, gardées dans un tampon fixe : le gestionnaire de signal peut les écrire sans rien allouer.
    const size_t add = std::min(strlen(text), sizeof(tail) / 2);
    if (tail_size + add > sizeof(tail)) { const size_t keep = sizeof(tail) / 2; memmove(tail, tail + tail_size - std::min(tail_size, keep), std::min(tail_size, keep)); tail_size = std::min(tail_size, keep); }
    memcpy(tail + tail_size, text, add); tail_size += add;
}

// Une erreur native arrête ce processus, jamais Groak. Avant de disparaître, il note pourquoi.
void farewell(const char *reason, int code, const char *where) {
    if (gone.exchange(true)) return;
    const int file = open(crash_path, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (file < 0) return;
    char head[256];
    const int size = snprintf(head, sizeof(head), "%s %d %s\n", reason, code, where ? where : "");
    ssize_t done = write(file, head, std::min<size_t>(std::max(size, 0), sizeof(head) - 1));
    done = write(file, tail, tail_size); (void) done;
    close(file);
}
void on_signal(int code, siginfo_t *, void *context) {
    const char *where = nullptr;
#if defined(__aarch64__)
    Dl_info info{};
    if (context && dladdr(reinterpret_cast<void *>(static_cast<ucontext_t *>(context)->uc_mcontext.pc), &info) && info.dli_fname) {
        where = strrchr(info.dli_fname, '/'); where = where ? where + 1 : info.dli_fname;
    }
#else
    (void) context;
#endif
    farewell("signal", code, where);
    _exit(70);
}
void on_abort(const char *message) { keep_errors(GGML_LOG_LEVEL_ERROR, message, nullptr); }

using Clock = std::chrono::steady_clock;

/** Vitesse d’une façon d’écrire, en millisecondes par jeton. Les anciens lots s’effacent peu à peu. */
struct Pace {
    double time = 0, tokens = 0;
    int seen = 0;
    int rest = 0;
    void add(double ms, int count) { time = time * 0.96 + ms; tokens = tokens * 0.96 + count; seen++; }
    double each() const { return tokens > 0 ? time / tokens : 0; }
};

struct Session {
    llama_model *model = nullptr;
    llama_context *context = nullptr;
    llama_batch_ext *batch = nullptr;
    llama_sampler *sampler = nullptr;
    llama_sampler *greedy = nullptr;
    bool owner = false;
    /** Jetons lus d’un coup. */
    uint32_t lot = 128;
    llama_pos position = 0;
    std::map<int, std::vector<uint8_t>> marks;
    int next_mark = 1;

    // Écriture anticipée. Les jetons de [ahead] sont vérifiés et déjà dans le contexte, après [position].
    std::deque<llama_token> ahead;
    /** Jeton suivant, déjà tiré pendant la vérification. Le retirer fausserait le hasard. */
    llama_token pending = -1;
    /** Ligne du dernier lot qui annonce le jeton suivant. */
    int row = -1;
    /** Jetons du contexte, -1 pour une image : sert à retrouver un passage déjà écrit. */
    std::vector<llama_token> history;
    llama_model *scout = nullptr;
    llama_context *scouting = nullptr;
    llama_batch_ext *scout_batch = nullptr;
    std::vector<float> hidden;
    Pace plain, guessed, copied;
    int copy = 4;
    int turns = 0;
    bool guessing = true;
    int64_t offered = 0, taken = 0;

    ~Session() {
        if (scout_batch) llama_batch_ext_free(scout_batch);
        if (scouting) llama_free(scouting);
        if (scout) llama_model_free(scout);
        if (batch) llama_batch_ext_free(batch);
        if (sampler) llama_sampler_free(sampler);
        if (greedy) llama_sampler_free(greedy);
        if (context) llama_free(context);
        if (owner && model) llama_model_free(model);
    }
};

Session *at(jlong handle) { return reinterpret_cast<Session *>(handle); }

void fail(JNIEnv *env, const char *fallback) {
    std::string text;
    { std::lock_guard<std::mutex> guard(log_lock); text = last_error; last_error.clear(); }
    // Le journal natif peut contenir des octets invalides pour JNI.
    std::string safe = fallback;
    if (!text.empty()) { safe += " : "; for (char c : text) if (c >= 32 && c < 127) safe += c; }
    if (jclass type = env->FindClass("java/lang/IllegalStateException")) env->ThrowNew(type, safe.c_str());
}

/** De petits lots : moins de mémoire et un arrêt rapide. Le GPU en lit deux fois plus à la fois, son calcul y gagne. */
constexpr uint32_t BATCH = 128, GPU_BATCH = 256;
/** Au-delà, chaque lot compare trop de jetons : des lots courts évitent d’occuper le GPU trop longtemps. */
constexpr int FAR = 32768;

/** [whole] : contexte en 16 bits, comme sur GPU. Il peut alors recevoir une discussion commencée sur GPU. */
bool start(Session &s, int tokens, bool gpu, int threads, bool whole = false) {
    if (gpu) s.lot = GPU_BATCH;
    auto params = llama_context_default_params();
    params.n_ctx = tokens;
    params.n_batch = s.lot;
    params.n_ubatch = s.lot;
    params.n_seq_max = 1;
    params.n_threads = threads;
    params.n_threads_batch = threads;
    // Sans cette option, les tampons d’attention grandissent avec le contexte.
    params.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
    params.offload_kqv = gpu;
    params.op_offload = gpu;
    params.swa_full = false;
    params.no_perf = true;
    if (!gpu && !whole) { params.type_k = GGML_TYPE_Q8_0; params.type_v = GGML_TYPE_Q8_0; }
    s.context = llama_init_from_model(s.model, params);
    if (!s.context) return false;
    s.batch = llama_batch_ext_init(s.context);
    if (s.sampler) return true;
    s.sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(s.sampler, llama_sampler_init_top_k(64));
    llama_sampler_chain_add(s.sampler, llama_sampler_init_top_p(0.95f, 1));
    llama_sampler_chain_add(s.sampler, llama_sampler_init_temp(1.0f));
    llama_sampler_chain_add(s.sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    s.greedy = llama_sampler_init_greedy();
    return true;
}

/** Efface les jetons écrits d’avance mais pas encore remis à Groak. À appeler avant toute autre opération. */
bool settle(Session &s) {
    s.pending = -1;
    if (s.ahead.empty()) return true;
    s.ahead.clear();
    s.row = -1;
    return llama_memory_seq_rm(llama_get_memory(s.context), 0, s.position, -1);
}

/** Ouvre le petit modèle qui devine la suite. Il partage la mémoire du grand. Un échec le laisse simplement de côté. */
void open_scout(Session &s, const char *path, int threads, bool gpu, bool whole = false) {
    auto params = llama_model_default_params();
    ggml_backend_dev_t none[] = {nullptr};
    params.n_gpu_layers = gpu ? 999 : 0;
    if (!gpu) params.devices = none;
    s.scout = llama_model_load_from_file(path, params);
    if (!s.scout) return;
    auto context = llama_context_default_params();
    context.ctx_type = LLAMA_CONTEXT_TYPE_MTP;
    context.ctx_other = s.context;
    context.n_ctx = llama_n_ctx(s.context);
    context.n_batch = 32; context.n_ubatch = 32; context.n_seq_max = 1;
    context.n_threads = threads; context.n_threads_batch = threads;
    context.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
    context.offload_kqv = gpu; context.op_offload = gpu; context.no_perf = true;
    if (!gpu && !whole) { context.type_k = GGML_TYPE_Q8_0; context.type_v = GGML_TYPE_Q8_0; }
    s.scouting = llama_init_from_model(s.scout, context);
    // Seul un modèle qui lit la mémoire du grand est accepté : les autres demanderaient de tout relire.
    if (s.scouting && (llama_get_ctx_other(s.scouting) != s.context || llama_model_n_embd_out(s.scout) != llama_model_n_embd_out(s.model))) { llama_free(s.scouting); s.scouting = nullptr; }
    if (!s.scouting) { llama_model_free(s.scout); s.scout = nullptr; return; }
    s.scout_batch = llama_batch_ext_init(s.scouting);
    llama_set_embeddings_nextn(s.context, true, true);
    llama_set_embeddings_nextn(s.scouting, true, true);
}

constexpr int GUESS = 3;
constexpr float SURE = 0.6f;

/** Devine au plus [most] jetons après [token] avec le petit modèle. S’arrête dès qu’il hésite. */
void guess(Session &s, llama_token token, int most, std::vector<llama_token> &out) {
    const int width = llama_model_n_embd_out(s.scout);
    if ((int) s.hidden.size() != width) return;
    std::vector<float> state = s.hidden;
    const int words = llama_vocab_n_tokens(llama_model_get_vocab(s.scout));
    // Mémoire partagée avec le grand modèle : toutes les suppositions occupent la même position.
    const llama_pos place = s.position;
    while ((int) out.size() < most) {
        llama_batch_ext_clear(s.scout_batch);
        const int at = llama_batch_ext_add_token(s.scout_batch, 0, token);
        if (at < 0) return;
        llama_batch_ext_set_pos(s.scout_batch, at, &place);
        llama_batch_ext_set_output_logits(s.scout_batch, at, true);
        if (!llama_batch_ext_set_embd_state(s.scout_batch, at, {state.data(), 1, (size_t) width})) return;
        if (llama_process(s.scouting, LLAMA_PROCESS_TYPE_DECODE, s.scout_batch) != 0) return;
        const float *logits = llama_get_logits_ith(s.scouting, at);
        const float *next = llama_get_embeddings_nextn_ith(s.scouting, at);
        if (!logits || !next) return;
        const int best = (int) (std::max_element(logits, logits + words) - logits);
        // Probabilité du premier choix face aux candidats proches : les autres ne pèsent rien.
        double sum = 0;
        for (int i = 0; i < words; i++) if (logits[i] > logits[best] - 12) sum += std::exp((double) logits[i] - logits[best]);
        if (1 / sum < SURE) return;
        out.push_back(best);
        token = best;
        state.assign(next, next + width);
    }
}

/** Cherche les derniers jetons plus haut dans la discussion et propose ce qui les suivait : résumés, corrections, code. */
void recall(const Session &s, llama_token token, int most, std::vector<llama_token> &out) {
    constexpr int KEY = 3;
    const auto &h = s.history;
    const int size = (int) h.size();
    if (size < KEY + 8 || token < 0) return;
    for (int i = size - 1; i >= KEY && i > size - 40000; i--) {
        if (h[i] != token) continue;
        bool same = true;
        for (int k = 1; k <= KEY && same; k++) same = h[i - k] == h[size - k] && h[i - k] >= 0;
        if (!same) continue;
        for (int k = i + 1; k < size && (int) out.size() < most && h[k] >= 0; k++) out.push_back(h[k]);
        return;
    }
}

int feed(Session &s, const llama_token *tokens, int count) {
    if (!settle(s)) return -200;
    llama_batch_ext_clear(s.batch);
    for (int i = 0; i < count; i++) {
        const int row = llama_batch_ext_add_token(s.batch, 0, tokens[i]);
        if (row < 0) return -100 + row;
        const llama_pos place = s.position + i;
        llama_batch_ext_set_pos(s.batch, row, &place);
        if (i == count - 1) llama_batch_ext_set_output_logits(s.batch, row, true);
    }
    const int result = llama_process(s.context, LLAMA_PROCESS_TYPE_DECODE, s.batch);
    if (result == 0) { s.position += count; s.row = count - 1; s.history.insert(s.history.end(), tokens, tokens + count); }
    return result;
}

void close_context(Session &s) {
    if (s.scout_batch) { llama_batch_ext_free(s.scout_batch); s.scout_batch = nullptr; }
    if (s.scouting) { llama_free(s.scouting); s.scouting = nullptr; }
    if (s.scout) { llama_model_free(s.scout); s.scout = nullptr; }
    if (s.batch) { llama_batch_ext_free(s.batch); s.batch = nullptr; }
    if (s.context) { llama_free(s.context); s.context = nullptr; }
}

/**
 * Change la taille du contexte sans rien relire. Avec [file], les poids quittent le GPU et sont relus depuis le fichier par le processeur.
 * L’ancien contexte est fermé avant d’ouvrir le nouveau : les deux ne tiendraient pas ensemble. Après un échec, la session est inutilisable.
 */
bool resize(Session &s, const char *file, const char *scout, int tokens, bool gpu, int threads) {
    if (!settle(s) || s.position >= tokens) return false;
    std::vector<uint8_t> state;
    if (s.position > 0) {
        state.resize(llama_state_seq_get_size(s.context, 0));
        if (state.empty() || llama_state_seq_get_data(s.context, state.data(), state.size(), 0) == 0) return false;
    }
    close_context(s);
    if (!gpu && *file) {
        llama_model_free(s.model);
        auto params = llama_model_default_params();
        ggml_backend_dev_t none[] = {nullptr};
        params.n_gpu_layers = 0; params.use_extra_bufts = false; params.devices = none;
        s.model = llama_model_load_from_file(file, params);
        if (!s.model) return false;
    }
    if (!start(s, tokens, gpu, threads, true)) return false;
    // Avant de rendre la mémoire : le petit modèle la partage et l’efface en s’ouvrant.
    if (*scout) open_scout(s, scout, threads, gpu, true);
    if (!state.empty() && llama_state_seq_set_data(s.context, state.data(), state.size(), 0) == 0) return false;
    s.row = -1;
    s.plain = s.guessed = s.copied = Pace();
    return true;
}

} // namespace

#define NATIVE(type, name) extern "C" JNIEXPORT type JNICALL Java_fr_minot_llama_LlamaNative_##name

#define GUARDED try {
#define OTHERWISE(value, text) } catch (const std::exception &error) { keep_errors(GGML_LOG_LEVEL_ERROR, error.what(), nullptr); fail(env, text); return value; } \
    catch (...) { fail(env, text); return value; }

/** Installe le dernier message en cas de plantage. À appeler une fois, dans le processus réservé au moteur. */
NATIVE(void, nativeGuard)(JNIEnv *env, jobject, jstring path) {
    const char *text = env->GetStringUTFChars(path, nullptr);
    snprintf(crash_path, sizeof(crash_path), "%s", text);
    env->ReleaseStringUTFChars(path, text);
    struct sigaction action{};
    action.sa_sigaction = on_signal;
    action.sa_flags = SA_SIGINFO | SA_ONSTACK;
    sigemptyset(&action.sa_mask);
    for (int code : {SIGABRT, SIGSEGV, SIGBUS, SIGILL, SIGFPE, SIGSYS}) sigaction(code, &action, nullptr);
    ggml_set_abort_callback(on_abort);
    // Le pilote OpenCL de ggml appelle exit(1) si un programme ne se compile pas.
    atexit([] { farewell("exit", 1, nullptr); _exit(71); });
}

/**
 * Charge la meilleure variante processeur et, seulement si [gpu] est vrai, le pilote OpenCL.
 * Renvoie le nom du GPU, ou une chaîne vide.
 */
NATIVE(jstring, nativeInit)(JNIEnv *env, jobject, jstring folder, jboolean gpu) {
    GUARDED
    llama_log_set(keep_errors, nullptr);
    mtmd_helper_log_set(keep_errors, nullptr);
    const char *path = env->GetStringUTFChars(folder, nullptr);
    const std::string root = path;
    env->ReleaseStringUTFChars(folder, path);
    std::string best; int most = 0;
    if (DIR *all = opendir(root.c_str())) {
        while (dirent *entry = readdir(all)) {
            if (strncmp(entry->d_name, "libggml-cpu", 11) != 0) continue;
            const std::string file = root + "/" + entry->d_name;
            void *library = dlopen(file.c_str(), RTLD_NOW | RTLD_LOCAL);
            if (!library) continue;
            auto score = reinterpret_cast<int (*)()>(dlsym(library, "ggml_backend_score"));
            const int value = score ? score() : 1;
            if (value > most) { most = value; best = file; }
            dlclose(library);
        }
        closedir(all);
    }
    if (best.empty() || !ggml_backend_load(best.c_str())) { fail(env, "Processeur non reconnu"); return nullptr; }
    if (gpu) ggml_backend_load((root + "/libggml-opencl.so").c_str());
    llama_backend_init();
    for (size_t i = 0; i < ggml_backend_dev_count(); i++) {
        auto *device = ggml_backend_dev_get(i);
        const auto type = ggml_backend_dev_type(device);
        if (type == GGML_BACKEND_DEVICE_TYPE_GPU || type == GGML_BACKEND_DEVICE_TYPE_IGPU)
            return env->NewStringUTF(ggml_backend_dev_description(device));
    }
    return env->NewStringUTF("");
    OTHERWISE(nullptr, "Moteur long")
}

NATIVE(jlong, nativeOpen)(JNIEnv *env, jobject, jstring file, jstring scout, jint tokens, jboolean gpu, jboolean repack, jint threads) {
    GUARDED
    { std::lock_guard<std::mutex> guard(log_lock); last_error.clear(); }
    auto params = llama_model_default_params();
    ggml_backend_dev_t none[] = {nullptr};
    params.n_gpu_layers = gpu ? 999 : 0;
    // Réarranger les poids accélère le processeur mais les copie en mémoire. Sinon ils sont relus depuis le fichier, qu’Android peut libérer.
    params.use_extra_bufts = repack;
    if (!gpu) params.devices = none;
    auto session = std::make_unique<Session>();
    session->owner = true;
    const char *path = env->GetStringUTFChars(file, nullptr);
    session->model = llama_model_load_from_file(path, params);
    env->ReleaseStringUTFChars(file, path);
    if (!session->model || !start(*session, tokens, gpu, threads)) {
        session.reset();
        fail(env, "Moteur long");
        return 0;
    }
    const char *helper = env->GetStringUTFChars(scout, nullptr);
    if (*helper) open_scout(*session, helper, threads, gpu);
    env->ReleaseStringUTFChars(scout, helper);
    return reinterpret_cast<jlong>(session.release());
    OTHERWISE(0, "Moteur long")
}

/** Agrandit le contexte en gardant la discussion. [file] non vide : passe du GPU au processeur. */
NATIVE(jboolean, nativeResize)(JNIEnv *env, jobject, jlong handle, jstring file, jstring scout, jint tokens, jboolean gpu, jint threads) {
    GUARDED
    { std::lock_guard<std::mutex> guard(log_lock); last_error.clear(); }
    const char *path = env->GetStringUTFChars(file, nullptr);
    const char *helper = env->GetStringUTFChars(scout, nullptr);
    const bool done = resize(*at(handle), path, helper, tokens, gpu, threads);
    env->ReleaseStringUTFChars(file, path);
    env->ReleaseStringUTFChars(scout, helper);
    if (!done) fail(env, "Agrandissement");
    return done;
    OTHERWISE(false, "Agrandissement")
}

/** Second contexte sur les mêmes poids, pour un résumé qui ne dérange pas la discussion. */
NATIVE(jlong, nativeFork)(JNIEnv *env, jobject, jlong handle, jint tokens, jboolean gpu, jint threads) {
    GUARDED
    auto session = std::make_unique<Session>();
    session->model = at(handle)->model;
    if (!start(*session, tokens, gpu, threads)) { session.reset(); fail(env, "Contexte"); return 0; }
    return reinterpret_cast<jlong>(session.release());
    OTHERWISE(0, "Contexte")
}

NATIVE(void, nativeClose)(JNIEnv *, jobject, jlong handle) { delete at(handle); }
NATIVE(jint, nativeUsed)(JNIEnv *, jobject, jlong handle) { return at(handle)->position; }
NATIVE(jint, nativeSize)(JNIEnv *, jobject, jlong handle) { return (jint) llama_n_ctx(at(handle)->context); }

/** [special] : reconnaît les balises de dialogue. Faux pour tout texte venu de l’utilisateur ou du Web. */
NATIVE(jintArray, nativeTokens)(JNIEnv *env, jobject, jlong handle, jbyteArray text, jboolean special) {
    GUARDED
    const auto *vocab = llama_model_get_vocab(at(handle)->model);
    std::string raw(env->GetArrayLength(text), '\0');
    env->GetByteArrayRegion(text, 0, (jsize) raw.size(), reinterpret_cast<jbyte *>(&raw[0]));
    std::vector<llama_token> out(raw.size() + 8);
    int count = llama_tokenize(vocab, raw.data(), (int) raw.size(), out.data(), (int) out.size(), false, special);
    if (count < 0) { out.resize(-count); count = llama_tokenize(vocab, raw.data(), (int) raw.size(), out.data(), (int) out.size(), false, special); }
    if (count < 0) { fail(env, "Texte illisible"); return nullptr; }
    auto result = env->NewIntArray(count);
    if (result) env->SetIntArrayRegion(result, 0, count, out.data());
    return result;
    OTHERWISE(nullptr, "Texte illisible")
}

/** Lit au plus un lot de jetons. Renvoie le nombre lu. */
NATIVE(jint, nativeRead)(JNIEnv *env, jobject, jlong handle, jintArray tokens, jint from) {
    GUARDED
    auto &s = *at(handle);
    const int count = std::min<int>(s.position > FAR ? BATCH : s.lot, env->GetArrayLength(tokens) - from);
    if (count <= 0) return 0;
    if (s.position + count > (int) llama_n_ctx(s.context)) { fail(env, "Contexte plein"); return -1; }
    std::vector<llama_token> part(count);
    env->GetIntArrayRegion(tokens, from, count, part.data());
    if (feed(s, part.data(), count) != 0) { fail(env, "Lecture impossible"); return -1; }
    return count;
    OTHERWISE(-1, "Lecture impossible")
}

/**
 * Regarde une image et l’ajoute au contexte. Renvoie le nombre de jetons occupés.
 * Le module de vision ne reste en mémoire que pendant la lecture.
 */
NATIVE(jint, nativeImage)(JNIEnv *env, jobject, jlong handle, jstring eyes, jbyteArray image, jint threads) {
    GUARDED
    auto &s = *at(handle);
    std::vector<unsigned char> raw(env->GetArrayLength(image));
    env->GetByteArrayRegion(image, 0, (jsize) raw.size(), reinterpret_cast<jbyte *>(raw.data()));
    auto params = mtmd_context_params_default();
    params.use_gpu = false;
    params.print_timings = false;
    params.n_threads = threads;
    params.warmup = false;
    const char *path = env->GetStringUTFChars(eyes, nullptr);
    std::unique_ptr<mtmd_context, decltype(&mtmd_free)> sight(mtmd_init_from_file(path, s.model, params), mtmd_free);
    env->ReleaseStringUTFChars(eyes, path);
    if (!sight || !mtmd_support_vision(sight.get())) { fail(env, "Vision indisponible"); return -1; }
    std::unique_ptr<mtmd_bitmap, decltype(&mtmd_bitmap_free)> picture(
        mtmd_helper_bitmap_init_from_buf(sight.get(), raw.data(), raw.size(), false, mtmd_helper_init_opt_default()).bitmap, mtmd_bitmap_free);
    if (!picture) { fail(env, "Image illisible"); return -1; }
    const char *marker = mtmd_default_marker();
    const mtmd_input_text text{marker, strlen(marker), false, true};
    std::unique_ptr<mtmd_input_chunks, decltype(&mtmd_input_chunks_free)> chunks(mtmd_input_chunks_init(), mtmd_input_chunks_free);
    const mtmd_bitmap *all[] = {picture.get()};
    if (mtmd_tokenize(sight.get(), chunks.get(), &text, all, 1) != 0) { fail(env, "Image illisible"); return -1; }
    if (!settle(s)) { fail(env, "Contexte"); return -1; }
    const llama_pos before = s.position;
    if (before + mtmd_helper_get_n_pos(chunks.get()) >= (int) llama_n_ctx(s.context)) { fail(env, "Contexte plein"); return -1; }
    llama_pos after = before;
    if (mtmd_helper_eval_chunks(sight.get(), s.context, chunks.get(), before, 0, (int) s.lot, false, &after) != 0) { fail(env, "Image illisible"); return -1; }
    s.position = after;
    s.row = -1;
    s.history.resize(after, -1);
    return after - before;
    OTHERWISE(-1, "Image illisible")
}

/** Choisit le jeton suivant, l’écrit et vérifie en même temps quelques suppositions. Renvoie -1 à la fin, -2 en cas d’échec. */
llama_token advance(Session &s, bool greedy) {
    const auto *vocab = llama_model_get_vocab(s.model);
    if (!s.ahead.empty()) {
        const llama_token token = s.ahead.front();
        if (llama_vocab_is_eog(vocab, token)) return -1;
        s.ahead.pop_front();
        s.position++;
        s.history.push_back(token);
        return token;
    }
    auto *sampler = greedy ? s.greedy : s.sampler;
    if (s.pending < 0) {
        if (s.row < 0) return -2;
        s.pending = llama_sampler_sample(sampler, s.context, s.row);
    }
    const llama_token token = s.pending;
    if (llama_vocab_is_eog(vocab, token)) return -1;
    const auto start = Clock::now();
    const int room = std::min<int>((int) llama_n_ctx(s.context) - s.position - 1, (int) s.lot - 1);
    std::vector<llama_token> draft;
    Pace *used = &s.plain;
    // Quelques jetons simples d’abord, puis un de temps en temps : ils disent si deviner fait vraiment gagner du temps ici.
    if (s.guessing && s.plain.seen >= 6 && ++s.turns % 16 != 0) {
        if (s.copied.rest > 0) s.copied.rest--;
        else { recall(s, token, std::min(s.copy, room), draft); if (!draft.empty()) used = &s.copied; }
        if (draft.empty() && s.scouting) {
            if (s.guessed.rest > 0) s.guessed.rest--;
            else {
                if (const float *h = llama_get_embeddings_nextn_ith(s.context, s.row)) s.hidden.assign(h, h + llama_model_n_embd_out(s.model));
                guess(s, token, std::min(GUESS, room), draft);
                used = &s.guessed;
            }
        }
    }
    const int count = 1 + (int) draft.size();
    llama_batch_ext_clear(s.batch);
    for (int i = 0; i < count; i++) {
        const int at = llama_batch_ext_add_token(s.batch, 0, i == 0 ? token : draft[i - 1]);
        if (at < 0) return -2;
        const llama_pos place = s.position + i;
        llama_batch_ext_set_pos(s.batch, at, &place);
        llama_batch_ext_set_output_logits(s.batch, at, true);
    }
    if (llama_process(s.context, LLAMA_PROCESS_TYPE_DECODE, s.batch) != 0) return -2;
    int good = 0;
    s.pending = -1;
    while (true) {
        const llama_token next = llama_sampler_sample(sampler, s.context, good);
        if (good < (int) draft.size() && next == draft[good]) { s.ahead.push_back(next); good++; if (!llama_vocab_is_eog(vocab, next)) continue; s.pending = -1; }
        else s.pending = next;
        break;
    }
    s.row = good;
    if (good < (int) draft.size() && !llama_memory_seq_rm(llama_get_memory(s.context), 0, s.position + 1 + good, -1)) return -2;
    s.position++;
    s.history.push_back(token);
    s.offered += (int64_t) draft.size(); s.taken += good;
    used->add(std::chrono::duration<double, std::milli>(Clock::now() - start).count(), 1 + good);
    if (used == &s.copied) {
        s.copy = good == (int) draft.size() ? std::min(s.copy * 2, 16) : std::max(good + 1, 2);
        if (good == 0) s.copied.rest = 4;
    }
    // Une aide qui ralentit est mise de côté, puis réessayée plus tard : le sujet ou la chaleur ont pu changer.
    if (used != &s.plain && used->seen >= 24 && used->each() > s.plain.each() * 1.03) { *used = Pace(); used->rest = 200; }
    return token;
}

/** Donne le jeton suivant. Null à la fin de la réponse ou quand le contexte est plein. */
NATIVE(jbyteArray, nativeNext)(JNIEnv *env, jobject, jlong handle, jboolean greedy) {
    GUARDED
    auto &s = *at(handle);
    if (s.position >= (int) llama_n_ctx(s.context)) return nullptr;
    const auto *vocab = llama_model_get_vocab(s.model);
    const llama_token token = advance(s, greedy);
    if (token == -1) return nullptr;
    if (token < 0) { fail(env, "Écriture impossible"); return nullptr; }
    std::vector<char> piece(64);
    int size = llama_token_to_piece(vocab, token, piece.data(), (int) piece.size(), 0, true);
    if (size < 0) { piece.resize(-size); size = llama_token_to_piece(vocab, token, piece.data(), (int) piece.size(), 0, true); }
    auto result = env->NewByteArray(std::max(size, 0));
    if (result && size > 0) env->SetByteArrayRegion(result, 0, size, reinterpret_cast<const jbyte *>(piece.data()));
    return result;
    OTHERWISE(nullptr, "Écriture impossible")
}
/** Règle l’écriture : nombre de cœurs, et suppositions ou non. Sert aux mesures sur le téléphone. */
NATIVE(void, nativeTune)(JNIEnv *env, jobject, jlong handle, jint threads, jboolean guessing) {
    GUARDED
    auto &s = *at(handle);
    llama_set_n_threads(s.context, threads, threads);
    if (s.scouting) llama_set_n_threads(s.scouting, threads, threads);
    s.guessing = guessing;
    s.plain = s.guessed = s.copied = Pace();
    OTHERWISE(, "Réglage")
}
/** Jetons devinés justes et jetons proposés depuis l’ouverture. */
NATIVE(jlongArray, nativeLuck)(JNIEnv *env, jobject, jlong handle) {
    auto &s = *at(handle);
    const jlong all[] = {(jlong) s.taken, (jlong) s.offered, s.scouting ? 1 : 0};
    auto result = env->NewLongArray(3); if (result) env->SetLongArrayRegion(result, 0, 3, all);
    return result;
}

/** Repère pour revenir en arrière. Seule la fenêtre glissante est copiée, le reste est encore en place. */
NATIVE(jint, nativeMark)(JNIEnv *env, jobject, jlong handle) {
    GUARDED
    auto &s = *at(handle);
    const int row = s.row; const bool clean = s.ahead.empty();
    if (!settle(s)) return 0;
    if (clean) s.row = row;
    std::vector<uint8_t> state(llama_state_seq_get_size_ext(s.context, 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY));
    if (state.empty() || llama_state_seq_get_data_ext(s.context, state.data(), state.size(), 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) == 0) return 0;
    s.marks[s.next_mark] = std::move(state);
    return s.next_mark++;
    OTHERWISE(0, "Repère")
}
NATIVE(void, nativeForget)(JNIEnv *, jobject, jlong handle, jint mark) { at(handle)->marks.erase(mark); }
NATIVE(jboolean, nativeReturn)(JNIEnv *env, jobject, jlong handle, jint mark, jint position) {
    GUARDED
    auto &s = *at(handle);
    const auto found = s.marks.find(mark);
    if (found == s.marks.end() || !settle(s)) return false;
    if (llama_state_seq_set_data_ext(s.context, found->second.data(), found->second.size(), 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) == 0) return false;
    if (!llama_memory_seq_rm(llama_get_memory(s.context), 0, position, -1)) return false;
    s.position = position;
    s.row = -1;
    s.history.resize(position, -1);
    return true;
    OTHERWISE(false, "Repère")
}
NATIVE(jlong, nativeMarkSize)(JNIEnv *, jobject, jlong handle) {
    size_t total = 0; for (auto &m : at(handle)->marks) total += m.second.size(); return (jlong) total;
}
NATIVE(void, nativeClear)(JNIEnv *env, jobject, jlong handle) {
    GUARDED
    auto &s = *at(handle);
    llama_memory_clear(llama_get_memory(s.context), false);
    s.position = 0;
    s.ahead.clear(); s.pending = -1; s.row = -1; s.history.clear();
    s.marks.clear();
    OTHERWISE(, "Contexte")
}
