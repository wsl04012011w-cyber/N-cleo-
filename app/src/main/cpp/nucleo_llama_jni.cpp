#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <cctype>
#include <chrono>
#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <exception>
#include <fstream>
#include <mutex>
#include <sched.h>
#include <sstream>
#include <string>
#include <string_view>
#include <thread>
#include <type_traits>
#include <utility>
#include <vector>

#include "llama.h"
#include "cpu_cores.h"
#include "moe_prefetch.h"
#ifdef NUCLEO_HAS_LLAMA_COMMON
#include "chat.h"
#endif
#ifdef NUCLEO_HAS_MTMD
#include "mtmd.h"
#include "mtmd-helper.h"
#endif

#define LOG_TAG "NucleoLlamaJNI"

namespace {

std::mutex g_log_mutex;
std::deque<std::string> g_log_queue;
std::string g_pending_llama_line;
constexpr size_t kMaxBufferedLogLines = 500;

void push_log_line_locked(const std::string & line) {
    if (line.empty()) return;
    if (g_log_queue.size() >= kMaxBufferedLogLines) {
        g_log_queue.pop_front();
    }
    g_log_queue.push_back(line);
}

void log_printf(int prio, const char * fmt, ...) {
    char buf[1024];
    va_list args;
    va_start(args, fmt);
    vsnprintf(buf, sizeof(buf), fmt, args);
    va_end(args);

    __android_log_print(prio, LOG_TAG, "%s", buf);
    std::lock_guard<std::mutex> lock(g_log_mutex);
    push_log_line_locked(std::string("[JNI] ") + buf);
}

#define LOGI(...) log_printf(ANDROID_LOG_INFO, __VA_ARGS__)
#define LOGE(...) log_printf(ANDROID_LOG_ERROR, __VA_ARGS__)

void nucleo_llama_log_callback(ggml_log_level level, const char * text, void * /* user_data */) {
    if (text == nullptr) return;
    const int prio = (level == GGML_LOG_LEVEL_ERROR)
        ? ANDROID_LOG_ERROR
        : (level == GGML_LOG_LEVEL_WARN ? ANDROID_LOG_WARN : ANDROID_LOG_INFO);

    __android_log_print(prio, LOG_TAG, "%s", text);

    std::lock_guard<std::mutex> lock(g_log_mutex);
    g_pending_llama_line += text;
    size_t pos = 0;
    while ((pos = g_pending_llama_line.find('\n')) != std::string::npos) {
        std::string line = g_pending_llama_line.substr(0, pos);
        g_pending_llama_line.erase(0, pos + 1);
        if (!line.empty() && line.back() == '\r') {
            line.pop_back();
        }
        if (!line.empty()) {
            push_log_line_locked(line);
        }
    }
    if (g_pending_llama_line.size() > 1024) {
        push_log_line_locked(g_pending_llama_line);
        g_pending_llama_line.clear();
    }
}

std::mutex g_engine_mutex;
llama_model * g_model = nullptr;
llama_context * g_ctx = nullptr;
std::string g_loaded_model_path;
int32_t g_loaded_ctx_size = 0;
std::string g_loaded_kv_type_k = "F16";
std::string g_loaded_kv_type_v = "F16";
std::string g_loaded_fa_mode = "ENABLED";
bool g_loaded_extra_bufts = true; // valor pedido; g_active_extra_bufts é o que coube na RAM
bool g_active_extra_bufts = true;
bool g_loaded_mlock = false;
int32_t g_loaded_threads = 0;
bool g_loaded_affinity = true;
std::vector<llama_token> g_cached_tokens;
std::string g_cached_tmpl_lower;

llama_sampler * g_cached_sampler = nullptr;
int32_t g_sampler_n_vocab = -1;
float g_sampler_temp = -1.0f;
float g_sampler_top_p = -1.0f;
int32_t g_sampler_top_k = -1;
float g_sampler_repeat_penalty = -1.0f;

#ifdef NUCLEO_HAS_LLAMA_COMMON
decltype(common_chat_templates_init(nullptr, "")) g_cached_chat_templates{nullptr};
#endif

#ifdef NUCLEO_HAS_MTMD
mtmd_context * g_mtmd_ctx = nullptr;
std::string g_loaded_mmproj_path;
uint64_t g_loaded_mmproj_bytes = 0;
bool g_loaded_vision_is_integrated = false;
#endif
std::atomic<bool> g_cancel_requested{false};
std::atomic<bool> g_backend_initialized{false};

int get_env_int(const char * name, int default_val) {
    const char * raw = std::getenv(name);
    if (raw == nullptr || raw[0] == '\0') return default_val;
    char * endptr = nullptr;
    const long val = std::strtol(raw, &endptr, 10);
    if (endptr == raw) return default_val;
    return static_cast<int>(val);
}

bool get_env_bool(const char * name, bool default_val) {
    const char * raw = std::getenv(name);
    if (raw == nullptr || raw[0] == '\0') return default_val;
    if (raw[0] == '1' || raw[0] == 't' || raw[0] == 'T' || raw[0] == 'y' || raw[0] == 'Y') return true;
    if (raw[0] == '0' || raw[0] == 'f' || raw[0] == 'F' || raw[0] == 'n' || raw[0] == 'N') return false;
    return default_val;
}

void log_arm64_cpuinfo_features() {
    std::ifstream cpuinfo("/proc/cpuinfo");
    if (!cpuinfo.is_open()) return;
    std::string line;
    while (std::getline(cpuinfo, line)) {
        if (line.rfind("Features", 0) == 0 || line.rfind("features", 0) == 0) {
            const bool has_asimddp = (line.find("asimddp") != std::string::npos);
            const bool has_fp16 = (line.find("asimdhp") != std::string::npos) ||
                                  (line.find("fphp") != std::string::npos);
            LOGI("CPU /proc/cpuinfo check: asimddp=%d, asimdhp/fphp=%d", has_asimddp ? 1 : 0, has_fp16 ? 1 : 0);
            if (!has_asimddp || !has_fp16) {
                LOGE("AVISO: CPU atual sem suporte completo ARMv8.2 (asimddp=%d, fp16=%d)",
                     has_asimddp ? 1 : 0, has_fp16 ? 1 : 0);
            }
            return;
        }
    }
}

void ensure_backend_init() {
    bool expected = false;
    if (g_backend_initialized.compare_exchange_strong(expected, true)) {
        llama_log_set(nucleo_llama_log_callback, nullptr);
        log_arm64_cpuinfo_features();
        llama_backend_init();
        const char * sys_info = llama_print_system_info();
        const std::string info_str = sys_info != nullptr ? sys_info : "";
        const bool has_dotprod = info_str.find("DOTPROD = 1") != std::string::npos;
        const bool has_fp16 = info_str.find("FP16_VA = 1") != std::string::npos;
        const bool has_kleidiai = info_str.find("KLEIDIAI = 1") != std::string::npos;
        const bool has_repack = info_str.find("REPACK = 1") != std::string::npos;
#ifdef NUCLEO_HAS_MTMD
        constexpr int has_mtmd = 1;
#else
        constexpr int has_mtmd = 0;
#endif
        LOGI("llama_backend_init concluído; gpu_offload=%d | DOTPROD=%d FP16_VA=%d KLEIDIAI=%d REPACK=%d MTMD=%d",
             llama_supports_gpu_offload() ? 1 : 0,
             has_dotprod ? 1 : 0,
             has_fp16 ? 1 : 0,
             has_kleidiai ? 1 : 0,
             has_repack ? 1 : 0,
             has_mtmd);
        if (!info_str.empty()) {
            LOGI("SystemInfo: %s", info_str.c_str());
        }
    }
}

void free_cached_sampler_locked() {
    if (g_cached_sampler != nullptr) {
        llama_sampler_free(g_cached_sampler);
        g_cached_sampler = nullptr;
    }
    g_sampler_n_vocab = -1;
    g_sampler_temp = -1.0f;
    g_sampler_top_p = -1.0f;
    g_sampler_top_k = -1;
    g_sampler_repeat_penalty = -1.0f;
}

#ifdef NUCLEO_HAS_MTMD
void free_mmproj_locked() {
    if (g_mtmd_ctx != nullptr) {
        mtmd_free(g_mtmd_ctx);
        g_mtmd_ctx = nullptr;
    }
    g_loaded_mmproj_path.clear();
    g_loaded_mmproj_bytes = 0;
    g_loaded_vision_is_integrated = false;
}
#endif

void unload_locked() {
#ifdef NUCLEO_HAS_MTMD
    free_mmproj_locked();
#endif
#ifdef NUCLEO_HAS_LLAMA_COMMON
    g_cached_chat_templates.reset();
#endif
    free_cached_sampler_locked();
    if (g_ctx != nullptr) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model != nullptr) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_loaded_model_path.clear();
    g_loaded_ctx_size = 0;
    g_loaded_kv_type_k = "F16";
    g_loaded_kv_type_v = "F16";
    g_loaded_fa_mode = "ENABLED";
    g_loaded_extra_bufts = true;
    g_loaded_mlock = false;
    g_loaded_threads = 0;
    g_loaded_affinity = true;
    g_cached_tokens.clear();
    g_cached_tmpl_lower.clear();
}

uint64_t get_mem_available_bytes() {
    std::ifstream meminfo("/proc/meminfo");
    if (!meminfo.is_open()) return 0;
    std::string line;
    while (std::getline(meminfo, line)) {
        if (line.rfind("MemAvailable:", 0) == 0) {
            std::istringstream iss(line.substr(13));
            uint64_t kb = 0;
            if (iss >> kb) {
                return kb * 1024ULL;
            }
        }
    }
    return 0;
}

std::vector<int> detect_big_core_ids() {
    const int hw_cores = static_cast<int>(std::thread::hardware_concurrency());
    if (hw_cores <= 0) return {0, 1, 2, 3};

    std::vector<std::pair<int, long long>> freqs;
    freqs.reserve(static_cast<size_t>(hw_cores));
    long long global_max = 0;
    for (int cpu = 0; cpu < hw_cores; ++cpu) {
        char path[128];
        std::snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq", cpu);
        std::ifstream f(path);
        long long freq = 0;
        if (f.is_open() && (f >> freq) && freq > 0) {
            freqs.emplace_back(cpu, freq);
            if (freq > global_max) global_max = freq;
        }
    }

    std::vector<int> big_ids;
    if (global_max > 0 && !freqs.empty()) {
        const long long threshold = (global_max * 85) / 100;
        std::ifstream cpuinfo("/proc/cpuinfo");
        const std::vector<int> little_ids = little_core_ids(cpuinfo);
        for (const auto & item : freqs) {
            const bool is_little = std::find(little_ids.begin(), little_ids.end(), item.first) != little_ids.end();
            if (item.second >= threshold && !is_little) {
                big_ids.push_back(item.first);
            }
        }
        if (big_ids.size() >= 2) {
            return big_ids;
        }
    }

    // Fallback big.LITTLE típico (ex.: CPUs 4..7 em SoC 4+4)
    const int big_count = std::clamp(hw_cores / 2, 2, 4);
    big_ids.clear();
    for (int cpu = std::max(0, hw_cores - big_count); cpu < hw_cores; ++cpu) {
        big_ids.push_back(cpu);
    }
    return big_ids;
}

int detect_big_core_count() {
    return std::clamp(static_cast<int>(detect_big_core_ids().size()), 2, 4);
}

int resolve_thread_count() {
    const int hw_cores = std::max(1, static_cast<int>(std::thread::hardware_concurrency()));
    const int override_threads = get_env_int("NUCLEO_THREADS", 0);
    if (override_threads > 0) {
        return std::clamp(override_threads, 1, hw_cores);
    }
    return detect_big_core_count();
}

