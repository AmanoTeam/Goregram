#!/usr/bin/env bash
# [TF] LibreSSL in place of BoringSSL: libssl.a and libcrypto.a for every ABI into lib/<abi>/, from the
# jni/libressl submodule (libressl/portable). The headers stay in the checkout (jni/libressl/include), where
# CMake and build_tdlib.sh (BORINGSSL_SOURCE_DIR) read them.
#
#   ./build_libressl.sh        (LIBRESSL_SOURCE_DIR=<another checkout>, ABIS="arm64-v8a" for one ABI)
#
# A git checkout of libressl/portable has no OpenBSD sources yet: update.sh fetches them and autogen.sh
# lays out the tree, once.

set -Eeuo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
source "$SCRIPT_DIR/common.sh"

LIBRESSL_SRC="${LIBRESSL_SOURCE_DIR:-$SCRIPT_DIR/../libressl}"
BUILD_DIR="$SCRIPT_DIR/build/libressl"

require_ndk
require_cmake_ninja

[[ -f "$LIBRESSL_SRC/CMakeLists.txt" ]] || {
    echo "ERROR: LibreSSL source tree not found: $LIBRESSL_SRC" >&2
    echo "       Run: git submodule update --init TMessagesProj/jni/libressl" >&2
    exit 1
}

if [[ ! -f "$LIBRESSL_SRC/include/openssl/aes.h" || ! -f "$LIBRESSL_SRC/crypto/CMakeLists.txt" ]]; then
    echo "==> Bootstrapping LibreSSL portable sources"
    (cd "$LIBRESSL_SRC" && ./update.sh && ./autogen.sh)
fi

rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR"

for abi in $ABIS; do
    ABI_DIR="$(abi_output_dir "$abi")"
    ABI_BUILD="$BUILD_DIR/$abi"

    echo
    echo "==> Building LibreSSL for $abi (API=$API)"

    "$CMAKE_BIN" \
        -S "$LIBRESSL_SRC" \
        -B "$ABI_BUILD" \
        -G Ninja \
        -DCMAKE_MAKE_PROGRAM="$NINJA_BIN" \
        -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_C_FLAGS="$CMAKE_REPRO_C_FLAGS" \
        -DCMAKE_CXX_FLAGS="$CMAKE_REPRO_CXX_FLAGS" \
        -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN_FILE" \
        -DANDROID_ABI="$abi" \
        -DANDROID_PLATFORM="android-$API" \
        -DBUILD_SHARED_LIBS=OFF \
        -DLIBRESSL_SKIP_INSTALL=ON \
        -DLIBRESSL_APPS=OFF \
        -DLIBRESSL_TESTS=OFF \
        -DENABLE_NC=OFF \
        -DENABLE_ASM=ON

    "$CMAKE_BIN" --build "$ABI_BUILD" --target ssl crypto --parallel "$JOBS"

    mkdir -p "$ABI_DIR"
    copy_archive "$ABI_BUILD/ssl/libssl.a" "$ABI_DIR/libssl.a"
    copy_archive "$ABI_BUILD/crypto/libcrypto.a" "$ABI_DIR/libcrypto.a"
done

echo
echo "LibreSSL archives are in $LIB_DIR/<abi>/"
