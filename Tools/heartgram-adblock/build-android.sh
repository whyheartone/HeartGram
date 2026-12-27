#!/usr/bin/env bash
# Build the engine from pinned sources. Keep the toolchain local to this command.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME}"
version=$(tr -d '\r\n' < rust-version.txt)
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
out="${2:-$PWD/out/jniLibs}"
case "$(uname -s)" in
  Linux) host=linux-x86_64 ;;
  Darwin) host=darwin-x86_64 ;;
  *) echo "Use a Linux or macOS NDK host" >&2; exit 1 ;;
esac
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin"
case "$1" in
  universal) abis=(arm64-v8a armeabi-v7a x86_64 x86) ;;
  arm64-v8a|armeabi-v7a|x86|x86_64) abis=("$1") ;;
  *) echo "Unsupported Android target" >&2; exit 1 ;;
esac
rustup toolchain install "$version" --profile minimal
export RUSTUP_TOOLCHAIN="$version"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$PWD/target}"
cargo test --locked
cargo build --locked
src=../../TMessagesProj/src/main/java/com/exteragram/messenger/adblock
javac -encoding UTF-8 -d "$CARGO_TARGET_DIR/smoke" "$src"/data/{BlockResult,UrlCosmeticResources}.java \
  "$src/interop/BraveEngine.java" tests/EngineSmoke.java
java -Djava.library.path="$CARGO_TARGET_DIR/debug" -cp "$CARGO_TARGET_DIR/smoke" \
  com.exteragram.messenger.adblock.interop.EngineSmoke
for abi in "${abis[@]}"; do
  case "$abi" in
    arm64-v8a) rust=aarch64-linux-android; clang=$rust ;;
    armeabi-v7a) rust=armv7-linux-androideabi; clang=armv7a-linux-androideabi ;;
    x86) rust=i686-linux-android; clang=$rust ;;
    x86_64) rust=x86_64-linux-android; clang=$rust ;;
  esac
  rustup target add "$rust"
  RUSTFLAGS="-C linker=$bin/${clang}23-clang -C link-arg=-Wl,-z,max-page-size=16384" \
    cargo build --locked --target "$rust" --release
  lib="$CARGO_TARGET_DIR/$rust/release/libhg_adblock.so"
  "$bin/llvm-readelf" -lW "$lib" | awk '$1=="LOAD"{if ($NF!="0x4000") exit 1; n++} END{if (!n) exit 1}'
  mkdir -p "$out/$abi"
  cp "$lib" "$out/$abi/"
done
