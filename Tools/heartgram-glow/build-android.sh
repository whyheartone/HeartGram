#!/usr/bin/env bash
# Build libhg_glow.so separately from Gradle; no Cargo crates, no global install.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to NDK 27.2.12479018}"
rust_version=$(cat rust-version.txt)
if ! rustc --version | grep -q "^rustc ${rust_version//./\.} "; then
  echo "Use pinned Rust $rust_version" >&2
  exit 1
fi
abi="${1:-arm64-v8a}"
case "$abi" in
  arm64-v8a) rust=aarch64-linux-android; clang=$rust ;;
  armeabi-v7a) rust=armv7-linux-androideabi; clang=armv7a-linux-androideabi ;;
  x86) rust=i686-linux-android; clang=$rust ;;
  x86_64) rust=x86_64-linux-android; clang=$rust ;;
  *) echo "Unsupported ABI: $abi" >&2; exit 1 ;;
esac
out=$(realpath -m "${2:-./out/jniLibs}")
host=$(uname -s)
case "$host" in
  Linux) host=linux-x86_64 ;;
  Darwin) host=darwin-x86_64 ;;
  *) echo "Use Linux or macOS with the corresponding NDK" >&2; exit 1 ;;
esac
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin"
mkdir -p "$out/$abi"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
rustc --edition 2021 --crate-type staticlib -C opt-level=3 -C codegen-units=1 -C lto=fat -C panic=abort \
  -C relocation-model=pic --target "$rust" kernel.rs -o "$tmp/glow.a"
echo '{global: Java_app_heartgram_animations_GlowNative_tryBlur; local: *;};' > "$tmp/exports.map"
"$bin/${clang}24-clang" -shared -std=c11 -Wall -Wextra -Werror -fPIC -O3 -fvisibility=hidden bridge.c "$tmp/glow.a" \
  -Wl,--version-script="$tmp/exports.map",--gc-sections,--no-undefined,-soname,libhg_glow.so,-z,max-page-size=16384,-z,common-page-size=16384 -o "$tmp/libhg_glow.so"
"$bin/llvm-strip" --strip-unneeded "$tmp/libhg_glow.so"
"$bin/llvm-nm" -D --defined-only "$tmp/libhg_glow.so" | grep ' Java_app_heartgram_animations_GlowNative_tryBlur$'
"$bin/llvm-readelf" -Wl "$tmp/libhg_glow.so" | awk '/ LOAD /{print; if ($NF!="0x4000") exit 1;n++}END{if (!n) exit 1}'
cp "$tmp/libhg_glow.so" "$out/$abi/libhg_glow.so"
