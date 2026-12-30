#!/bin/bash
# Compila un FFmpeg mínimo (LGPL) para copiar tramos, rehacer FLAC/TTA y convertir
# imágenes poco comunes.
# Uso: compilar-ffmpeg.sh <carpeta del código de FFmpeg> <salida> [windows]
set -euo pipefail
cd "$1"
extra=()
if [ "${3:-}" = windows ]; then
  extra=(--arch=x86_64 --target-os=mingw32 --cross-prefix=x86_64-w64-mingw32- --extra-ldflags=-static)
fi
./configure --disable-autodetect --disable-network --disable-doc --disable-ffplay --disable-ffprobe \
  --disable-avdevice --disable-hwaccels --disable-debug --disable-iconv \
  --disable-encoders --enable-encoder=flac,tta,tiff,pcm_s16le,pcm_s24le,pcm_s32le \
  --disable-filters --enable-filter=aresample,scale,xstack,crop,pad,transpose,hflip,vflip,rotate \
  --disable-protocols --enable-protocol=file,pipe "${extra[@]}"
make -j"$(nproc)"
s=ffmpeg; [ "${3:-}" = windows ] && s=ffmpeg.exe
cp "$s" "$2"