int recommended_decode_threads() {
    return resolve_thread_count();
}

int recommended_prefill_threads() {
    return resolve_thread_count();
}

class BigCoreAffinityGuard {
public:
    BigCoreAffinityGuard(bool enabled, int requested_threads) {
        if (!enabled) return;
        const std::vector<int> big_ids = detect_big_core_ids();
        if (big_ids.empty() || requested_threads > static_cast<int>(big_ids.size())) {
            return;
        }
        CPU_ZERO(&prev_mask_);
        if (sched_getaffinity(0, sizeof(cpu_set_t), &prev_mask_) != 0) {
            return;
        }
        cpu_set_t big_mask;
        CPU_ZERO(&big_mask);
        for (int cpu : big_ids) {
            if (cpu >= 0 && cpu < CPU_SETSIZE) {
                CPU_SET(cpu, &big_mask);
            }
        }
        if (sched_setaffinity(0, sizeof(cpu_set_t), &big_mask) == 0) {
            active_ = true;
            pinned_count_ = static_cast<int>(big_ids.size());
        }
    }

    ~BigCoreAffinityGuard() {
        if (active_) {
            sched_setaffinity(0, sizeof(cpu_set_t), &prev_mask_);
        }
    }

    bool is_active() const { return active_; }
    int pinned_count() const { return pinned_count_; }

private:
    cpu_set_t prev_mask_{};
    bool active_ = false;
    int pinned_count_ = 0;
};

bool verify_gguf_file(const std::string & path, uint64_t & out_size_bytes) {
    out_size_bytes = 0;
    std::ifstream file(path, std::ios::binary | std::ios::ate);
    if (!file.is_open()) {
        LOGE("Não foi possível abrir arquivo GGUF: %s", path.c_str());
        return false;
    }
    const std::ifstream::pos_type end_pos = file.tellg();
    if (end_pos <= 16) {
        LOGE("Arquivo GGUF pequeno demais ou inválido (%lld bytes): %s",
             static_cast<long long>(end_pos), path.c_str());
        return false;
    }
    out_size_bytes = static_cast<uint64_t>(end_pos);
    file.seekg(0, std::ios::beg);
    char magic[4] = {0, 0, 0, 0};
    file.read(magic, 4);
    if (!file || magic[0] != 'G' || magic[1] != 'G' || magic[2] != 'U' || magic[3] != 'F') {
        LOGE("Assinatura GGUF inválida (%02X %02X %02X %02X) em %s",
             static_cast<unsigned char>(magic[0]),
             static_cast<unsigned char>(magic[1]),
             static_cast<unsigned char>(magic[2]),
             static_cast<unsigned char>(magic[3]),
             path.c_str());
        return false;
    }
    return true;
}

// Compatibilidade automática com assinaturas de llama_chat_apply_template (6 ou 7 argumentos)
template <typename Fn>
int32_t invoke_chat_template(
    Fn fn,
    const llama_model * model,
    const char * tmpl,
    const llama_chat_message * chat,
    size_t n_msg,
    bool add_ass,
    char * buf,
    int32_t length
) {
    if constexpr (std::is_invocable_r_v<int32_t, Fn, const char *, const llama_chat_message *, size_t, bool, char *, int32_t>) {
        return fn(tmpl, chat, n_msg, add_ass, buf, length);
    } else {
        return fn(model, tmpl, chat, n_msg, add_ass, buf, length);
    }
}

template <typename T, typename = void>
struct has_use_mmap : std::false_type {};

template <typename T>
struct has_use_mmap<T, std::void_t<decltype(std::declval<T &>().use_mmap)>> : std::true_type {};

template <typename T, typename = void>
struct has_use_mlock : std::false_type {};

template <typename T>
struct has_use_mlock<T, std::void_t<decltype(std::declval<T &>().use_mlock)>> : std::true_type {};

template <typename T, typename = void>
struct has_use_extra_bufts : std::false_type {};

template <typename T>
struct has_use_extra_bufts<T, std::void_t<decltype(std::declval<T &>().use_extra_bufts)>> : std::true_type {};

template <typename T, typename = void>
struct has_progress_callback : std::false_type {};

template <typename T>
struct has_progress_callback<T, std::void_t<
    decltype(std::declval<T &>().progress_callback),
    decltype(std::declval<T &>().progress_callback_user_data)
>> : std::true_type {};

template <typename T, typename = void>
struct has_abort_callback : std::false_type {};

template <typename T>
struct has_abort_callback<T, std::void_t<
    decltype(std::declval<T &>().abort_callback),
    decltype(std::declval<T &>().abort_callback_data)
>> : std::true_type {};

bool nucleo_abort_callback(void * /* data */) {
    return g_cancel_requested.load();
}

struct LoadProgressState {
    int last_pct = -1;
};

bool nucleo_load_progress_callback(float progress, void * user_data) {
    if (g_cancel_requested.load()) {
        return false;
    }
    auto * state = static_cast<LoadProgressState *>(user_data);
    if (state != nullptr) {
        const int pct = std::clamp(static_cast<int>(progress * 100.0f), 0, 100);
        if (pct >= state->last_pct + 25 || (pct == 100 && state->last_pct < 100)) {
            state->last_pct = pct;
            LOGI("Progresso da carga GGUF: %d%%", pct);
        }
    }
    return true;
}

template <typename ModelParams>
void configure_model_load_params(
    ModelParams & mparams,
    LoadProgressState & progress_state,
    bool enable_extra_bufts,
    bool enable_mlock
) {
    if constexpr (has_use_mmap<ModelParams>::value) {
        mparams.use_mmap = true;
    }
    if constexpr (has_use_mlock<ModelParams>::value) {
        mparams.use_mlock = enable_mlock;
    }
    if constexpr (has_use_extra_bufts<ModelParams>::value) {
        mparams.use_extra_bufts = enable_extra_bufts;
    }
    if constexpr (has_progress_callback<ModelParams>::value) {
        mparams.progress_callback = nucleo_load_progress_callback;
        mparams.progress_callback_user_data = &progress_state;
    }
    LOGI(
        "configure_model_load_params: mmap=1, mlock=%d, has_extra_bufts=%d, use_extra_bufts=%d, has_progress_cb=%d",
        enable_mlock ? 1 : 0,
        has_use_extra_bufts<ModelParams>::value ? 1 : 0,
        enable_extra_bufts ? 1 : 0,
        has_progress_callback<ModelParams>::value ? 1 : 0
    );
}

template <typename T, typename = void>
struct has_type_k : std::false_type {};

template <typename T>
struct has_type_k<T, std::void_t<decltype(std::declval<T &>().type_k)>> : std::true_type {};

template <typename T, typename = void>
struct has_type_v : std::false_type {};

template <typename T>
struct has_type_v<T, std::void_t<decltype(std::declval<T &>().type_v)>> : std::true_type {};

template <typename T, typename = void>
struct has_flash_attn_type : std::false_type {};

template <typename T>
struct has_flash_attn_type<T, std::void_t<decltype(std::declval<T &>().flash_attn_type)>> : std::true_type {};

template <typename T, typename = void>
struct has_flash_attn_bool : std::false_type {};

template <typename T>
struct has_flash_attn_bool<T, std::void_t<decltype(std::declval<T &>().flash_attn)>> : std::true_type {};

#ifdef NUCLEO_HAS_LLAMA_COMMON
template <typename T, typename = void>
struct has_input_enable_thinking : std::false_type {};

template <typename T>
struct has_input_enable_thinking<T, std::void_t<decltype(std::declval<T &>().enable_thinking)>> : std::true_type {};

template <typename T, typename = void>
struct has_input_chat_kwargs : std::false_type {};

template <typename T>
struct has_input_chat_kwargs<T, std::void_t<decltype(std::declval<T &>().chat_template_kwargs)>> : std::true_type {};

template <typename T, typename = void>
struct has_prompt_str : std::false_type {};

template <typename T>
struct has_prompt_str<T, std::void_t<decltype(std::declval<const T &>().str())>> : std::true_type {};

template <typename PromptT>
std::string extract_chat_prompt_str(const PromptT & prompt) {
    if constexpr (has_prompt_str<PromptT>::value) {
        return prompt.str();
    } else {
        return std::string(prompt);
    }
}
#endif

std::string to_lower_ascii(const std::string & input) {
    std::string out = input;
    for (char & ch : out) {
        ch = static_cast<char>(std::tolower(static_cast<unsigned char>(ch)));
    }
    return out;
}

#ifdef NUCLEO_HAS_MTMD
template <typename T, typename = void>
struct has_mtmd_warmup : std::false_type {};

template <typename T>
struct has_mtmd_warmup<T, std::void_t<decltype(std::declval<T &>().warmup)>> : std::true_type {};

template <typename T, typename = void>
struct has_mtmd_print_timings : std::false_type {};

template <typename T>
struct has_mtmd_print_timings<T, std::void_t<decltype(std::declval<T &>().print_timings)>> : std::true_type {};

template <typename T, typename = void>
struct has_mtmd_media_marker : std::false_type {};

template <typename T>
struct has_mtmd_media_marker<T, std::void_t<decltype(std::declval<T &>().media_marker)>> : std::true_type {};

bool model_may_have_integrated_vision_locked() {
    if (g_model == nullptr) return false;
    if (g_cached_tmpl_lower.find("<|vision_start|>") != std::string::npos ||
        g_cached_tmpl_lower.find("<|image_pad|>") != std::string::npos ||
        g_cached_tmpl_lower.find("<|image|>") != std::string::npos ||
        g_cached_tmpl_lower.find("<image>") != std::string::npos ||
        g_cached_tmpl_lower.find("<start_of_image>") != std::string::npos ||
        g_cached_tmpl_lower.find("<|img|>") != std::string::npos ||
        g_cached_tmpl_lower.find("<|video_pad|>") != std::string::npos) {
        return true;
    }
    const int32_t meta_count = llama_model_meta_count(g_model);
    std::vector<char> key_buf(256);
    for (int32_t i = 0; i < meta_count; ++i) {
        const int32_t klen = llama_model_meta_key_by_index(g_model, i, key_buf.data(), key_buf.size());
        if (klen <= 0) continue;
        const std::string key = to_lower_ascii(
            std::string(key_buf.data(), static_cast<size_t>(std::min<int32_t>(klen, static_cast<int32_t>(key_buf.size()) - 1)))
        );
        if (key.find("clip.") != std::string::npos ||
            key.find("vision") != std::string::npos ||
            key.find("mmproj") != std::string::npos ||
            key.find("spatial_merge") != std::string::npos ||
            key.find("image_token") != std::string::npos) {
            return true;
        }
    }
    return false;
}

