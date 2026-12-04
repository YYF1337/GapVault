#!/usr/bin/env bash
# Builds the official Monero wallet2 static libraries and the GapVault JNI
# bridge for one Android ABI. Intended for a Linux x86_64 runner with the
# Android NDK r17c standalone toolchain, following Monerujo's proven recipe.

set -euo pipefail

ABI="${1:?usage: build.sh <arm64-v8a|armeabi-v7a>}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

case "$ABI" in
  arm64-v8a)
    TOOLCHAIN_ARCH=arm64
    TOOLCHAIN_TRIPLE=aarch64-linux-android
    OPENSSL_TARGET=android-arm64
    BOOST_ARCH=arm
    BOOST_ADDRESS_MODEL=64
    MONERO_TARGET=release-static-android-armv8-wallet_api
    ;;
  armeabi-v7a)
    TOOLCHAIN_ARCH=arm
    TOOLCHAIN_TRIPLE=arm-linux-androideabi
    OPENSSL_TARGET=android-arm
    BOOST_ARCH=arm
    BOOST_ADDRESS_MODEL=32
    MONERO_TARGET=release-static-android-armv7-wallet_api
    ;;
  *)
    echo "unsupported ABI: $ABI" >&2
    exit 1
    ;;
esac

ANDROID_API=24
NPROC="${NPROC:-2}"
NDK_VERSION="r17c"
NDK_ZIP="android-ndk-${NDK_VERSION}-linux-x86_64.zip"
MONERO_BRANCH="release-v0.18.3.4-monerujo"
MONERO_COMMIT="51eff04e9bb2ef2d6290c66e7be131e8deaa98a2"

CACHE_ROOT="${MONERO_CACHE_ROOT:-$HOME/.cache/gapvault-monero}"
WORK_ROOT="${MONERO_WORK_ROOT:-${RUNNER_TEMP:-/tmp}/gapvault-monero}"
NDK_DIR="$CACHE_ROOT/$NDK_VERSION"
TOOLCHAIN_DIR="$WORK_ROOT/toolchain-$ABI"
PREFIX="$WORK_ROOT/prefix"
SOURCE_DIR="$WORK_ROOT/monero"
OUT_DIR="$ROOT/native/monero/out/$ABI"

mkdir -p "$CACHE_ROOT" "$WORK_ROOT" "$OUT_DIR"

fetch() {
  local url="$1"
  local target="$2"
  if [[ -f "$target" ]]; then
    return
  fi
  curl -fL --retry 5 --retry-delay 5 -o "$target.part" "$url"
  mv "$target.part" "$target"
}

if [[ ! -x "$NDK_DIR/build/tools/make_standalone_toolchain.py" ]]; then
  fetch "https://dl.google.com/android/repository/$NDK_ZIP" "$CACHE_ROOT/$NDK_ZIP"
  rm -rf "$NDK_DIR" "$CACHE_ROOT/android-ndk-$NDK_VERSION"
  unzip -q "$CACHE_ROOT/$NDK_ZIP" -d "$CACHE_ROOT"
  mv "$CACHE_ROOT/android-ndk-$NDK_VERSION" "$NDK_DIR"
  rm -f "$CACHE_ROOT/$NDK_ZIP"
fi
export ANDROID_NDK_ROOT="$NDK_DIR"

if [[ ! -x "$TOOLCHAIN_DIR/bin/clang" ]]; then
  rm -rf "$TOOLCHAIN_DIR"
  python3 "$NDK_DIR/build/tools/make_standalone_toolchain.py" \
    --arch "$TOOLCHAIN_ARCH" --api "$ANDROID_API" \
    --install-dir "$TOOLCHAIN_DIR" --stl=libc++
fi

CMAKE_DIR="$CACHE_ROOT/cmake-3.14.6"
if [[ ! -x "$CMAKE_DIR/bin/cmake" ]]; then
  fetch "https://github.com/Kitware/CMake/releases/download/v3.14.6/cmake-3.14.6-Linux-x86_64.tar.gz" \
    "$CACHE_ROOT/cmake.tar.gz"
  rm -rf "$CMAKE_DIR"
  mkdir -p "$CMAKE_DIR"
  tar -xzf "$CACHE_ROOT/cmake.tar.gz" -C "$CMAKE_DIR" --strip-components=1
  rm -f "$CACHE_ROOT/cmake.tar.gz"
fi

