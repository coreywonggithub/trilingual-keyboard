#!/usr/bin/env bash
set -euo pipefail

repo_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
android_sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
ndk_version="29.0.14206865"
ndk_dir="$android_sdk/ndk/$ndk_version"
cmake_bin="$android_sdk/cmake/4.1.2/bin/cmake"
ninja_bin="$android_sdk/cmake/4.1.2/bin/ninja"
cache_dir="$repo_dir/build/rime-native/source"
build_root="$repo_dir/build/rime-native/abi"
rime_dir="$cache_dir/librime"
boost_dir="$cache_dir/boost"
rime_tag="1.16.1"
boost_version="1.89.0"
boost_archive="$cache_dir/boost-${boost_version}.tar.xz"
boost_sha256="67acec02d0d118b5de9eb441f5fb707b3a1cdd884be00ca24b9a73c995511f74"
host_python="$(command -v python3)"
# Error messages in the library name their source file. Keep the folders of the build computer out of them.
path_flags="-ffile-prefix-map=$repo_dir/=./"

if [[ ! -x "$cmake_bin" || ! -x "$ninja_bin" || ! -d "$ndk_dir" ]]; then
  echo "Install Android NDK $ndk_version and CMake 4.1.2 in $android_sdk first." >&2
  exit 1
fi

mkdir -p "$cache_dir" "$build_root"
if [[ ! -d "$rime_dir/.git" ]]; then
  git clone --depth 1 --branch "$rime_tag" --recurse-submodules --shallow-submodules \
    https://github.com/rime/librime.git "$rime_dir"
fi
if [[ ! -d "$boost_dir" ]]; then
  if [[ ! -f "$boost_archive" ]]; then
    curl --fail --location \
      "https://github.com/boostorg/boost/releases/download/boost-${boost_version}/boost-${boost_version}-cmake.tar.xz" \
      --output "$boost_archive"
  fi
  actual_sha256="$(shasum -a 256 "$boost_archive" | awk '{print $1}')"
  if [[ "$actual_sha256" != "$boost_sha256" ]]; then
    echo "Boost archive checksum mismatch." >&2
    exit 1
  fi
  tar -xf "$boost_archive" -C "$cache_dir"
  mv "$cache_dir/boost-${boost_version}" "$boost_dir"
fi

build_dependency() {
  local source_dir="$1"
  local output_dir="$2"
  shift 2
  "$cmake_bin" -S "$source_dir" -B "$output_dir" -G Ninja \
    -DCMAKE_MAKE_PROGRAM="$ninja_bin" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk_dir/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$task_abi" \
    -DANDROID_PLATFORM="android-$task_api" \
    -DANDROID_STL=c++_static \
    -DCMAKE_C_FLAGS="$path_flags" -DCMAKE_CXX_FLAGS="$path_flags" \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
    -DCMAKE_INSTALL_PREFIX="$task_prefix" \
    "$@"
  "$cmake_bin" --build "$output_dir" --target install --parallel 6
}

for target in "arm64-v8a:23" "armeabi-v7a:23"; do
  task_abi="${target%%:*}"
  task_api="${target##*:}"
  task_dir="$build_root/$task_abi"
  task_prefix="$task_dir/prefix"
  mkdir -p "$task_dir" "$task_prefix"

  build_dependency "$rime_dir/deps/yaml-cpp" "$task_dir/yaml-cpp" \
    -DYAML_CPP_BUILD_TESTS=OFF -DYAML_CPP_BUILD_TOOLS=OFF -DYAML_CPP_INSTALL=ON \
    -DBUILD_SHARED_LIBS=OFF
  build_dependency "$rime_dir/deps/leveldb" "$task_dir/leveldb" \
    -DLEVELDB_BUILD_TESTS=OFF -DLEVELDB_BUILD_BENCHMARKS=OFF -DLEVELDB_INSTALL=ON \
    -DBUILD_SHARED_LIBS=OFF
  build_dependency "$rime_dir/deps/marisa-trie" "$task_dir/marisa" \
    -DBUILD_SHARED_LIBS=OFF
  "$cmake_bin" -S "$rime_dir/deps/opencc" -B "$task_dir/opencc" -G Ninja \
    -DCMAKE_MAKE_PROGRAM="$ninja_bin" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk_dir/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$task_abi" \
    -DANDROID_PLATFORM="android-$task_api" \
    -DANDROID_STL=c++_static \
    -DCMAKE_C_FLAGS="$path_flags" -DCMAKE_CXX_FLAGS="$path_flags" \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
    -DCMAKE_INSTALL_PREFIX="$task_prefix" \
    -DBUILD_SHARED_LIBS=OFF -DENABLE_GTEST=OFF -DENABLE_BENCHMARK=OFF \
    -DENABLE_DARTS=OFF -DBUILD_PYTHON=OFF -DUSE_SYSTEM_MARISA=OFF \
    -DSHARE_INSTALL_PREFIX=/share \
    -DPYTHON_EXECUTABLE="$host_python" \
    -DCMAKE_PREFIX_PATH="$task_prefix"
  # OpenCC's install target builds dictionary tools for the target ABI and then tries to execute them
  # on the macOS build host. The keyboard only links libopencc; runtime conversion data is not used.
  "$cmake_bin" --build "$task_dir/opencc" --target libopencc --parallel 6
  mkdir -p "$task_prefix/include/opencc" "$task_prefix/lib"
  cp "$task_dir/opencc/src/libopencc.a" "$task_prefix/lib/libopencc.a"
  cp "$rime_dir"/deps/opencc/src/*.hpp "$task_prefix/include/opencc/"
  cp "$rime_dir/deps/opencc/src/opencc.h" "$task_prefix/include/opencc/opencc.h"
  cp "$task_dir/opencc/src/opencc_config.h" "$task_prefix/include/opencc/opencc_config.h"
  cp "$task_dir/opencc/src/Opencc_Export.h" "$task_prefix/include/opencc/Opencc_Export.h"

  "$cmake_bin" --fresh -S "$repo_dir/native/rime" -B "$task_dir/final" -G Ninja \
    -DCMAKE_MAKE_PROGRAM="$ninja_bin" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk_dir/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$task_abi" \
    -DANDROID_PLATFORM="android-$task_api" \
    -DANDROID_STL=c++_static \
    -DCMAKE_C_FLAGS="$path_flags" -DCMAKE_CXX_FLAGS="$path_flags" \
    -DCMAKE_BUILD_TYPE=Release \
    -DRIME_SOURCE="$rime_dir" \
    -DRIME_PREFIX="$task_prefix" \
    -DBOOST_SOURCE="$boost_dir"
  "$cmake_bin" --build "$task_dir/final" --target trilingual_rime --parallel 6

  output_dir="$repo_dir/app/src/main/jniLibs/$task_abi"
  mkdir -p "$output_dir"
  cp "$task_dir/final/libtrilingual_rime.so" "$output_dir/libtrilingual_rime.so"
  "$ndk_dir/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-strip" \
    "$output_dir/libtrilingual_rime.so" 2>/dev/null || \
    "$ndk_dir/toolchains/llvm/prebuilt/darwin-arm64/bin/llvm-strip" "$output_dir/libtrilingual_rime.so"
  shasum -a 256 "$output_dir/libtrilingual_rime.so"
done