bool load_mmproj_locked(const std::string & mmproj_path, bool is_integrated_probe = false) {
    if (mmproj_path.empty()) {
        free_mmproj_locked();
        return false;
    }
    if (g_model == nullptr) {
        LOGE("load_mmproj_locked chamado sem g_model carregado");
        return false;
    }

    uint64_t mmproj_bytes = 0;
    if (!verify_gguf_file(mmproj_path, mmproj_bytes)) {
        if (!is_integrated_probe) {
            LOGE("Arquivo mmproj inválido ou inacessível: %s", mmproj_path.c_str());
        }
        return false;
    }

    if (g_mtmd_ctx != nullptr &&
        g_loaded_mmproj_path == mmproj_path &&
        g_loaded_mmproj_bytes == mmproj_bytes &&
        g_loaded_vision_is_integrated == is_integrated_probe) {
        return mtmd_support_vision(g_mtmd_ctx);
    }

    free_mmproj_locked();

    const auto t0 = std::chrono::steady_clock::now();
    mtmd_context_params mparams = mtmd_context_params_default();
    mparams.use_gpu = llama_supports_gpu_offload();
    mparams.n_threads = recommended_prefill_threads();
    if constexpr (has_mtmd_print_timings<mtmd_context_params>::value) {
        mparams.print_timings = false;
    }
    if constexpr (has_mtmd_warmup<mtmd_context_params>::value) {
        mparams.warmup = false;
    }
    if constexpr (has_mtmd_media_marker<mtmd_context_params>::value) {
        mparams.media_marker = mtmd_default_marker();
    }

    g_mtmd_ctx = mtmd_init_from_file(mmproj_path.c_str(), g_model, mparams);
    if (g_mtmd_ctx == nullptr) {
        if (is_integrated_probe) {
            LOGI("GGUF sem projetor de visão integrado (%s); se for modelo split, anexe o mmproj.", mmproj_path.c_str());
        } else {
            LOGE("mtmd_init_from_file falhou para %s", mmproj_path.c_str());
        }
        return false;
    }
    const bool supports_vis = mtmd_support_vision(g_mtmd_ctx);
    if (!supports_vis && is_integrated_probe) {
        free_mmproj_locked();
        LOGI("GGUF possui bloco multimodal sem visão ativa: %s", mmproj_path.c_str());
        return false;
    }
    g_loaded_mmproj_path = mmproj_path;
    g_loaded_mmproj_bytes = mmproj_bytes;
    g_loaded_vision_is_integrated = is_integrated_probe;
    const auto elapsed_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - t0
    ).count();
    LOGI("Projetor multimodal %s carregado em %lld ms (%.1f MB, vision=%d, threads=%d): %s",
         is_integrated_probe ? "integrado" : "externo",
         static_cast<long long>(elapsed_ms),
         static_cast<double>(mmproj_bytes) / (1024.0 * 1024.0),
         supports_vis ? 1 : 0,
         mparams.n_threads,
         mmproj_path.c_str());
    return supports_vis;
}
#endif

std::string to_upper_ascii(const std::string & input) {
    std::string out = input;
    for (char & ch : out) {
        ch = static_cast<char>(std::toupper(static_cast<unsigned char>(ch)));
    }
    return out;
}

std::string normalize_kv_label(const std::string & raw) {
    const std::string u = to_upper_ascii(raw);
    if (u == "Q8_0" || u == "Q8") return "Q8_0";
    if (u == "Q5_1") return "Q5_1";
    if (u == "Q5_0" || u == "Q5") return "Q5_0";
    if (u == "Q4_1") return "Q4_1";
    if (u == "Q4_0" || u == "Q4") return "Q4_0";
    if (u == "Q6_K" || u == "Q6") {
        LOGI("KV type %s não é suportado pelo llama.cpp; usando Q5_1 como substituto seguro", u.c_str());
        return "Q5_1";
    }
    return "F16";
}

enum ggml_type kv_label_to_ggml_type(const std::string & label) {
    if (label == "Q8_0") return GGML_TYPE_Q8_0;
    if (label == "Q5_1") return GGML_TYPE_Q5_1;
    if (label == "Q5_0") return GGML_TYPE_Q5_0;
    if (label == "Q4_1") return GGML_TYPE_Q4_1;
    if (label == "Q4_0") return GGML_TYPE_Q4_0;
    return GGML_TYPE_F16;
}

std::string normalize_fa_label(const std::string & raw, const std::string & kv_v_label) {
    const std::string u = to_upper_ascii(raw);
    std::string norm = "AUTO";
    if (u == "ENABLED" || u == "ON" || u == "TRUE" || u == "1") {
        norm = "ENABLED";
    } else if (u == "DISABLED" || u == "OFF" || u == "FALSE" || u == "0") {
        norm = "DISABLED";
    }
    if (kv_v_label != "F16" && norm == "DISABLED") {
        LOGI("KV type_v=%s exige Flash Attention; promovendo FA para ENABLED", kv_v_label.c_str());
        norm = "ENABLED";
    }
    return norm;
}

template <typename ContextParams>
void configure_context_params(
    ContextParams & cparams,
    const std::string & kv_k_label,
    const std::string & kv_v_label,
    const std::string & fa_label
) {
    if constexpr (has_abort_callback<ContextParams>::value) {
        cparams.abort_callback = nucleo_abort_callback;
        cparams.abort_callback_data = nullptr;
    }
    if constexpr (has_type_k<ContextParams>::value) {
        cparams.type_k = kv_label_to_ggml_type(kv_k_label);
    }
    if constexpr (has_type_v<ContextParams>::value) {
        cparams.type_v = kv_label_to_ggml_type(kv_v_label);
    }
    if constexpr (has_flash_attn_type<ContextParams>::value) {
        if (fa_label == "ENABLED") {
            cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
        } else if (fa_label == "DISABLED") {
            cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_DISABLED;
        } else {
            cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
        }
    } else if constexpr (has_flash_attn_bool<ContextParams>::value) {
        cparams.flash_attn = (fa_label == "ENABLED") || (fa_label == "AUTO" && kv_v_label != "F16");
    }
}

// Compatibilidade automática com assinaturas de llama_sampler_init_penalties (4 ou 5 argumentos com n_vocab)
template <typename Fn>
llama_sampler * invoke_penalties_sampler(
    Fn fn,
    int32_t n_vocab,
    int32_t penalty_last_n,
    float penalty_repeat,
    float penalty_freq,
    float penalty_present
) {
    if constexpr (std::is_invocable_r_v<llama_sampler *, Fn, int32_t, int32_t, float, float, float>) {
        return fn(n_vocab, penalty_last_n, penalty_repeat, penalty_freq, penalty_present);
    } else {
        return fn(penalty_last_n, penalty_repeat, penalty_freq, penalty_present);
    }
}

// Retorna quantos bytes iniciais de `s` formam sequências UTF-8 completas
size_t valid_utf8_prefix_len(const std::string & s) {
    size_t i = 0;
    const size_t n = s.size();
    while (i < n) {
        unsigned char c = static_cast<unsigned char>(s[i]);
        size_t len = 1;
        if ((c & 0x80) == 0x00) {
            len = 1;
        } else if ((c & 0xE0) == 0xC0) {
            len = 2;
        } else if ((c & 0xF0) == 0xE0) {
            len = 3;
        } else if ((c & 0xF8) == 0xF0) {
            len = 4;
        } else {
            // Byte inválido isolado -> avança 1 para não travar stream
            ++i;
            continue;
        }
        if (i + len > n) {
            break; // sequência incompleta no final do buffer
        }
        i += len;
    }
    return i;
}

bool emit_bytes_span_to_callback(
    JNIEnv * env,
    jobject callback,
    jmethodID on_token_method,
    const char * data,
    size_t len
) {
    if (len == 0 || data == nullptr) return true;
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(len));
    if (arr == nullptr) {
        LOGE("Falha ao alocar jbyteArray de %zu bytes", len);
        return false;
    }
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte *>(data));
    env->CallVoidMethod(callback, on_token_method, arr);
    env->DeleteLocalRef(arr);
    if (env->ExceptionCheck()) {
        LOGE("Exceção Java lançada dentro de onTokenBytes");
        env->ExceptionDescribe();
        env->ExceptionClear();
        return false;
    }
    return true;
}

bool emit_bytes_to_callback(JNIEnv * env, jobject callback, jmethodID on_token_method, const std::string & chunk) {
    return emit_bytes_span_to_callback(env, callback, on_token_method, chunk.data(), chunk.size());
}

bool emit_prefill_progress(
    JNIEnv * env,
    jobject callback,
    jmethodID on_prefill_method,
    int32_t processed,
    int32_t total
) {
    if (on_prefill_method == nullptr) return true;
    env->CallVoidMethod(
        callback,
        on_prefill_method,
        static_cast<jint>(processed),
        static_cast<jint>(total)
    );
    if (env->ExceptionCheck()) {
        LOGE("Exceção Java lançada dentro de onPrefillProgress");
        env->ExceptionDescribe();
        env->ExceptionClear();
        return false;
    }
    return true;
}

std::string jstring_to_std(JNIEnv * env, jstring jstr) {
    if (jstr == nullptr) return {};
    const char * utf = env->GetStringUTFChars(jstr, nullptr);
    if (utf == nullptr) return {};
    std::string out(utf);
    env->ReleaseStringUTFChars(jstr, utf);
    return out;
}

bool is_ident_char(char ch) {
    const unsigned char u = static_cast<unsigned char>(ch);
    return std::isalnum(u) != 0 || ch == '_';
}

bool contains_word(const std::string & haystack, const std::string & word) {
    if (word.empty()) return false;
    size_t pos = 0;
    while ((pos = haystack.find(word, pos)) != std::string::npos) {
        const bool left_ok = (pos == 0) || !is_ident_char(haystack[pos - 1]);
        const size_t end_pos = pos + word.size();
        const bool right_ok = (end_pos >= haystack.size()) || !is_ident_char(haystack[end_pos]);
        if (left_ok && right_ok) {
            return true;
        }
        pos += word.size();
    }
    return false;
}

std::string collect_combined_template_locked() {
    if (g_model == nullptr) return {};
    std::string combined;
    const char * main_tmpl = llama_model_chat_template(g_model, nullptr);
    if (main_tmpl != nullptr) {
        combined += main_tmpl;
    }

    const int32_t meta_count = llama_model_meta_count(g_model);
    std::vector<char> key_buf(256);
    std::vector<char> val_buf(4096);
    for (int32_t i = 0; i < meta_count; ++i) {
        const int32_t klen = llama_model_meta_key_by_index(g_model, i, key_buf.data(), key_buf.size());
        if (klen <= 0) continue;
        std::string key(key_buf.data(), static_cast<size_t>(std::min<int32_t>(klen, static_cast<int32_t>(key_buf.size()) - 1)));
        if (key.find("tokenizer.chat_template") == 0) {
            int32_t vlen = llama_model_meta_val_str_by_index(g_model, i, val_buf.data(), val_buf.size());
            if (vlen >= static_cast<int32_t>(val_buf.size())) {
                val_buf.resize(static_cast<size_t>(vlen) + 1);
                vlen = llama_model_meta_val_str_by_index(g_model, i, val_buf.data(), val_buf.size());
            }
            if (vlen > 0) {
                combined.push_back('\n');
                combined.append(val_buf.data(), static_cast<size_t>(vlen));
            }
        }
    }
    return combined;
}

