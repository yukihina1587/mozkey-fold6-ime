#pragma once

#include <dlfcn.h>
#include <array>
#include "session/fold_zenz.h"
#include "session/zenz_live_corrector.h"

namespace mozc::session {

class FoldClient final : public ZenzClient {
 public:
  FoldClient() {
    // Keep the library open for the process lifetime. Android owns the JNI
    // handle as well; sessions may still have callbacks while a view closes.
    static void* library = dlopen("libfoldzenz.so", RTLD_NOW | RTLD_LOCAL);
    if (library) {
      ready_ = reinterpret_cast<decltype(ready_)>(dlsym(library, "fold_model_ready"));
      run_ = reinterpret_cast<decltype(run_)>(dlsym(library, "fold_complete"));
    }
  }
  bool IsAvailable() const override { return ready_ && run_ && ready_(); }
  ZenzLiveResponse Convert(const ZenzLiveRequest& request) override {
    ZenzLiveResponse answer;
    answer.generation = request.generation;
    answer.key = request.key;
    if (!IsAvailable()) return answer;
    std::array<char, 2048> result{};
    const int status = run_(request.prompt.c_str(), request.timeout_msec,
                            request.max_output_chars, ShouldStop, this,
                            result.data(), result.size());
    answer.timeout = status == -1;
    if (status > 0) {
      answer.value.assign(result.data(), status);
      answer.ok = true;
    }
    return answer;
  }
 private:
  static bool ShouldStop(void* owner) {
    const auto& client = *static_cast<FoldClient*>(owner);
    return client.IsStopRequested() || client.IsCancelRequested();
  }
  decltype(&fold_model_ready) ready_ = nullptr;
  decltype(&fold_complete) run_ = nullptr;
};

}  // namespace mozc::session
