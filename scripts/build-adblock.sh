#!/usr/bin/env bash
# Build from the pinned crates with rustup targets aarch64-linux-android and armv7-linux-androideabi.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root/native/adblock"
export CARGO_TARGET_DIR="$root/native/adblock/build"
bin="${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$bin/aarch64-linux-android24-clang"
export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER="$bin/armv7a-linux-androideabi24-clang"
export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
build() {
    cargo build --locked --release --target "$1" --jobs 1
    local dest="$root/app/src/main/jniLibs/$2"
    mkdir -p "$dest"
    cp "$CARGO_TARGET_DIR/$1/release/libshs_adblock.so" "$dest/"
}
build aarch64-linux-android arm64-v8a
build armv7-linux-androideabi armeabi-v7a
python3 "$root/scripts/adblock-notices.py"