std::vector<std::string> detect_thinking_modes_locked() {
    if (g_model == nullptr) return {};

    if (g_cached_tmpl_lower.empty()) {
        g_cached_tmpl_lower = to_lower_ascii(collect_combined_template_locked());
    }
    const std::string & tmpl_lower = g_cached_tmpl_lower;

    // 1. Verifica se o template define níveis explícitos de raciocínio (ex.: reasoning_effort: low/medium/high/xhigh)
    const bool has_effort_var =
        (tmpl_lower.find("reasoning_effort") != std::string::npos) ||
        (tmpl_lower.find("reasoning_level") != std::string::npos) ||
        (tmpl_lower.find("thinking_effort") != std::string::npos) ||
        (tmpl_lower.find("reasoning:") != std::string::npos);

    if (has_effort_var) {
        static const char * kCandidateLevels[] = {"minimal", "low", "medium", "high", "xhigh"};
        std::vector<std::string> levels;
        for (const char * lvl : kCandidateLevels) {
            if (contains_word(tmpl_lower, lvl)) {
                levels.emplace_back(lvl);
            }
        }
        if (levels.size() >= 2) {
            std::vector<std::string> result;
            result.emplace_back("off");
            result.insert(result.end(), levels.begin(), levels.end());
            return result;
        }
    }

    // 2. Verifica suporte binário a thinking pelo template do GGUF (enable_thinking / <think> / <|think|> / <thought> / <|channel>thought)
    bool supports_binary =
        (tmpl_lower.find("enable_thinking") != std::string::npos) ||
        (tmpl_lower.find("<think>") != std::string::npos) ||
        (tmpl_lower.find("</think>") != std::string::npos) ||
        (tmpl_lower.find("<|think|>") != std::string::npos) ||
        (tmpl_lower.find("<thought>") != std::string::npos) ||
        (tmpl_lower.find("<|channel>thought") != std::string::npos) ||
        (tmpl_lower.find("<channel|>") != std::string::npos) ||
        (tmpl_lower.find("<|channel|>thought") != std::string::npos);

    if (!supports_binary) {
        const char * default_tmpl = llama_model_chat_template(g_model, nullptr);
        llama_chat_message probe_msg{"user", "hi"};
        std::vector<char> probe_buf(1024);
        int32_t probe_len = invoke_chat_template(
            llama_chat_apply_template,
            g_model,
            default_tmpl,
            &probe_msg,
            1,
            true,
            probe_buf.data(),
            static_cast<int32_t>(probe_buf.size())
        );
        if (probe_len > static_cast<int32_t>(probe_buf.size())) {
            probe_buf.resize(static_cast<size_t>(probe_len) + 1);
            probe_len = invoke_chat_template(
                llama_chat_apply_template,
                g_model,
                default_tmpl,
                &probe_msg,
                1,
                true,
                probe_buf.data(),
                static_cast<int32_t>(probe_buf.size())
            );
        }
        if (probe_len > 0) {
            std::string rendered_probe(probe_buf.data(), static_cast<size_t>(std::min<int32_t>(probe_len, static_cast<int32_t>(probe_buf.size()))));
            std::string rendered_lower = to_lower_ascii(rendered_probe);
            if (rendered_lower.find("<think>") != std::string::npos ||
                rendered_lower.find("<|think|>") != std::string::npos ||
                rendered_lower.find("<thought>") != std::string::npos ||
                rendered_lower.find("<|channel>thought") != std::string::npos ||
                rendered_lower.find("<channel|>") != std::string::npos) {
                supports_binary = true;
            }
        }
    }

    if (supports_binary) {
        return {"off", "on"};
    }
    return {};
}

size_t find_last_assistant_turn_pos(const std::string & prompt_text) {
    static const char * kRoleMarkers[] = {
        "<|turn>model",
        "<start_of_turn>model",
        "<|im_start|>assistant",
        "<|start_header_id|>assistant",
        "<|assistant|>",
        "[|assistant|]",
        "<|start|>assistant"
    };
    size_t best_pos = std::string::npos;
    for (const char * marker : kRoleMarkers) {
        const size_t pos = prompt_text.rfind(marker);
        if (pos != std::string::npos && (best_pos == std::string::npos || pos > best_pos)) {
            best_pos = pos;
        }
    }
    if (best_pos != std::string::npos) {
        return best_pos;
    }
    return prompt_text.rfind("assistant");
}

std::string detect_prompt_open_think_tag(const std::string & prompt_text) {
    const size_t last_turn = find_last_assistant_turn_pos(prompt_text);
    if (last_turn == std::string::npos) return {};

    const size_t ch_open = prompt_text.find("<|channel>thought", last_turn);
    if (ch_open != std::string::npos && prompt_text.find("<channel|>", ch_open) == std::string::npos) {
        return "<|channel>thought\n";
    }
    const size_t ch_pipe_open = prompt_text.find("<|channel|>thought", last_turn);
    if (ch_pipe_open != std::string::npos &&
        prompt_text.find("<|channel|>", ch_pipe_open + 18) == std::string::npos &&
        prompt_text.find("<channel|>", ch_pipe_open + 18) == std::string::npos) {
        return "<|channel|>thought\n";
    }
    const size_t think_open = prompt_text.find("<think>", last_turn);
    if (think_open != std::string::npos && prompt_text.find("</think>", think_open) == std::string::npos) {
        return "<think>\n";
    }
    const size_t thought_open = prompt_text.find("<thought>", last_turn);
    if (thought_open != std::string::npos && prompt_text.find("</thought>", thought_open) == std::string::npos) {
        return "<thought>\n";
    }
    return {};
}

bool contains_open_thinking_tag(const std::string & text) {
    return text.find("<think>") != std::string::npos ||
           text.find("<|channel>thought") != std::string::npos ||
           text.find("<|channel|>thought") != std::string::npos ||
           text.find("<thought>") != std::string::npos ||
           text.find("<|channel|>analysis<|message|>") != std::string::npos;
}

bool contains_close_thinking_tag(const std::string & text) {
    return text.find("</think>") != std::string::npos ||
           text.find("<channel|>") != std::string::npos ||
           text.find("</thought>") != std::string::npos ||
           text.find("<|/think|>") != std::string::npos ||
           text.find("<|channel|>final<|message|>") != std::string::npos;
}