export PATH="$TOOLCHAIN_DIR/bin:$CMAKE_DIR/bin:$PREFIX/bin:$PATH"
export PREFIX

mkdir -p "$PREFIX"

echo "== libiconv =="
fetch "https://mirrors.kernel.org/gnu/libiconv/libiconv-1.16.tar.gz" "$WORK_ROOT/iconv.tar.gz"
rm -rf "$WORK_ROOT/libiconv"
mkdir -p "$WORK_ROOT/libiconv"
tar -xzf "$WORK_ROOT/iconv.tar.gz" -C "$WORK_ROOT/libiconv" --strip-components=1
pushd "$WORK_ROOT/libiconv" >/dev/null
CC=clang CXX=clang++ ./configure --build=x86_64-linux-gnu --host="$TOOLCHAIN_TRIPLE" \
  --prefix="$PREFIX" --disable-rpath
make -j"$NPROC"
make install
popd >/dev/null
rm -rf "$WORK_ROOT/libiconv" "$WORK_ROOT/iconv.tar.gz"

echo "== boost =="
fetch "https://archives.boost.io/release/1.70.0/source/boost_1_70_0.tar.bz2" "$WORK_ROOT/boost.tar.bz2"
rm -rf "$WORK_ROOT/boost"
mkdir -p "$WORK_ROOT/boost"
tar -xjf "$WORK_ROOT/boost.tar.bz2" -C "$WORK_ROOT/boost" --strip-components=1
pushd "$WORK_ROOT/boost" >/dev/null
./bootstrap.sh --prefix="$PREFIX"
./b2 -j"$NPROC" --build-type=minimal link=static runtime-link=static \
  threading=multi threadapi=pthread target-os=android toolset=clang \
  architecture="$BOOST_ARCH" address-model="$BOOST_ADDRESS_MODEL" \
  --with-chrono --with-date_time --with-filesystem --with-program_options \
  --with-regex --with-serialization --with-system --with-thread --with-locale \
  -sICONV_PATH="$PREFIX" install
popd >/dev/null
rm -rf "$WORK_ROOT/boost" "$WORK_ROOT/boost.tar.bz2"

echo "== openssl =="
fetch "https://www.openssl.org/source/old/3.0/openssl-3.0.5.tar.gz" "$WORK_ROOT/openssl.tar.gz"
rm -rf "$WORK_ROOT/openssl"
mkdir -p "$WORK_ROOT/openssl"
tar -xzf "$WORK_ROOT/openssl.tar.gz" -C "$WORK_ROOT/openssl" --strip-components=1
pushd "$WORK_ROOT/openssl" >/dev/null
export PATH="$NDK_DIR/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
./Configure "$OPENSSL_TARGET" -D__ANDROID_API__="$ANDROID_API" \
  -static no-shared no-tests no-zlib --prefix="$PREFIX" --openssldir="$PREFIX"
make -j"$NPROC"
make install_sw
popd >/dev/null
rm -rf "$WORK_ROOT/openssl" "$WORK_ROOT/openssl.tar.gz"
export PATH="$TOOLCHAIN_DIR/bin:$CMAKE_DIR/bin:$PREFIX/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

echo "== libsodium =="
fetch "https://github.com/jedisct1/libsodium/releases/download/1.0.18-RELEASE/libsodium-1.0.18.tar.gz" \
  "$WORK_ROOT/sodium.tar.gz"
rm -rf "$WORK_ROOT/sodium"
mkdir -p "$WORK_ROOT/sodium"
tar -xzf "$WORK_ROOT/sodium.tar.gz" -C "$WORK_ROOT/sodium" --strip-components=1
pushd "$WORK_ROOT/sodium" >/dev/null
CC=clang CXX=clang++ ./configure --host="$TOOLCHAIN_TRIPLE" --prefix="$PREFIX" \
  --enable-static --disable-shared
make -j"$NPROC"
make install
popd >/dev/null
rm -rf "$WORK_ROOT/sodium" "$WORK_ROOT/sodium.tar.gz"

echo "== expat =="
fetch "https://github.com/libexpat/libexpat/releases/download/R_2_4_8/expat-2.4.8.tar.gz" \
  "$WORK_ROOT/expat.tar.gz"
