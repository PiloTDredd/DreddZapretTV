#!/usr/bin/env bash
# Сборка нативного движка: byedpi (как исполняемый файл libbyedpi.so)
# и hev-socks5-tunnel (JNI-библиотека) под ARM32 (ТВ-приставки), ARM64 (телефоны), x86_64 (эмулятор).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"
NDK="${ANDROID_NDK:-$(ls -d "$SDK"/ndk/* | sort -V | tail -1)}"
API=24
TC="$NDK/toolchains/llvm/prebuilt/windows-x86_64/bin"
OUT="$ROOT/app/src/main/jniLibs"
ABIS="${ABIS:-armeabi-v7a arm64-v8a x86_64}"

echo "NDK: $NDK"

# --- byedpi ---
# Подмодуль не меняем: собираем копию с нашим патчем (список сайтов -G, свой DNS -J)
B="$ROOT/build/native-byedpi"
rm -rf "$B"; mkdir -p "$B"
cp "$ROOT"/third_party/byedpi/*.c "$ROOT"/third_party/byedpi/*.h "$B/"
(cd "$B" && sed -i 's/\r$//' ./*.c ./*.h && sed 's/\r$//' "$ROOT/third_party/patches/byedpi-dreddzapret.patch" | patch -p1)
SRC="packets.c main.c conev.c proxy.c desync.c mpool.c extend.c"
for abi in $ABIS; do
  case $abi in
    armeabi-v7a) cc="$TC/armv7a-linux-androideabi$API-clang.cmd" ;;
    arm64-v8a)   cc="$TC/aarch64-linux-android$API-clang.cmd" ;;
    x86_64)      cc="$TC/x86_64-linux-android$API-clang.cmd" ;;
  esac
  mkdir -p "$OUT/$abi"
  (cd "$B" && "$cc" -D_DEFAULT_SOURCE -I. -std=c99 -O2 -fPIE -pie -s \
      -Wl,-z,max-page-size=16384 -Wno-everything \
      $SRC -o "$OUT/$abi/libbyedpi.so")
  echo "byedpi  $abi OK"
done

# --- hev-socks5-tunnel ---
H="$ROOT/third_party/hev-socks5-tunnel"
WORK="$ROOT/build/native-hev"
rm -rf "$WORK"; mkdir -p "$WORK"
cmd //c "$(cygpath -w "$NDK/ndk-build.cmd")" -C "$(cygpath -w "$H")" \
  NDK_PROJECT_PATH=. APP_BUILD_SCRIPT=Android.mk NDK_APPLICATION_MK=Application.mk \
  APP_ABI="$ABIS" APP_PLATFORM=android-$API APP_MODULES=hev-socks5-tunnel \
  "APP_CFLAGS=-O3 -DPKGNAME=com/pilotdredd/dreddzapret/vpn -DCLSNAME=TunnelNative" \
  NDK_OUT="$(cygpath -w "$WORK/obj")" NDK_LIBS_OUT="$(cygpath -w "$WORK/libs")" -j8 >"$WORK/build.log" 2>&1 \
  || { tail -30 "$WORK/build.log"; exit 1; }
for abi in $ABIS; do
  cp "$WORK/libs/$abi/libhev-socks5-tunnel.so" "$OUT/$abi/"
  echo "hev     $abi OK"
done
ls -la "$OUT"/*