void apply_thinking_mode_to_prompt(
    std::string & prompt_text,
    const std::string & tmpl_lower,
    const std::string & raw_mode,
    bool used_jinja
) {
    if (raw_mode.empty()) return;
    const std::string mode = to_lower_ascii(raw_mode);

    const bool tmpl_is_gemma_channel =
        (tmpl_lower.find("<|channel>thought") != std::string::npos) ||
        (tmpl_lower.find("<channel|>") != std::string::npos) ||
        (tmpl_lower.find("<|think|>") != std::string::npos);

    if (tmpl_is_gemma_channel) {
        // Gemma 4 controla thinking via <|think|> no turno system e usa <|channel>thought ... <channel|>;
        // nunca injetar <think> estilo Qwen no prompt do Gemma 4.
        if (!used_jinja) {
            if (mode == "off") {
                const size_t think_tok = prompt_text.find("<|think|>");
                if (think_tok != std::string::npos) {
                    prompt_text.erase(think_tok, 9);
                }
                const size_t last_turn = find_last_assistant_turn_pos(prompt_text);
                if (last_turn != std::string::npos) {
                    const size_t ch_open = prompt_text.find("<|channel>thought", last_turn);
                    if (ch_open != std::string::npos && prompt_text.find("<channel|>", ch_open) == std::string::npos) {
                        if (!prompt_text.empty() && prompt_text.back() != '\n') {
                            prompt_text += "\n";
                        }
                        prompt_text += "<channel|>\n";
                    }
                }
            } else {
                if (prompt_text.find("<|think|>") == std::string::npos) {
                    const size_t sys_nl = prompt_text.find("<|turn>system\n");
                    if (sys_nl != std::string::npos) {
                        prompt_text.insert(sys_nl + 14, "<|think|>");
                    } else {
                        const size_t sys_pos = prompt_text.find("<|turn>system");
                        if (sys_pos != std::string::npos) {
                            prompt_text.insert(sys_pos + 13, "\n<|think|>");
                        } else {
                            const size_t usr_pos = prompt_text.find("<|turn>user");
                            if (usr_pos != std::string::npos) {
                                prompt_text.insert(usr_pos, "<|turn>system\n<|think|><turn|>\n");
                            }
                        }
                    }
                }
            }
        }
        return;
    }

    const bool tmpl_has_think_tags =
        (tmpl_lower.find("<think>") != std::string::npos) &&
        (tmpl_lower.find("</think>") != std::string::npos);
    const bool tmpl_has_reasoning_line =
        (tmpl_lower.find("reasoning:") != std::string::npos) ||
        (tmpl_lower.find("reasoning_effort") != std::string::npos);

    // Atualiza linha "Reasoning: <nivel>" caso presente no prompt renderizado
    if (tmpl_has_reasoning_line) {
        const std::string prompt_lower = to_lower_ascii(prompt_text);
        const size_t r_pos = prompt_lower.find("reasoning:");
        if (r_pos != std::string::npos) {
            size_t val_start = r_pos + 10;
            while (val_start < prompt_text.size() && (prompt_text[val_start] == ' ' || prompt_text[val_start] == '\t')) {
                ++val_start;
            }
            size_t val_end = val_start;
            while (val_end < prompt_text.size() && prompt_text[val_end] != '\n' && prompt_text[val_end] != '\r' && !std::isspace(static_cast<unsigned char>(prompt_text[val_end]))) {
                ++val_end;
            }
            if (mode == "off") {
                if (contains_word(tmpl_lower, "none")) {
                    prompt_text.replace(val_start, val_end - val_start, "none");
                } else {
                    size_t line_start = prompt_text.rfind('\n', r_pos);
                    size_t line_end = prompt_text.find('\n', val_end);
                    if (line_start != std::string::npos && line_end != std::string::npos) {
                        prompt_text.erase(line_start, line_end - line_start);
                    }
                }
            } else if (mode != "on") {
                prompt_text.replace(val_start, val_end - val_start, mode);
            }
        } else if (mode != "off" && mode != "on") {
            const size_t sys_end = prompt_text.find("<|im_end|>");
            if (sys_end != std::string::npos) {
                prompt_text.insert(sys_end, "\nReasoning: " + mode);
            }
        }
    }

    const size_t last_ass = find_last_assistant_turn_pos(prompt_text);
    if (last_ass == std::string::npos) return;

    const size_t open_pos = prompt_text.find("<think>", last_ass);
    const size_t close_pos = prompt_text.find("</think>", last_ass);

    if (mode == "off") {
        if (open_pos != std::string::npos && close_pos == std::string::npos) {
            // Prompt abriu <think> -> fecha com bloco vazio para pular direto para a resposta
            if (!prompt_text.empty() && prompt_text.back() != '\n') {
                prompt_text += "\n";
            }
            prompt_text += "\n</think>\n\n";
        } else if (open_pos == std::string::npos && close_pos == std::string::npos && tmpl_has_think_tags) {
            if (!prompt_text.empty() && prompt_text.back() != '\n') {
                prompt_text += "\n";
            }
            prompt_text += "<think>\n\n</think>\n\n";
        }
    } else {
        // "on" ou nível explícito (low/medium/high/xhigh)
        if (open_pos != std::string::npos && close_pos != std::string::npos && close_pos > open_pos) {
            const std::string between = prompt_text.substr(open_pos + 7, close_pos - (open_pos + 7));
            const bool only_ws = std::all_of(between.begin(), between.end(), [](unsigned char c) {
                return std::isspace(c) != 0;
            });
            if (only_ws) {
                // Template fechou um bloco <think></think> vazio por padrão -> reabre para permitir thinking
                prompt_text.erase(open_pos);
                prompt_text += "<think>\n";
            }
        } else if (open_pos == std::string::npos && (tmpl_has_think_tags || tmpl_lower.find("enable_thinking") != std::string::npos)) {
            if (!prompt_text.empty() && prompt_text.back() != '\n') {
                prompt_text += "\n";
            }
            prompt_text += "<think>\n";
        }
    }
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_example_engine_LlamaCppNativeBridge_nativeSystemInfo(
    JNIEnv * env,
    jobject /* thiz */
) {
    ensure_backend_init();
    const char * info = llama_print_system_info();
    return env->NewStringUTF(info != nullptr ? info : "llama.cpp arm64");
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_LlamaCppNativeBridge_nativeDrainLogs(
    JNIEnv * env,
    jobject /* thiz */
) {
    std::deque<std::string> drained;
    {
        std::lock_guard<std::mutex> lock(g_log_mutex);
        if (!g_pending_llama_line.empty()) {
            push_log_line_locked(g_pending_llama_line);
            g_pending_llama_line.clear();
        }
        drained.swap(g_log_queue);
    }

    jclass str_cls = env->FindClass("java/lang/String");
    jobjectArray result = env->NewObjectArray(static_cast<jsize>(drained.size()), str_cls, nullptr);
    if (result == nullptr) {
        env->DeleteLocalRef(str_cls);
        return nullptr;
    }
    jsize idx = 0;
    for (const std::string & line : drained) {
        jstring jline = env->NewStringUTF(line.c_str());
        if (jline != nullptr) {
            env->SetObjectArrayElement(result, idx, jline);
            env->DeleteLocalRef(jline);
        }
        ++idx;
    }
    env->DeleteLocalRef(str_cls);
    return result;
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_LlamaCppNativeBridge_nativeGetThinkingModes(
    JNIEnv * env,
    jobject /* thiz */
) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    const std::vector<std::string> modes = detect_thinking_modes_locked();

    jclass str_cls = env->FindClass("java/lang/String");
    jobjectArray result = env->NewObjectArray(static_cast<jsize>(modes.size()), str_cls, nullptr);
    if (result == nullptr) {
        env->DeleteLocalRef(str_cls);
        return nullptr;
    }
    for (size_t i = 0; i < modes.size(); ++i) {
        jstring jmode = env->NewStringUTF(modes[i].c_str());
        if (jmode != nullptr) {
            env->SetObjectArrayElement(result, static_cast<jsize>(i), jmode);
            env->DeleteLocalRef(jmode);
        }
    }
    env->DeleteLocalRef(str_cls);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_example_engine_LlamaCppNativeBridge_nativeLoadModel(
    JNIEnv * env,
    jobject /* thiz */,
    jstring jmodel_path,
    jstring jmmproj_path,
    jint n_ctx_requested,
    jstring jkv_type_k,
    jstring jkv_type_v,
    jstring jfa_mode
) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    ensure_backend_init();
    g_cancel_requested.store(false);

    const std::string model_path = jstring_to_std(env, jmodel_path);
    if (model_path.empty()) {
        LOGE("nativeLoadModel: caminho vazio");
        return JNI_FALSE;
    }
    const std::string mmproj_path = jstring_to_std(env, jmmproj_path);

    const int32_t target_ctx = std::clamp(static_cast<int32_t>(n_ctx_requested), 512, 131072);
    std::string kv_k_label = normalize_kv_label(jstring_to_std(env, jkv_type_k));
    std::string kv_v_label = normalize_kv_label(jstring_to_std(env, jkv_type_v));
    std::string fa_label = normalize_fa_label(jstring_to_std(env, jfa_mode), kv_v_label);
    const int32_t resolved_threads = resolve_thread_count();
    const bool pin_affinity = get_env_bool("NUCLEO_AFFINITY", true);
    const bool allow_extra_bufts = get_env_bool("NUCLEO_EXTRA_BUFTS", true);
    const bool use_mlock = get_env_bool("NUCLEO_USE_MLOCK", false);

    if (g_model != nullptr && g_ctx != nullptr &&
        g_loaded_model_path == model_path &&
        g_loaded_ctx_size == target_ctx &&
        g_loaded_kv_type_k == kv_k_label &&
        g_loaded_kv_type_v == kv_v_label &&
        g_loaded_fa_mode == fa_label &&
        g_loaded_threads == resolved_threads &&
        g_loaded_affinity == pin_affinity &&
        g_loaded_extra_bufts == allow_extra_bufts &&
        g_loaded_mlock == use_mlock) {
#ifdef NUCLEO_HAS_MTMD
        if (!mmproj_path.empty()) {
            load_mmproj_locked(mmproj_path, false);
        } else {
            if (!g_loaded_vision_is_integrated || g_loaded_mmproj_path != model_path || g_mtmd_ctx == nullptr) {
                free_mmproj_locked();
                if (model_may_have_integrated_vision_locked()) {
                    load_mmproj_locked(model_path, true);
                }
            }
        }
        const bool vision_needs_larger_ubatch =
            (g_mtmd_ctx != nullptr && mtmd_support_vision(g_mtmd_ctx) && llama_n_ubatch(g_ctx) < 1024);
        const char * mmproj_label = mmproj_path.empty()
            ? (g_loaded_vision_is_integrated ? "integrated" : "none")
            : mmproj_path.c_str();
#else
        const bool vision_needs_larger_ubatch = false;
        const char * mmproj_label = "disabled";
#endif
        if (!vision_needs_larger_ubatch) {
            LOGI("nativeLoadModel: reutilizando modelo já em memória (%s, n_ctx=%d, n_ubatch=%u, kv=%s/%s, fa=%s, threads=%d, affinity=%d, extra_bufts=%d, mlock=%d, mmproj=%s)",
                 model_path.c_str(), target_ctx, llama_n_ubatch(g_ctx), kv_k_label.c_str(), kv_v_label.c_str(), fa_label.c_str(),
                 resolved_threads, pin_affinity ? 1 : 0, allow_extra_bufts ? 1 : 0, use_mlock ? 1 : 0,
                 mmproj_label);
            return JNI_TRUE;
        }
        LOGI("nativeLoadModel: recriando contexto para ampliar n_ubatch p/ visão (atual=%u -> 1024)", llama_n_ubatch(g_ctx));
    }

    const bool can_reuse_loaded_weights = (
        g_model != nullptr &&
        g_loaded_model_path == model_path &&
        g_loaded_extra_bufts == allow_extra_bufts &&
        g_loaded_mlock == use_mlock
    );
    const auto load_t0 = std::chrono::steady_clock::now();

    if (can_reuse_loaded_weights) {
        LOGI("nativeLoadModel: reconfigurando contexto em memória (%s, n_ctx %d->%d, kv %s/%s->%s/%s, fa %s->%s, threads=%d)",
             model_path.c_str(),
             g_loaded_ctx_size, target_ctx,
             g_loaded_kv_type_k.c_str(), g_loaded_kv_type_v.c_str(),
             kv_k_label.c_str(), kv_v_label.c_str(),
             g_loaded_fa_mode.c_str(), fa_label.c_str(),
             resolved_threads);
        if (g_ctx != nullptr) {
            llama_free(g_ctx);
            g_ctx = nullptr;
        }
        g_loaded_ctx_size = 0;
        g_cached_tokens.clear();
    } else {
        uint64_t file_size_bytes = 0;
        if (!verify_gguf_file(model_path, file_size_bytes)) {
            return JNI_FALSE;
        }

        unload_locked();

        const uint64_t mem_avail_bytes = get_mem_available_bytes();
        const double model_mb = static_cast<double>(file_size_bytes) / (1024.0 * 1024.0);
        const double mem_avail_mb = static_cast<double>(mem_avail_bytes) / (1024.0 * 1024.0);
        // O repack troca pesos descartáveis (mmap) por uma cópia anônima que não comprime em zRAM: só vale se ela couber
        // com folga para o sistema e o contexto.
        // shortcut: ~32 KB por token de contexto é uma média entre modelos; ler o KV real do GGUF se errar em algum.
        const uint64_t repack_reserve_bytes = 512ULL * 1024ULL * 1024ULL + static_cast<uint64_t>(target_ctx) * 32ULL * 1024ULL;
        bool use_extra_bufts = allow_extra_bufts &&
            ((mem_avail_bytes == 0) || (mem_avail_bytes >= file_size_bytes + repack_reserve_bytes));

        LOGI("nativeLoadModel: iniciando carga de %s (%.1f MB), mem_avail=%.1f MB, extra_bufts=%d (req=%d), mlock=%d, n_ctx=%d, kv=%s/%s, fa=%s, threads=%d",
             model_path.c_str(),
             model_mb,
             mem_avail_mb,
             use_extra_bufts ? 1 : 0,
             allow_extra_bufts ? 1 : 0,
             use_mlock ? 1 : 0,
             target_ctx,
             kv_k_label.c_str(),
             kv_v_label.c_str(),
             fa_label.c_str(),
             resolved_threads);

        LoadProgressState progress_state{};
        llama_model_params mparams = llama_model_default_params();
        configure_model_load_params(mparams, progress_state, use_extra_bufts, use_mlock);
        mparams.n_gpu_layers = llama_supports_gpu_offload() ? 99 : 0;

        g_model = llama_model_load_from_file(model_path.c_str(), mparams);
        if (g_model == nullptr && use_extra_bufts && !g_cancel_requested.load()) {
            LOGI("Carga com extra_bufts falhou; tentando novamente em modo low-RAM (use_extra_bufts=0)...");
            progress_state.last_pct = -1;
            configure_model_load_params(mparams, progress_state, false, use_mlock);
            g_model = llama_model_load_from_file(model_path.c_str(), mparams);
            use_extra_bufts = false;
        }
        if (g_model == nullptr) {
            if (g_cancel_requested.load()) {
                LOGI("Carga GGUF interrompida por cancelamento do usuário");
            } else {
                LOGE("Falha ao carregar modelo GGUF: %s", model_path.c_str());
            }
            return JNI_FALSE;
        }
        g_active_extra_bufts = use_extra_bufts;

        const auto load_t1 = std::chrono::steady_clock::now();
        const auto load_ms = std::chrono::duration_cast<std::chrono::milliseconds>(load_t1 - load_t0).count();
        LOGI("llama_model_load_from_file concluído em %lld ms (extra_bufts=%d, mlock=%d)",
             static_cast<long long>(load_ms), g_active_extra_bufts ? 1 : 0, use_mlock ? 1 : 0);

        if (g_cancel_requested.load()) {
            LOGI("Carga abortada por cancelamento do usuário");
            unload_locked();
            return JNI_FALSE;
        }

#ifdef NUCLEO_HAS_LLAMA_COMMON
        g_cached_chat_templates = common_chat_templates_init(g_model, "");
#endif
        g_cached_tmpl_lower = to_lower_ascii(collect_combined_template_locked());
    }

#ifdef NUCLEO_HAS_MTMD
    if (!mmproj_path.empty()) {
        load_mmproj_locked(mmproj_path, false);
    } else {
        if (!g_loaded_vision_is_integrated || g_loaded_mmproj_path != model_path || g_mtmd_ctx == nullptr) {
            free_mmproj_locked();
            if (model_may_have_integrated_vision_locked()) {
                load_mmproj_locked(model_path, true);
            }
        }
    }
    const bool has_vision_ctx = (g_mtmd_ctx != nullptr && mtmd_support_vision(g_mtmd_ctx));
#else
    const bool has_vision_ctx = false;
#endif

    const auto ctx_t0 = std::chrono::steady_clock::now();
    int32_t effective_ctx = target_ctx;
    const uint32_t target_batch = has_vision_ctx
        ? std::min<uint32_t>(1024U, static_cast<uint32_t>(effective_ctx))
        : 512U;
    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(effective_ctx);
    cparams.n_batch = target_batch;
    cparams.n_ubatch = target_batch;
    cparams.n_threads = resolved_threads;
    cparams.n_threads_batch = resolved_threads;
    configure_context_params(cparams, kv_k_label, kv_v_label, fa_label);
    // Páginas do modelo já em cache contam como RAM disponível, então isto só liga quando ele não cabe inteiro.
    const uint64_t ctx_mem_avail = get_mem_available_bytes();
    const bool moe_prefetch = !g_active_extra_bufts && ctx_mem_avail > 0 && llama_model_size(g_model) > ctx_mem_avail;
    if (moe_prefetch) {
        cparams.cb_eval = moe_prefetch_eval_cb;
    }

    BigCoreAffinityGuard affinity_guard(pin_affinity, resolved_threads);
    g_ctx = llama_init_from_model(g_model, cparams);
    while (g_ctx == nullptr && effective_ctx > 4096) {
        const int32_t fallback_ctx = std::max<int32_t>(4096, effective_ctx / 2);
        LOGI("Falha ao alocar contexto n_ctx=%d; tentando fallback para n_ctx=%d...", effective_ctx, fallback_ctx);
        effective_ctx = fallback_ctx;
        cparams.n_ctx = static_cast<uint32_t>(effective_ctx);
        g_ctx = llama_init_from_model(g_model, cparams);
    }
    if (g_ctx == nullptr && (kv_k_label != "F16" || kv_v_label != "F16" || fa_label != "ENABLED")) {
        LOGI("Contexto com kv=%s/%s fa=%s falhou para este modelo; tentando fallback seguro (F16/F16/ENABLED)...",
             kv_k_label.c_str(), kv_v_label.c_str(), fa_label.c_str());
        kv_k_label = "F16";
        kv_v_label = "F16";
        fa_label = "ENABLED";
        configure_context_params(cparams, kv_k_label, kv_v_label, fa_label);
        g_ctx = llama_init_from_model(g_model, cparams);
    }
    if (g_ctx == nullptr) {
        LOGE("Falha ao criar contexto llama.cpp (n_ctx=%d)", effective_ctx);
        unload_locked();
        return JNI_FALSE;
    }

    const auto ctx_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - ctx_t0
    ).count();

    g_loaded_model_path = model_path;
    g_loaded_ctx_size = effective_ctx;
    g_loaded_kv_type_k = kv_k_label;
    g_loaded_kv_type_v = kv_v_label;
    g_loaded_fa_mode = fa_label;
    g_loaded_extra_bufts = allow_extra_bufts;
    g_loaded_mlock = use_mlock;
    g_loaded_threads = resolved_threads;
    g_loaded_affinity = pin_affinity;
    g_cached_tokens.clear();

    LOGI("Contexto criado em %lld ms (n_ctx=%d, n_batch=%u, n_ubatch=%u, kv_k=%s, kv_v=%s, fa=%s, threads=%d/%d, affinity=%d[%d], big_cores=%d, hw_cores=%u, extra_bufts=%d, moe_prefetch=%d)",
         static_cast<long long>(ctx_ms),
         effective_ctx,
         cparams.n_batch,
         cparams.n_ubatch,
         kv_k_label.c_str(),
         kv_v_label.c_str(),
         fa_label.c_str(),
         cparams.n_threads,
         cparams.n_threads_batch,
         affinity_guard.is_active() ? 1 : 0,
         affinity_guard.pinned_count(),
         detect_big_core_count(),
         std::thread::hardware_concurrency(),
         g_active_extra_bufts ? 1 : 0,
         moe_prefetch ? 1 : 0);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_engine_LlamaCppNativeBridge_nativeIsVisionReady(
    JNIEnv * /* env */,
    jobject /* thiz */
) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
#ifdef NUCLEO_HAS_MTMD
    return (g_model != nullptr && g_ctx != nullptr && g_mtmd_ctx != nullptr && mtmd_support_vision(g_mtmd_ctx))
        ? JNI_TRUE
        : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jint JNICALL
Java_com_example_engine_LlamaCppNativeBridge_nativeGetContextSize(
    JNIEnv * /* env */,
    jobject /* thiz */
) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    return static_cast<jint>(g_loaded_ctx_size);
}

JNIEXPORT void JNICALL
Java_com_example_engine_LlamaCppNativeBridge_nativeUnloadModel(
    JNIEnv * /* env */,
    jobject /* thiz */
) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    LOGI("nativeUnloadModel chamado");
    unload_locked();
}

