#!/bin/bash
# Builds what the add-on needs for NFS: libnfs (LGPL 2.1 or later) as a library of its own, and nfs.c, the way to it, as
# another one. Both go to network/src/main/jniLibs, for each kind of processor. Without them the add-on builds, too, and
# doesn't offer NFS.
#
# Needs Linux, git, cmake and the Android NDK (ANDROID_NDK_HOME, or the newest one in ANDROID_HOME/ndk).
# With arguments: only these kinds, for example: network/native/build.sh arm64-v8a
set -euo pipefail
cd "$(dirname "$0")"

VERSION=libnfs-8.1.0
COMMIT=5c48d277783073a1be5aa3ce8ff1ca9a690c20a0
API=26

NDK=${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$(ls -d "${ANDROID_HOME:-/nowhere}"/ndk/* 2> /dev/null | sort -V | tail -n 1)}}
TOOLS=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
[ -x "$TOOLS/clang" ] || { echo "No Android NDK found (looked in \"$NDK\")" >&2; exit 1; }

if [ ! -d libnfs ]; then
    git -c advice.detachedHead=false clone -q --depth 1 -b $VERSION https://github.com/sahlberg/libnfs libnfs
fi
[ "$(git -C libnfs rev-parse HEAD)" = $COMMIT ] || { echo "network/native/libnfs isn't the libnfs that's expected" >&2; exit 1; }

for abi in "${@:-arm64-v8a armeabi-v7a x86_64}"; do for abi in $abi; do
    case $abi in
        arm64-v8a) target=aarch64-linux-android ;;
        armeabi-v7a) target=armv7a-linux-androideabi ;;
        x86_64) target=x86_64-linux-android ;;
        *) echo "Unknown: $abi" >&2; exit 1 ;;
    esac
    out=../src/main/jniLibs/$abi
    mkdir -p build/$abi $out
    {
        cmake -S libnfs -B build/$abi -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI=$abi -DANDROID_PLATFORM=android-$API \
            -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON -DENABLE_NFS4_2=OFF \
            -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384 -Wl,--build-id=none"
        cmake --build build/$abi --target nfs -j "$(nproc)"
    } > build/$abi.log 2>&1 || { tail -n 60 build/$abi.log; exit 1; }
    cp "$(find build/$abi -name libnfs.so | head -n 1)" $out/libnfs.so
    "$TOOLS/$target$API-clang" -std=gnu11 -O2 -Wall -Wextra -Werror -fPIC -fvisibility=hidden -shared -o $out/libkinopen_nfs.so nfs.c \
        -Ilibnfs/include -Ilibnfs/include/nfsc -Ilibnfs/mount -Ibuild/$abi/include -L$out -lnfs \
        -Wl,--no-undefined -Wl,--build-id=none -Wl,-z,max-page-size=16384
    "$TOOLS/llvm-strip" $out/*.so
    ls -l $out
done; done
