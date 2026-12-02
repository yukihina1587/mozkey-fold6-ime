#include <jni.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <vector>
#include "llama.h"
#include "fold_zenz.h"

namespace {
using Clock = std::chrono::steady_clock;
std::mutex model_mutex;
std::atomic_bool ready = false;
std::atomic<jlong> completions{0};
std::atomic<jint> last_budget_ms{0};
std::unique_ptr<llama_model, decltype(&llama_model_free)> model(nullptr, llama_model_free);
std::unique_ptr<llama_context, decltype(&llama_free)> context(nullptr, llama_free);

struct Budget {
  Clock::time_point until;
  bool (*cancelled)(void*);
  void* owner;
};
bool expired(void* user) {
  auto* budget = static_cast<Budget*>(user);
  return Clock::now() >= budget->until || budget->cancelled(budget->owner);
}
struct ClearCallback {
  ~ClearCallback() { llama_set_abort_callback(context.get(), nullptr, nullptr); }
};

bool endMarker(const std::string& text, size_t* boundary) {
  for (size_t i = 0; i < text.size(); ++i) {
    const auto ch = static_cast<unsigned char>(text[i]);
    // Zenz reserves U+EE00..U+EE0F to delimit prompt sections.
    if (ch < 32 || (ch == 0xee && i+2 < text.size() &&
                    static_cast<unsigned char>(text[i+1]) == 0xb8 &&
                    (static_cast<unsigned char>(text[i+2]) & 0xf0) == 0x80)) {
      *boundary = i;
      return true;
    }
  }
  return false;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_jp_mozkey_fold6_Zenz_load(JNIEnv* env, jclass, jstring path) {
  std::lock_guard<std::mutex> lock(model_mutex);
  if (!path) {
    ready.store(false);
    context.reset();
    model.reset();
    return false;
  }
  if (ready.load()) return true;
  static std::once_flag init;
  std::call_once(init, [] { llama_backend_init(); });
  const char* bytes = env->GetStringUTFChars(path, nullptr);
  if (!bytes) return false;
  llama_model_params mp = llama_model_default_params();
  mp.n_gpu_layers = 0;
  model.reset(llama_model_load_from_file(bytes, mp));
  env->ReleaseStringUTFChars(path, bytes);
  if (!model) return false;
  auto cp = llama_context_default_params();
  cp.n_ctx = std::min(512, llama_model_n_ctx_train(model.get()));
  cp.n_batch = cp.n_ctx;
  cp.n_threads = cp.n_threads_batch = 3;
  context.reset(llama_init_from_model(model.get(), cp));
  ready.store(bool(context));
  if (!context) model.reset();
  return ready.load();
}

extern "C" JNIEXPORT jlong JNICALL
Java_jp_mozkey_fold6_Zenz_completions(JNIEnv*, jclass) { return completions.load(); }

extern "C" JNIEXPORT jint JNICALL
Java_jp_mozkey_fold6_Zenz_lastBudgetMs(JNIEnv*, jclass) { return last_budget_ms.load(); }

extern "C" bool fold_model_ready() { return ready.load(); }

extern "C" int fold_complete(const char* prompt, int timeout_ms, int max_chars,
                             bool (*cancelled)(void*), void* owner,
                             char* result, int capacity) {
  last_budget_ms.store(timeout_ms);
  Budget budget{Clock::now() + std::chrono::milliseconds(timeout_ms), cancelled, owner};
  std::lock_guard<std::mutex> lock(model_mutex);
  if (!context || !prompt || !result || max_chars < 1 || capacity < 2) return 0;
  if (expired(&budget)) return -1;
  const llama_vocab* vocab = llama_model_get_vocab(model.get());
  std::vector<llama_token> tokens(llama_n_ctx(context.get()));
  int count = llama_tokenize(vocab, prompt, std::strlen(prompt), tokens.data(), tokens.size(), false, false);
  if (count <= 0 || count >= static_cast<int>(tokens.size())) return 0;
  llama_memory_clear(llama_get_memory(context.get()), true);
  llama_set_abort_callback(context.get(), expired, &budget);
  ClearCallback clear;
  std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(llama_sampler_init_greedy(), llama_sampler_free);
  if (!sampler) return 0;
  llama_batch batch = llama_batch_get_one(tokens.data(), count);
  llama_token next;
  std::string answer;
  const int steps = std::min(static_cast<int>(tokens.size()) - count, max_chars * 4 + 1);
  for (int i = 0; i < steps; ++i) {
    if (expired(&budget)) return -1;
    if (llama_decode(context.get(), batch) != 0) return expired(&budget) ? -1 : 0;
    next = llama_sampler_sample(sampler.get(), context.get(), -1);
    if (llama_vocab_is_eog(vocab, next)) break;
    char piece[256];
    const int bytes = llama_token_to_piece(vocab, next, piece, sizeof(piece), 0, false);
    if (bytes <= 0) return 0;
    answer.append(piece, bytes);
    size_t boundary;
    if (endMarker(answer, &boundary)) { answer.resize(boundary); break; }
    if (answer.size() >= static_cast<size_t>(capacity)) return 0;
    const auto chars = std::count_if(answer.begin(), answer.end(),
        [](unsigned char c) { return (c & 0xc0) != 0x80; });
    if (chars > max_chars) return 0;
    batch = llama_batch_get_one(&next, 1);
  }
  if (answer.empty() || answer.size() >= static_cast<size_t>(capacity)) return 0;
  std::memcpy(result, answer.data(), answer.size());
  ++completions;
  return static_cast<int>(answer.size());
}