JNIEXPORT void JNICALL
Java_com_example_engine_LlamaCppNativeBridge_nativeCancel(
    JNIEnv * /* env */,
    jobject /* thiz */
) {
    g_cancel_requested.store(true);
    LOGI("nativeCancel sinalizado");
}

JNIEXPORT jint JNICALL
Java_com_example_engine_LlamaCppNativeBridge_nativeGenerateStream(
    JNIEnv * env,
    jobject /* thiz */,
    jobjectArray jroles,
    jobjectArray jcontents,
    jfloat temperature,
    jfloat top_p,
    jint top_k,
    jfloat repeat_penalty,
    jint max_tokens,
    jstring jthinking_mode,
    jboolean juse_jinja,
    jobjectArray jimage_rgbs,
    jintArray jimage_widths,
    jintArray jimage_heights,
    jobject callback
) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    g_cancel_requested.store(false);

    if (g_model == nullptr || g_ctx == nullptr) {
        LOGE("nativeGenerateStream chamado sem modelo carregado");
        return -1;
    }

    if (callback == nullptr) {
        LOGE("Callback nulo em nativeGenerateStream");
        return -2;
    }

    const int32_t active_threads = resolve_thread_count();
    const bool pin_affinity = get_env_bool("NUCLEO_AFFINITY", true);
    BigCoreAffinityGuard affinity_guard(pin_affinity, active_threads);

    jclass cb_cls = env->GetObjectClass(callback);
    jmethodID on_token_method = env->GetMethodID(cb_cls, "onTokenBytes", "([B)V");
    jmethodID on_prefill_method = env->GetMethodID(cb_cls, "onPrefillProgress", "(II)V");
    env->DeleteLocalRef(cb_cls);
    if (on_token_method == nullptr) {
        LOGE("Método onTokenBytes([B)V não encontrado no callback");
        return -2;
    }

    struct RawImageInput {
        int width;
        int height;
        std::vector<unsigned char> rgb;
    };
    std::vector<RawImageInput> images;
    if (jimage_rgbs != nullptr && jimage_widths != nullptr && jimage_heights != nullptr) {
        const jsize img_count = env->GetArrayLength(jimage_rgbs);
        const jsize w_count = env->GetArrayLength(jimage_widths);
        const jsize h_count = env->GetArrayLength(jimage_heights);
        const jsize safe_count = std::min(img_count, std::min(w_count, h_count));
        if (safe_count > 0) {
            std::vector<jint> widths(static_cast<size_t>(safe_count));
            std::vector<jint> heights(static_cast<size_t>(safe_count));
            env->GetIntArrayRegion(jimage_widths, 0, safe_count, widths.data());
            env->GetIntArrayRegion(jimage_heights, 0, safe_count, heights.data());
            images.reserve(static_cast<size_t>(safe_count));
            for (jsize idx = 0; idx < safe_count; ++idx) {
                auto jrgb = static_cast<jbyteArray>(env->GetObjectArrayElement(jimage_rgbs, idx));
                if (jrgb == nullptr) continue;
                const jsize rgb_len = env->GetArrayLength(jrgb);
                const int w = static_cast<int>(widths[static_cast<size_t>(idx)]);
                const int h = static_cast<int>(heights[static_cast<size_t>(idx)]);
                const size_t expected_len = (w > 0 && h > 0)
                    ? static_cast<size_t>(w) * static_cast<size_t>(h) * 3ULL
                    : 0ULL;
                if (expected_len > 0 && static_cast<size_t>(rgb_len) == expected_len) {
                    RawImageInput item;
                    item.width = w;
                    item.height = h;
                    item.rgb.resize(expected_len);
                    env->GetByteArrayRegion(jrgb, 0, rgb_len, reinterpret_cast<jbyte *>(item.rgb.data()));
                    images.push_back(std::move(item));
                } else {
                    LOGE("Imagem %d ignorada: tamanho RGB inválido (%d vs %zu para %dx%d)",
                         static_cast<int>(idx), static_cast<int>(rgb_len), expected_len, w, h);
                }
                env->DeleteLocalRef(jrgb);
            }
        }
    }

    const jsize msg_count = env->GetArrayLength(jroles);
    std::vector<std::string> role_storage;
    std::vector<std::string> content_storage;
    role_storage.reserve(msg_count);
    content_storage.reserve(msg_count);

    std::vector<llama_chat_message> chat_msgs;
    chat_msgs.reserve(msg_count);

    for (jsize i = 0; i < msg_count; ++i) {
        auto jrole = static_cast<jstring>(env->GetObjectArrayElement(jroles, i));
        auto jcontent = static_cast<jstring>(env->GetObjectArrayElement(jcontents, i));
        role_storage.push_back(jstring_to_std(env, jrole));
        content_storage.push_back(jstring_to_std(env, jcontent));
        env->DeleteLocalRef(jrole);
        env->DeleteLocalRef(jcontent);

        chat_msgs.push_back(llama_chat_message{
            role_storage.back().c_str(),
            content_storage.back().c_str()
        });
    }

    if (!images.empty()) {
#ifdef NUCLEO_HAS_MTMD
        if (g_mtmd_ctx == nullptr || !mtmd_support_vision(g_mtmd_ctx)) {
            LOGE("Imagem enviada sem projetor multimodal (mmproj) ativo");
            return -10;
        }
        const char * marker_cstr = mtmd_default_marker();
        const std::string marker = (marker_cstr != nullptr && marker_cstr[0] != '\0')
            ? std::string(marker_cstr)
            : std::string("<__media__>");
        std::string marker_prefix;
        for (size_t i = 0; i < images.size(); ++i) {
            marker_prefix += marker;
            marker_prefix.push_back('\n');
        }
        size_t target_idx = content_storage.size();
        for (size_t i = role_storage.size(); i > 0; --i) {
            if (to_lower_ascii(role_storage[i - 1]) == "user") {
                target_idx = i - 1;
                break;
            }
        }
        if (target_idx < content_storage.size()) {
            if (content_storage[target_idx].find(marker) == std::string::npos) {
                content_storage[target_idx] = marker_prefix + content_storage[target_idx];
                chat_msgs[target_idx].content = content_storage[target_idx].c_str();
            }
        }
#else
        LOGE("Binário nativo compilado sem suporte libmtmd (NUCLEO_HAS_MTMD)");
        return -10;
#endif
    }

    const std::string thinking_mode = jstring_to_std(env, jthinking_mode);
    const std::string mode_lower = to_lower_ascii(thinking_mode);
    const bool use_jinja = (juse_jinja == JNI_TRUE);

    std::string prompt_text;
    const char * template_source = "ChatML-fallback";

#ifdef NUCLEO_HAS_LLAMA_COMMON
    if (use_jinja) {
        try {
            if (!g_cached_chat_templates) {
                g_cached_chat_templates = common_chat_templates_init(g_model, "");
            }
            if (g_cached_chat_templates) {
                common_chat_templates_inputs inputs;
                inputs.add_generation_prompt = true;
                inputs.use_jinja = true;
                inputs.messages.reserve(role_storage.size());
                for (size_t i = 0; i < role_storage.size(); ++i) {
                    common_chat_msg cmsg;
                    cmsg.role = role_storage[i];
                    cmsg.content = content_storage[i];
                    inputs.messages.push_back(std::move(cmsg));
                }
                if constexpr (has_input_enable_thinking<common_chat_templates_inputs>::value) {
                    inputs.enable_thinking = (mode_lower != "off");
                }
                if constexpr (has_input_chat_kwargs<common_chat_templates_inputs>::value) {
                    if (mode_lower == "off") {
                        inputs.chat_template_kwargs["enable_thinking"] = "false";
                    } else if (mode_lower == "on") {
                        inputs.chat_template_kwargs["enable_thinking"] = "true";
                    } else if (!mode_lower.empty()) {
                        inputs.chat_template_kwargs["enable_thinking"] = "true";
                        inputs.chat_template_kwargs["reasoning_effort"] = "\"" + mode_lower + "\"";
                    }
                }
                const auto chat_params = common_chat_templates_apply(g_cached_chat_templates.get(), inputs);
                std::string rendered_jinja = extract_chat_prompt_str(chat_params.prompt);
                if (!rendered_jinja.empty()) {
                    prompt_text = std::move(rendered_jinja);
                    template_source = "GGUF-Jinja";
                }
            }
        } catch (const std::exception & ex) {
            LOGI("Template Jinja falhou (%s); usando fallback padrão GGUF", ex.what());
        } catch (...) {
            LOGI("Template Jinja lançou exceção desconhecida; usando fallback padrão GGUF");
        }
    }