rm -rf "$WORK_ROOT/expat"
mkdir -p "$WORK_ROOT/expat"
tar -xzf "$WORK_ROOT/expat.tar.gz" -C "$WORK_ROOT/expat" --strip-components=1
pushd "$WORK_ROOT/expat" >/dev/null
CC=clang CXX=clang++ ./configure --host="$TOOLCHAIN_TRIPLE" --prefix="$PREFIX" \
  --enable-static --disable-shared
make -j"$NPROC"
make install
popd >/dev/null
rm -rf "$WORK_ROOT/expat" "$WORK_ROOT/expat.tar.gz"

echo "== unbound =="
fetch "https://github.com/NLnetLabs/unbound/archive/refs/tags/release-1.16.1.tar.gz" \
  "$WORK_ROOT/unbound.tar.gz"
rm -rf "$WORK_ROOT/unbound"
mkdir -p "$WORK_ROOT/unbound"
tar -xzf "$WORK_ROOT/unbound.tar.gz" -C "$WORK_ROOT/unbound" --strip-components=1
pushd "$WORK_ROOT/unbound" >/dev/null
CC=clang CXX=clang++ ./configure --host="$TOOLCHAIN_TRIPLE" --prefix="$PREFIX" \
  --enable-static --disable-shared --disable-flto \
  --with-ssl="$PREFIX" --with-libexpat="$PREFIX" \
  --without-pyunbound --without-pythonmodule
make -j"$NPROC"
make install
popd >/dev/null
rm -rf "$WORK_ROOT/unbound" "$WORK_ROOT/unbound.tar.gz"

echo "== libzmq =="
fetch "https://github.com/zeromq/libzmq/releases/download/v4.3.2/zeromq-4.3.2.tar.gz" \
  "$WORK_ROOT/zmq.tar.gz"
rm -rf "$WORK_ROOT/zmq"
mkdir -p "$WORK_ROOT/zmq"
tar -xzf "$WORK_ROOT/zmq.tar.gz" -C "$WORK_ROOT/zmq" --strip-components=1
pushd "$WORK_ROOT/zmq" >/dev/null
CC=clang CXX=clang++ ./configure --host="$TOOLCHAIN_TRIPLE" --prefix="$PREFIX" \
  --enable-static --disable-shared
make -j"$NPROC"
make install
popd >/dev/null
rm -rf "$WORK_ROOT/zmq" "$WORK_ROOT/zmq.tar.gz"

echo "== monero =="
if [[ ! -d "$SOURCE_DIR/.git" ]]; then
  rm -rf "$SOURCE_DIR"
  git clone --depth 1 --branch "$MONERO_BRANCH" https://github.com/m2049r/monero.git "$SOURCE_DIR"
fi
if [[ "$(git -C "$SOURCE_DIR" rev-parse HEAD)" != "$MONERO_COMMIT" ]]; then
  echo "unexpected Monero commit: $(git -C "$SOURCE_DIR" rev-parse HEAD)" >&2
  exit 1
fi

rm -rf "$SOURCE_DIR/jni"
cp -r "$ROOT/native/monero/jni" "$SOURCE_DIR/jni"
if ! grep -q "add_subdirectory(jni)" "$SOURCE_DIR/CMakeLists.txt"; then
  printf '\nadd_subdirectory(jni)\n' >> "$SOURCE_DIR/CMakeLists.txt"
fi

git -C "$SOURCE_DIR" submodule update --init --recursive

pushd "$SOURCE_DIR" >/dev/null
CMAKE_INCLUDE_PATH="$PREFIX/include" \
CMAKE_LIBRARY_PATH="$PREFIX/lib" \
ANDROID_STANDALONE_TOOLCHAIN_PATH="$TOOLCHAIN_DIR" \
USE_SINGLE_BUILDDIR=1 \
make "$MONERO_TARGET" -j"$NPROC"
make -C build/release gapvault_monero -j"$NPROC"
popd >/dev/null

BUILT="$SOURCE_DIR/build/release/gapvault/libgapvault_monero.so"
if [[ ! -f "$BUILT" ]]; then
  echo "native library was not produced: $BUILT" >&2
  exit 1
fi
"$TOOLCHAIN_DIR/bin/${TOOLCHAIN_TRIPLE}-strip" --strip-unneeded "$BUILT"
cp "$BUILT" "$OUT_DIR/libgapvault_monero.so"
cp "$NDK_DIR/sources/cxx-stl/llvm-libc++/libs/$ABI/libc++_shared.so" "$OUT_DIR/libc++_shared.so"
ls -lh "$OUT_DIR"
