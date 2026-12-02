#!/usr/bin/env bash
# Build on Linux. All native code, the data and the protocol are built from source.
set -euo pipefail
repo=$(cd "$(dirname "$0")/.." && pwd)
work=${MOZKEY_BUILD_DIR:-"${XDG_CACHE_HOME:-$HOME/.cache}/mozkey-fold6-ime"}
sdk=${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK path}
bazel=${BAZEL:-bazelisk}
jobs=${NATIVE_JOBS:-4}
upstream="$work/mozkey"
llama="$work/llama.cpp"
out="$repo/build"
ndk="$sdk/ndk/28.2.13676358"
cmake="$sdk/cmake/3.22.1/bin/cmake"
# Bazel builds only JNI with the upstream NDK. Its Android SDK rule cannot
# enumerate API 37.0 directories; SDK tools below use the captured path.
unset ANDROID_HOME ANDROID_SDK_ROOT
mkdir -p "$work" "$out/upstreamJava" "$out/upstreamAssets/mozc" "$out/upstreamAssets/zenz"

checkout() {
  local dir=$1 origin=$2 revision=$3
  if [[ ! -d "$dir/.git" ]]; then
    git init -q "$dir"
    git -C "$dir" fetch --depth=1 "$origin" "$revision"
    git -C "$dir" checkout --detach -q FETCH_HEAD
  fi
  [[ "$(git -C "$dir" rev-parse HEAD)" == "$revision" ]] ||
    { echo "Unexpected revision in $dir" >&2; return 1; }
}
apply_once() {
  local dir=$1 patch=$2
  if git -C "$dir" apply --check "$patch" 2>/dev/null; then
    git -C "$dir" apply "$patch"
  else
    git -C "$dir" apply --reverse --check "$patch"
  fi
}
checkout "$upstream" https://github.com/koyasi777/mozkey.git 0ebb488c651c1786de6577dc4363356f10e2dccc
checkout "$llama" https://github.com/ggml-org/llama.cpp.git 620d2225cc436ab0b001e3200e590e3b286ef9ab
apply_once "$upstream" "$repo/native/mozkey-android.patch"
apply_once "$upstream" "$repo/native/mozkey-android-timeout.patch"
install -m 644 "$repo/native/fold_client.h" "$repo/native/fold_zenz.h" "$upstream/src/session/"
tokenizer="$upstream/src/mac/installer/zenz_runtime/patches/llama-vocab-gpt2-small-japanese-char.patch"
model="$upstream/src/win32/installer/zenz_runtime/models/zenz-v3.2-small-Q5_K_M.gguf"
printf '%s  %s\n' 6db5c11b2da8415d6b37200ec6aa4f3fdcdde8eFB1e7a71375fe331a7b0e829a "$tokenizer" \
  29c223d4c23327b80fd13ebb5ab2555057a46317997d5da391584ffbef0db673 "$model" | sha256sum -c
apply_once "$llama" "$tokenizer"
install -m 644 "$model" "$out/upstreamAssets/zenz/"

cd "$upstream/src"
if ! grep -q '^Pkg.Revision = 29.0.14206865$' third_party/ndk/android-ndk-r29/source.properties 2>/dev/null; then
  python3 build_tools/update_deps.py
fi
android=(--config=oss_android --config=release_build)
host=(--config=oss_linux --config=release_build)
targets=(//android/jni:mozc.arm64 //android/jni:mozc.x86_64)
"$bazel" build "${android[@]}" --jobs="$jobs" "${targets[@]}"
abis=(arm64-v8a x86_64)
for i in 0 1; do
  output=$("$bazel" cquery "${android[@]}" --output=files "${targets[i]}")
  mkdir -p "$out/upstreamJni/${abis[i]}"
  install -m 644 "$output" "$out/upstreamJni/${abis[i]}/libmozc.so"
done

# The old aggregate dictionary consists of mixed-source generated data. Assert
# the configured dependency graph before copying any dictionary into the app.
dependencies=$("$bazel" cquery "${host[@]}" --output=label 'deps(//data_manager/oss:mozc.data)')
if [[ "$dependencies" == *'//data/dictionary_koyasi:'* ]] ||
   [[ "$dependencies" != *'//dictionary:zip_code_data'* ]] ||
   [[ "$dependencies" != *'//data/dictionary_oss:dictionary00.txt'* ]]; then
  echo "Unexpected dictionary inputs" >&2
  exit 1
fi
"$bazel" build "${host[@]}" --jobs="$jobs" //data_manager/oss:mozc.data
install -m 644 bazel-bin/data_manager/oss/mozc.data "$out/upstreamAssets/mozc/mozc.data"

protoc=${PROTOC:-"$work/protoc/bin/protoc"}
if [[ ! -x "$protoc" && -z "${PROTOC:-}" ]]; then
  python3 -m venv "$work/protoc"
  "$work/protoc/bin/python" -m pip install protobuf-protoc-bin==34.1
fi
[[ "$("$protoc" --version)" == 'libprotoc 34.1' ]]
"$protoc" -I . --java_out="lite:$out/upstreamJava" \
  protocol/{commands,config,candidate_window,engine_builder,user_dictionary_storage}.proto

for abi in "${abis[@]}"; do
  "$cmake" -G Ninja -S "$repo/native" -B "$work/zenz-$abi" \
    "-DCMAKE_MAKE_PROGRAM=$sdk/cmake/3.22.1/bin/ninja" "-DLLAMA_DIR=$llama" \
    "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" \
    "-DANDROID_ABI=$abi" -DANDROID_PLATFORM=android-30 -DANDROID_STL=c++_static \
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DCMAKE_BUILD_TYPE=Release
  "$cmake" --build "$work/zenz-$abi" --target foldzenz -j"$jobs"
  install -m 644 "$work/zenz-$abi/libfoldzenz.so" "$out/upstreamJni/$abi/"
  "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded \
    "$out/upstreamJni/$abi/libfoldzenz.so" "$out/upstreamJni/$abi/libmozc.so"
done