#endif

    if (prompt_text.empty()) {
        const char * tmpl = llama_model_chat_template(g_model, nullptr);
        std::vector<char> formatted(4096);
        int32_t formatted_len = invoke_chat_template(
            llama_chat_apply_template,
            g_model,
            tmpl,
            chat_msgs.data(),
            chat_msgs.size(),
            true,
            formatted.data(),
            static_cast<int32_t>(formatted.size())
        );

        if (formatted_len > static_cast<int32_t>(formatted.size())) {
            formatted.resize(static_cast<size_t>(formatted_len) + 1);
            formatted_len = invoke_chat_template(
                llama_chat_apply_template,
                g_model,
                tmpl,
                chat_msgs.data(),
                chat_msgs.size(),
                true,
                formatted.data(),
                static_cast<int32_t>(formatted.size())
            );
        }

        if (formatted_len > 0) {
            prompt_text.assign(formatted.data(), static_cast<size_t>(formatted_len));
            template_source = use_jinja ? "GGUF-BuiltInFallback" : "GGUF-BuiltIn";
        } else {
            for (size_t i = 0; i < chat_msgs.size(); ++i) {
                prompt_text += "<|im_start|>";
                prompt_text += chat_msgs[i].role;
                prompt_text += "\n";
                prompt_text += chat_msgs[i].content;
                prompt_text += "<|im_end|>\n";
            }
            prompt_text += "<|im_start|>assistant\n";
            template_source = "ChatML-fallback";
        }
    }

    if (g_cached_tmpl_lower.empty()) {
        g_cached_tmpl_lower = to_lower_ascii(collect_combined_template_locked());
    }
    const bool rendered_with_jinja = (std::strcmp(template_source, "GGUF-Jinja") == 0);
    apply_thinking_mode_to_prompt(prompt_text, g_cached_tmpl_lower, thinking_mode, rendered_with_jinja);

    const std::string prompt_open_think_tag = detect_prompt_open_think_tag(prompt_text);
    const bool prompt_opens_think = !prompt_open_think_tag.empty();

    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    const int32_t n_ctx = static_cast<int32_t>(llama_n_ctx(g_ctx));
    auto mem = llama_get_memory(g_ctx);
    int32_t n_prompt_tokens = 0;
    bool used_multimodal = false;

    if (!images.empty()) {
#ifdef NUCLEO_HAS_MTMD
        if (g_mtmd_ctx == nullptr || !mtmd_support_vision(g_mtmd_ctx)) {
            LOGE("Imagem enviada sem projetor multimodal (mmproj) ativo");
            return -10;
        }

        const char * marker_cstr = mtmd_default_marker();
        const std::string marker = (marker_cstr != nullptr && marker_cstr[0] != '\0')
            ? std::string(marker_cstr)
            : std::string("<__media__>");
        std::string marker_prefix;
        for (size_t i = 0; i < images.size(); ++i) {
            marker_prefix += marker;
            marker_prefix.push_back('\n');
        }
        if (prompt_text.find(marker) == std::string::npos) {
            LOGI("Template (%s) omitiu marcador '%s'; reinserindo no turno do usuário.", template_source, marker.c_str());
            const size_t last_user_pos = prompt_text.rfind("user\n");
            if (last_user_pos != std::string::npos) {
                prompt_text.insert(last_user_pos + 5, marker_prefix);
            } else {
                prompt_text = marker_prefix + prompt_text;
            }
        }

        std::vector<mtmd_bitmap *> owned_bitmaps;
        owned_bitmaps.reserve(images.size());
        std::vector<const mtmd_bitmap *> bitmap_ptrs;
        bitmap_ptrs.reserve(images.size());
        for (const auto & img : images) {
            mtmd_bitmap * bmp = mtmd_bitmap_init(
                static_cast<uint32_t>(img.width),
                static_cast<uint32_t>(img.height),
                img.rgb.data()
            );
            if (bmp == nullptr) {
                for (mtmd_bitmap * prev : owned_bitmaps) mtmd_bitmap_free(prev);
                LOGE("mtmd_bitmap_init falhou para %dx%d", img.width, img.height);
                return -11;
            }
            owned_bitmaps.push_back(bmp);
            bitmap_ptrs.push_back(bmp);
        }

        mtmd_input_chunks * chunks = mtmd_input_chunks_init();
        if (chunks == nullptr) {
            for (mtmd_bitmap * bmp : owned_bitmaps) mtmd_bitmap_free(bmp);
            LOGE("mtmd_input_chunks_init retornou nulo");
            return -11;
        }

        const llama_token bos_tok = llama_vocab_bos(vocab);
        bool prompt_starts_with_bos = false;
        if (bos_tok != LLAMA_TOKEN_NULL) {
            const char * bos_text = llama_vocab_get_text(vocab, bos_tok);
            if (bos_text != nullptr && bos_text[0] != '\0' && prompt_text.rfind(bos_text, 0) == 0) {
                prompt_starts_with_bos = true;
            }
        }

        mtmd_input_text input_text{};
        input_text.text = prompt_text.c_str();
        input_text.add_special = !prompt_starts_with_bos;
        input_text.parse_special = true;

        const int32_t tok_rc = mtmd_tokenize(
            g_mtmd_ctx,
            chunks,
            &input_text,
            bitmap_ptrs.data(),
            bitmap_ptrs.size()
        );
        if (tok_rc != 0) {
            mtmd_input_chunks_free(chunks);
            for (mtmd_bitmap * bmp : owned_bitmaps) mtmd_bitmap_free(bmp);
            LOGE("mtmd_tokenize falhou (rc=%d, add_special=%d, tmpl=%s)",
                 tok_rc, input_text.add_special ? 1 : 0, template_source);
            return -11;
        }

        const int32_t total_mm_tokens = static_cast<int32_t>(mtmd_helper_get_n_tokens(chunks));
        const int32_t ctx_batch = static_cast<int32_t>(llama_n_batch(g_ctx));
        const int32_t ctx_ubatch = static_cast<int32_t>(llama_n_ubatch(g_ctx));
        LOGI("Prompt multimodal pronto: imgs=%zu, msgs=%d, template=%s (jinja=%d), chars=%zu, tokens=%d, n_ctx=%d, n_batch=%d, n_ubatch=%d",
             images.size(),
             static_cast<int>(msg_count),
             template_source,
             use_jinja ? 1 : 0,
             prompt_text.size(),
             total_mm_tokens,
             n_ctx,
             ctx_batch,
             ctx_ubatch);

        if (total_mm_tokens >= n_ctx - 32) {
            mtmd_input_chunks_free(chunks);
            for (mtmd_bitmap * bmp : owned_bitmaps) mtmd_bitmap_free(bmp);
            LOGE("Prompt multimodal (%d tokens) excede n_ctx=%d", total_mm_tokens, n_ctx);
            return -12;
        }

        llama_memory_clear(mem, true);
        g_cached_tokens.clear();
        emit_prefill_progress(env, callback, on_prefill_method, 0, total_mm_tokens);

        const auto mm_t0 = std::chrono::steady_clock::now();
        llama_pos n_past = 0;
        const int32_t mm_batch = std::clamp<int32_t>(total_mm_tokens, 256, std::max<int32_t>(512, ctx_batch));
        const int32_t eval_rc = mtmd_helper_eval_chunks(
            g_mtmd_ctx,
            g_ctx,
            chunks,
            0,
            0,
            mm_batch,
            true,
            &n_past
        );

        mtmd_input_chunks_free(chunks);
        for (mtmd_bitmap * bmp : owned_bitmaps) mtmd_bitmap_free(bmp);

        if (eval_rc != 0 || g_cancel_requested.load()) {
            llama_memory_clear(mem, true);
            g_cached_tokens.clear();
            if (g_cancel_requested.load()) {
                LOGI("Prefill multimodal cancelado pelo usuário");
                return 0;
            }
            LOGE("mtmd_helper_eval_chunks falhou (rc=%d, mm_batch=%d, n_ubatch=%d, tokens=%d)",
                 eval_rc, mm_batch, ctx_ubatch, total_mm_tokens);
            return -4;
        }

        const auto mm_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - mm_t0
        ).count();
        n_prompt_tokens = static_cast<int32_t>(n_past);
        emit_prefill_progress(env, callback, on_prefill_method, n_prompt_tokens, std::max(total_mm_tokens, n_prompt_tokens));
        LOGI("Prefill multimodal concluído em %lld ms (%d tokens, %.2f tok/s)",
             static_cast<long long>(mm_ms),
             n_prompt_tokens,
             mm_ms > 0 ? (static_cast<double>(n_prompt_tokens) * 1000.0 / static_cast<double>(mm_ms)) : 0.0);
        used_multimodal = true;
#else
        return -10;
