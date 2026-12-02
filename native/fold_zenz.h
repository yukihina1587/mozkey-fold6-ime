#pragma once

// The shared objects are built by different NDK toolchains. Exchange plain C
// values only; each library keeps ownership of its buffers and C++ objects.
extern "C" bool fold_model_ready();
extern "C" int fold_complete(const char* prompt, int timeout_ms, int max_chars,
                             bool (*cancelled)(void*), void* owner,
                             char* result, int capacity);
