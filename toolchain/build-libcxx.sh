#!/usr/bin/env bash
# Builds libc++ + libc++abi (LLVM 18.1.8) as static libraries for the PS4 target
# (x86_64-pc-freebsd12-elf, OpenOrbis musl libc). Needed because the OpenOrbis toolchain
# built from source has no C++ standard library (the prebuilt release, which ships one,
# could not be downloaded in our environment).
#
# Usage: OO_PS4_TOOLCHAIN=/path/to/oosdk toolchain/build-libcxx.sh [workdir]
# Output: toolchain/libcxx/{include/c++/v1, lib/libc++.a, lib/libc++abi.a}
#
# Decisions (see docs/COMPATIBILITY.md):
#   - exceptions OFF, localization/wide chars/filesystem OFF (no iostream, no std::filesystem)
#   - -U__FreeBSD__: OpenOrbis' libc is musl, not FreeBSD libc; libc++'s FreeBSD paths
#     (xlocale.h, sys/umtx.h, arc4random) do not exist there
#   - -nostdinc++: blocks host C++ stdlib headers; host C headers (pthread, stdlib…)
#     remain visible via /usr/include — they are needed by libc++ internals during
#     the cross-compile step and do not affect the PS4 binary (this is a host build)
#   - overlay/math.h: OpenOrbis math.h defines C++ overloads (isinf…) that clash with
#     libc++ 18; the overlay comes first in -isystem so it shadows the OpenOrbis
#     math.h without blocking any host C header.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
T="${OO_PS4_TOOLCHAIN:?set OO_PS4_TOOLCHAIN to the OpenOrbis toolchain}"
W="${1:-$here/.libcxx-work}"
OUT="$here/libcxx"
TAG=llvmorg-18.1.8
RES="$(clang -print-resource-dir)/include"

mkdir -p "$W"
if [ ! -d "$W/src/.git" ]; then
  git clone --depth 1 --branch "$TAG" --filter=blob:none --sparse https://github.com/llvm/llvm-project "$W/src"
  git -C "$W/src" sparse-checkout set libcxx libcxxabi libunwind runtimes cmake llvm/cmake llvm/utils/llvm-lit
fi

# Flags explanation:
#   --target=x86_64-pc-freebsd12-elf  : produces PS4-compatible object files (ELF, x86-64 ABI)
#   -nostdinc++                        : blocks host libstdc++/libc++ headers only; host C headers
#                                        (/usr/include) remain available for pthread, stdlib, etc.
#   /usr/include first                 : gives the real glibc features.h so __THROW/__nonnull work;
#                                        -D__GLIBC__ enables those guards under --target=freebsd
#   overlay/ after /usr/include        : overlay/math.h shadows OpenOrbis math.h (which has C++
#                                        overloads clashing with libc++ 18); it must come AFTER
#                                        /usr/include so glibc's math.h doesn't re-shadow it —
#                                        OpenOrbis $T/include comes last and is what we want to override
#   -U__FreeBSD__                      : prevents libc++ from taking FreeBSD-specific paths
#                                        (xlocale.h, arc4random) that don't exist in musl
# Dez/2026: só cabeçalhos do musl (os do PS4 e os de toolchain/musl-include). Misturar com a
# glibc do computador quebrava a cada versão nova do Ubuntu.
F="--target=x86_64-pc-freebsd12-elf -fPIC -funwind-tables \
   -U__FreeBSD__ -D_GNU_SOURCE -D_DEFAULT_SOURCE \
   -nostdinc++ -nostdlibinc \
   -isystem $here/overlay -isystem $T/include -isystem $here/musl-include"
rm -rf "$W/build" && mkdir -p "$W/build"
cmake -S "$W/src/runtimes" -B "$W/build" -G "Unix Makefiles" \
  -DLLVM_ENABLE_RUNTIMES="libcxx;libcxxabi" -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_C_COMPILER=clang -DCMAKE_CXX_COMPILER=clang++ \
  -DCMAKE_C_FLAGS="$F" -DCMAKE_CXX_FLAGS="$F" \
  -DCMAKE_TRY_COMPILE_TARGET_TYPE=STATIC_LIBRARY -DCMAKE_SYSTEM_NAME=FreeBSD -DCMAKE_CROSSCOMPILING=ON \
  -DCMAKE_INSTALL_PREFIX="$OUT" \
  -DLIBCXX_CXX_ABI=libcxxabi -DLIBCXX_HAS_MUSL_LIBC=ON \
  -DLIBCXX_ENABLE_SHARED=OFF -DLIBCXXABI_ENABLE_SHARED=OFF -DLIBCXX_ENABLE_STATIC_ABI_LIBRARY=ON \
  -DLIBCXX_ENABLE_EXCEPTIONS=OFF -DLIBCXXABI_ENABLE_EXCEPTIONS=OFF \
  -DLIBCXX_ENABLE_LOCALIZATION=OFF -DLIBCXX_ENABLE_WIDE_CHARACTERS=OFF -DLIBCXX_ENABLE_FILESYSTEM=OFF \
  -DLIBCXX_ENABLE_TIME_ZONE_DATABASE=OFF -DLIBCXX_HAS_PTHREAD_API=ON -DLIBCXXABI_HAS_PTHREAD_API=ON \
  -DLIBCXXABI_USE_LLVM_UNWINDER=OFF \
  -DLIBCXX_INCLUDE_TESTS=OFF -DLIBCXX_INCLUDE_BENCHMARKS=OFF -DLIBCXXABI_INCLUDE_TESTS=OFF -DLLVM_INCLUDE_TESTS=OFF
make -C "$W/build" -j"$(nproc)" cxx cxxabi
make -C "$W/build" install-cxx install-cxxabi
ls -la "$OUT/lib"
