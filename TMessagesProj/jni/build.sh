#!/usr/bin/env bash
# [TF] Builds every native dependency of libtmessages from source with upstream's prebuild scripts (CI removes
# the prebuilt archives upstream ships), with LibreSSL in place of BoringSSL and openh264 built by CMake
# (voip/CMakeLists.txt). Run by the runJniBuildScript Gradle task before the CMake build.
#
# Needs: the Android NDK (NDK_VERSION), CMake and Ninja, nasm, meson, pkg-config, gperf, and rustup with the
# Android targets of the toolchains pinned by jni/rust-bundle and jni/twidget/nova.
#
# Archives that already exist are kept; FORCE_NATIVE_REBUILD=1 rebuilds everything.

set -Eeuo pipefail

APP_DIRECTORY="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
export NDK_VERSION="${NDK_VERSION:-27.3.13750724}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_SDK_ROOT/ndk/$NDK_VERSION}"
export ABIS="${ABIS:-arm64-v8a armeabi-v7a}"
export BORINGSSL_SOURCE_DIR="$APP_DIRECTORY/libressl"

cd "$APP_DIRECTORY"

# Patches to submodules, applied once:
# - tdlib links with --icf=safe, which GNU linkers do not have (the gcc CI build)
# - WebRTC calls an OpenSSL function LibreSSL lacks
apply_patch() {
    local dir="$1" patch_file="$2"
    if ! patch --dry-run --reverse --force -s -d "$dir" -p1 < "$patch_file" >/dev/null 2>&1; then
        patch --forward -d "$dir" -p1 < "$patch_file"
    fi
}
apply_patch td patches/tdlib/icf.patch
for p in patches/webrtc/*.patch; do
    apply_patch voip/webrtc "$p"
done

# script, then the archives it produces (all must exist for the step to be skipped)
steps=(
    "build_libressl.sh libssl.a libcrypto.a"
    "build_opus.sh libopus.a"
    "build_libvpx.sh libvpx.a"
    "build_dav1d.sh libdav1d.a"
    "build_ffmpeg.sh libavcodec.a libavformat.a libavutil.a libswresample.a libswscale.a"
    "build_tdlib.sh libtde2e.a libtdutils.a"
    "build_sqlite.sh libsqlite.a"
    "build_rust_bundle.sh libtgrust.a"
    "build_nova.sh libnova_embed_ffi.a"
)

for step in "${steps[@]}"; do
    read -r script archives <<< "$step"
    missing=0
    for abi in $ABIS; do
        for archive in $archives; do
            [[ -f "prebuild/lib/$abi/$archive" ]] || missing=1
        done
    done
    if [[ "$missing" == 0 && "${FORCE_NATIVE_REBUILD:-0}" != 1 ]]; then
        echo "==> $script: up to date"
        continue
    fi
    echo "==> $script"
    "prebuild/$script"
done