#endif
    } else {
        n_prompt_tokens = -llama_tokenize(
            vocab,
            prompt_text.c_str(),
            static_cast<int32_t>(prompt_text.size()),
            nullptr,
            0,
            true,
            true
        );
        if (n_prompt_tokens <= 0) {
            LOGE("Falha ao calcular tokens do prompt (n_prompt_tokens=%d)", n_prompt_tokens);
            return -3;
        }

        std::vector<llama_token> prompt_tokens(static_cast<size_t>(n_prompt_tokens));
        if (llama_tokenize(
                vocab,
                prompt_text.c_str(),
                static_cast<int32_t>(prompt_text.size()),
                prompt_tokens.data(),
                n_prompt_tokens,
                true,
                true
            ) < 0) {
            LOGE("Falha na tokenização do prompt");
            return -3;
        }

        const int32_t min_gen_reserve = std::clamp<int32_t>(
            static_cast<int32_t>(max_tokens) / 4,
            128,
            std::max<int32_t>(256, n_ctx / 6)
        );
        if (n_prompt_tokens >= n_ctx - min_gen_reserve) {
            // Reserva apenas o necessário para resposta sem desperdiçar metade do contexto
            const int32_t keep = std::max<int32_t>(128, n_ctx - min_gen_reserve);
            const int32_t drop_count = std::max<int32_t>(0, n_prompt_tokens - keep);
            LOGI("Prompt excedeu n_ctx=%d (%d tokens); mantendo %d tokens recentes (removidos %d)",
                 n_ctx, n_prompt_tokens, keep, drop_count);
            prompt_tokens.erase(prompt_tokens.begin(), prompt_tokens.begin() + drop_count);
            n_prompt_tokens = static_cast<int32_t>(prompt_tokens.size());
        }

        // Reaproveita prefixo comum no KV cache (llama_memory_seq_rm) entre mensagens da conversa
        size_t n_match = 0;
        const size_t max_common = std::min(g_cached_tokens.size(), prompt_tokens.size());
        while (n_match < max_common && g_cached_tokens[n_match] == prompt_tokens[n_match]) {
            ++n_match;
        }
        if (n_match > 0 && n_match == prompt_tokens.size()) {
            // Mantém ao menos 1 token para gerar logits frescos no último passo do prefill
            --n_match;
        }

        if (n_match == 0) {
            llama_memory_clear(mem, true);
        } else {
            if (!llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(n_match), -1)) {
                LOGI("KV prefix trim indisponível em pos=%zu (modelo híbrido/recorrente); limpando cache", n_match);
                llama_memory_clear(mem, true);
                n_match = 0;
            }
        }
        g_cached_tokens.resize(n_match);

        const int32_t tokens_to_eval = n_prompt_tokens - static_cast<int32_t>(n_match);
        LOGI("Prompt pronto: msgs=%d, template=%s (jinja=%d), think_prefix=%d, chars=%zu, tokens=%d, kv_reuse=%zu, novos=%d, n_ctx=%d",
             static_cast<int>(msg_count),
             template_source,
             use_jinja ? 1 : 0,
             prompt_opens_think ? 1 : 0,
             prompt_text.size(),
             n_prompt_tokens,
             n_match,
             tokens_to_eval,
             n_ctx);

        // Prefill em blocos de 128-256 tokens para aproveitar n_ubatch=512 sem perder progresso/cancelamento
        const auto prefill_t0 = std::chrono::steady_clock::now();
        const int32_t chunk_size = (tokens_to_eval >= 512) ? 256 : 128;
        int32_t prefill_processed = 0;
        if (tokens_to_eval > 0) {
            emit_prefill_progress(env, callback, on_prefill_method, 0, tokens_to_eval);
        }
        for (int32_t offset = static_cast<int32_t>(n_match); offset < n_prompt_tokens; offset += chunk_size) {
            if (g_cancel_requested.load()) {
                LOGI("Prefill cancelado em offset=%d/%d", offset, n_prompt_tokens);
                llama_memory_clear(mem, true);
                g_cached_tokens.clear();
                return 0;
            }
            const int32_t count = std::min(chunk_size, n_prompt_tokens - offset);
            llama_batch batch = llama_batch_get_one(prompt_tokens.data() + offset, count);
            const auto chunk_t0 = std::chrono::steady_clock::now();
            const int decode_rc = llama_decode(g_ctx, batch);
            const auto chunk_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - chunk_t0
            ).count();
            if (chunk_ms > 500) {
                LOGI("Prefill chunk off=%d cnt=%d %lld ms", offset, count, static_cast<long long>(chunk_ms));
            }
            if (decode_rc != 0) {
                LOGE("Erro em llama_decode durante prefill (rc=%d, offset=%d, count=%d)", decode_rc, offset, count);
                llama_memory_clear(mem, true);
                g_cached_tokens.clear();
                return -4;
            }
            g_cached_tokens.insert(
                g_cached_tokens.end(),
                prompt_tokens.begin() + offset,
                prompt_tokens.begin() + offset + count
            );
            prefill_processed += count;
            emit_prefill_progress(env, callback, on_prefill_method, prefill_processed, tokens_to_eval);
        }
        const auto prefill_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - prefill_t0
        ).count();
        const double prefill_tps = (prefill_ms > 0)
            ? (static_cast<double>(tokens_to_eval) * 1000.0 / static_cast<double>(prefill_ms))
            : 0.0;
        LOGI("Prefill concluído em %lld ms (%d novos/%d total tokens, %.2f tok/s)",
             static_cast<long long>(prefill_ms), tokens_to_eval, n_prompt_tokens, prefill_tps);
    }

    double prefill_tps_measured = 0.0;
    const int32_t n_vocab = llama_vocab_n_tokens(vocab);
    const int32_t clamped_top_k = std::max(1, static_cast<int32_t>(top_k));
    const float clamped_top_p = std::clamp(top_p, 0.05f, 1.0f);
    if (g_cached_sampler != nullptr &&
        g_sampler_n_vocab == n_vocab &&
        g_sampler_temp == temperature &&
        g_sampler_top_p == clamped_top_p &&
        g_sampler_top_k == clamped_top_k &&
        g_sampler_repeat_penalty == repeat_penalty) {
        llama_sampler_reset(g_cached_sampler);
    } else {
        free_cached_sampler_locked();
        auto sparams = llama_sampler_chain_default_params();
        g_cached_sampler = llama_sampler_chain_init(sparams);
        llama_sampler_chain_add(
            g_cached_sampler,
            invoke_penalties_sampler(
                llama_sampler_init_penalties,
                n_vocab,
                64,
                repeat_penalty,
                0.0f,
                0.0f
            )
        );
        if (temperature <= 0.01f) {
            llama_sampler_chain_add(g_cached_sampler, llama_sampler_init_greedy());
        } else {
            llama_sampler_chain_add(g_cached_sampler, llama_sampler_init_top_k(clamped_top_k));
            llama_sampler_chain_add(g_cached_sampler, llama_sampler_init_top_p(clamped_top_p, 1));
            llama_sampler_chain_add(g_cached_sampler, llama_sampler_init_temp(temperature));
            llama_sampler_chain_add(g_cached_sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
        }
        g_sampler_n_vocab = n_vocab;
        g_sampler_temp = temperature;
        g_sampler_top_p = clamped_top_p;
        g_sampler_top_k = clamped_top_k;
        g_sampler_repeat_penalty = repeat_penalty;
    }
    llama_sampler * smpl = g_cached_sampler;

    const int32_t available_gen = std::max(32, n_ctx - n_prompt_tokens - 4);
    const int32_t requested_gen = std::max<int32_t>(32, max_tokens);
    const int32_t think_floor = prompt_opens_think ? std::min<int32_t>(available_gen, 1536) : requested_gen;
    int32_t safe_max_tokens = std::clamp(std::max(requested_gen, think_floor), 32, available_gen);
    LOGI("Budget geração: requested=%d, safe_max_tokens=%d, available_gen=%d",
         static_cast<int>(max_tokens), safe_max_tokens, available_gen);

    int32_t generated_count = 0;
    int32_t emitted_callbacks = 0;
    bool emitted_think_header = false;
    bool saw_open_think = prompt_opens_think;
    bool saw_close_think = false;
    std::string tag_scan_tail;
    tag_scan_tail.reserve(128);
    std::string pending_utf8;
    pending_utf8.reserve(256);
    std::vector<char> piece_buf(256);
    const auto gen_t0 = std::chrono::steady_clock::now();
    auto last_emit_at = gen_t0;

    for (int32_t step = 0; step < safe_max_tokens; ++step) {
        if (g_cancel_requested.load()) {
            LOGI("Geração cancelada no passo %d", step);
            break;
        }

        llama_token new_token = llama_sampler_sample(smpl, g_ctx, -1);
        const bool is_eog = llama_vocab_is_eog(vocab, new_token);

        if (step < 3) {
            LOGI("Amostra step=%d token=%d is_eog=%d", step, static_cast<int>(new_token), is_eog ? 1 : 0);
        }

        if (is_eog) {
            LOGI("Token EOG (%d) atingido no passo %d", static_cast<int>(new_token), step);
            break;
        }

        if (prompt_opens_think && !emitted_think_header) {
            emitted_think_header = true;
            if (emit_bytes_span_to_callback(env, callback, on_token_method, prompt_open_think_tag.data(), prompt_open_think_tag.size())) {
                ++emitted_callbacks;
            }
        }

        // special=true garante emissão literal de </think>, <think>, <|channel>, <channel|> (EOG já foi filtrado acima)
        int32_t n_piece = llama_token_to_piece(
            vocab,
            new_token,
            piece_buf.data(),
            static_cast<int32_t>(piece_buf.size()),
            0,
            true
        );
        if (n_piece < 0) {
            piece_buf.resize(static_cast<size_t>(-n_piece));
            n_piece = llama_token_to_piece(
                vocab,
                new_token,
                piece_buf.data(),
                static_cast<int32_t>(piece_buf.size()),
                0,
                true
            );
        }

        if (n_piece > 0) {
            const std::string_view piece_sv(piece_buf.data(), static_cast<size_t>(n_piece));
            if (piece_sv == "<turn|>" || piece_sv == "<end_of_turn>" ||
                piece_sv == "<|im_end|>" || piece_sv == "<|eot_id|>") {
                LOGI("Token de fim de turno (%.*s) atingido no passo %d", static_cast<int>(piece_sv.size()), piece_sv.data(), step);
                break;
            }
            tag_scan_tail.append(piece_buf.data(), static_cast<size_t>(n_piece));
            if (tag_scan_tail.size() > 64) {
                tag_scan_tail.erase(0, tag_scan_tail.size() - 64);
            }
            if (!saw_open_think && contains_open_thinking_tag(tag_scan_tail)) {
                saw_open_think = true;
                const int32_t extended = std::min<int32_t>(available_gen, std::max<int32_t>(requested_gen, 1536));
                if (extended > safe_max_tokens) {
                    safe_max_tokens = extended;
                    LOGI("Thinking/channel detectado no stream; budget ajustado para %d tokens (available=%d)",
                         safe_max_tokens, available_gen);
                }
            }
            if (saw_open_think && !saw_close_think && contains_close_thinking_tag(tag_scan_tail)) {
                saw_close_think = true;
                const int32_t post_think_floor = std::min<int32_t>(
                    available_gen,
                    step + std::clamp(requested_gen, int32_t{256}, int32_t{512})
                );
                if (post_think_floor > safe_max_tokens) {
                    safe_max_tokens = post_think_floor;
                }
                LOGI("Fechamento de thinking/channel detectado no passo %d; reserva para resposta=%d tokens",
                     step, safe_max_tokens - step);
            }

            pending_utf8.append(piece_buf.data(), static_cast<size_t>(n_piece));
            const auto now_tick = std::chrono::steady_clock::now();
            const auto since_last_emit_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                now_tick - last_emit_at
            ).count();
            const bool holds_incomplete_channel_prefix =
                (pending_utf8 == "<|channel>" || pending_utf8 == "<|channel|>");
            const bool should_flush_jni = !holds_incomplete_channel_prefix && (
                (emitted_callbacks == 0) ||
                (pending_utf8.size() >= 32) ||
                (since_last_emit_ms >= 60)
            );
            if (should_flush_jni) {
                const size_t valid_len = valid_utf8_prefix_len(pending_utf8);
                if (valid_len > 0) {
                    if (!emit_bytes_span_to_callback(env, callback, on_token_method, pending_utf8.data(), valid_len)) {
                        break;
                    }
                    ++emitted_callbacks;
                    pending_utf8.erase(0, valid_len);
                    last_emit_at = now_tick;
                }
            }
        }

        ++generated_count;

        llama_batch next_batch = llama_batch_get_one(&new_token, 1);
        const int step_rc = llama_decode(g_ctx, next_batch);
        if (step_rc != 0) {
            LOGE("Erro em llama_decode durante geração (rc=%d, step=%d)", step_rc, step);
            llama_memory_clear(mem, true);
            g_cached_tokens.clear();
            break;
        }
        if (!used_multimodal) {
            g_cached_tokens.push_back(new_token);
        }
    }

    if (!pending_utf8.empty()) {
        if (emit_bytes_span_to_callback(env, callback, on_token_method, pending_utf8.data(), pending_utf8.size())) {
            ++emitted_callbacks;
        }
    }

    const auto gen_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - gen_t0
    ).count();
    const double decode_tps = (gen_ms > 0)
        ? (static_cast<double>(generated_count) * 1000.0 / static_cast<double>(gen_ms))
        : 0.0;
    LOGI("Geração finalizada: tokens=%d, callbacks=%d, tempo=%lld ms (tg=%.2f tok/s) | threads=%d affinity=%d n_ctx=%d kv=%s/%s fa=%s extra_bufts=%d",
         generated_count,
         emitted_callbacks,
         static_cast<long long>(gen_ms),
         decode_tps,
         active_threads,
         affinity_guard.is_active() ? 1 : 0,
         n_ctx,
         g_loaded_kv_type_k.c_str(),
         g_loaded_kv_type_v.c_str(),
         g_loaded_fa_mode.c_str(),
         g_active_extra_bufts ? 1 : 0);

    (void) prefill_tps_measured;
    return generated_count;
}

} // extern "C"
