#!/usr/bin/env bash
# Builds the translation engines into app/src/main/jniLibs. Sources are pinned to exact commits.
# Needs ANDROID_HOME with an NDK, plus cmake and ninja (the Android SDK's cmake package has both).
set -euo pipefail
cd "$(dirname "$0")/.."
root=$PWD
third=$root/build/native/src
out=$root/app/src/main/jniLibs/arm64-v8a
ndk=${ANDROID_NDK_HOME:-$(ls -d "$ANDROID_HOME"/ndk/* | sort -V | tail -1)}
sdk_cmake=$(ls -d "$ANDROID_HOME"/cmake/*/bin 2>/dev/null | sort -V | tail -1 || true)
[ -n "$sdk_cmake" ] && PATH="$sdk_cmake:$PATH"

fetch() { # name url commit
  [ "$(git -C "$third/$1" rev-parse HEAD 2>/dev/null)" = "$3" ] && return
  rm -rf "${third:?}/$1"; git init -q "$third/$1"
  git -C "$third/$1" fetch -q --depth 1 "$2" "$3"
  git -C "$third/$1" checkout -q FETCH_HEAD
  git -C "$third/$1" submodule update -q --init --recursive --depth 1
}
mkdir -p "$third" "$out"
fetch ct2 https://github.com/OpenNMT/CTranslate2 9682411cc1fe1251617838ea02e70fa91112159b &
fetch spm https://github.com/google/sentencepiece 31646a467d2051eb904e0b45de3a73e91fe1c1e3 &
fetch vox https://github.com/VoxNexusAI/voxnexus-mt.cpp 356d5e133bf24fa831c792bbe7996dfb415f37af &
wait
# Android has no pthread_setaffinity_np before API 36; this is the same call by thread id.
perl -pi -e 's/pthread_setaffinity_np\(thread\.native_handle\(\),/sched_setaffinity(pthread_gettid_np(thread.native_handle()),/' "$third/ct2/src/thread_pool.cc"

build() { # name target
  cmake -S "native/$1" -B "build/native/$1" -G Ninja -DTHIRD_PARTY="$third" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_CXX_FLAGS="-march=armv8.2-a+dotprod+fp16" -DCMAKE_C_FLAGS="-march=armv8.2-a+dotprod+fp16" \
    -DCMAKE_POLICY_VERSION_MINIMUM=3.5 >"build/native/$1.log" 2>&1 &&
  cmake --build "build/native/$1" --target "$2" >>"build/native/$1.log" 2>&1 ||
    { grep -E 'error|Error' "build/native/$1.log" | head -20; exit 1; }
  "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-strip -o "$out/lib$2.so" "build/native/$1/lib$2.so"
}
build ct2 dubtxt_ct2
build llm dubtxt_llm
ls -lh "$out"
