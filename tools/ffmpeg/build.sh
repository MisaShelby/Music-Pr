#!/usr/bin/env bash
# Run inside the container (see run.sh). Output: /work/app/src/main/cpp/ffmpeg/<abi>/{include,lib}
set -euo pipefail
TC=$NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64
API=26
build() {
  local abi=$1 target=$2 arch=$3 cpu=$4 extra=$5
  local out=/work/app/src/main/cpp/ffmpeg/$abi
  make distclean >/dev/null 2>&1 || true
  ./configure --prefix="$out" --target-os=android --arch="$arch" --cpu="$cpu" --enable-cross-compile \
    --cc="$TC/bin/${target}${API}-clang" --cxx="$TC/bin/${target}${API}-clang++" \
    --ar="$TC/bin/llvm-ar" --nm="$TC/bin/llvm-nm" --ranlib="$TC/bin/llvm-ranlib" --strip="$TC/bin/llvm-strip" \
    --sysroot="$TC/sysroot" --enable-pic --enable-static --disable-shared \
    --disable-everything --disable-programs --disable-doc --disable-network --disable-autodetect \
    --disable-avdevice --disable-avfilter --disable-swscale --disable-postproc --disable-swresample \
    --enable-avformat --enable-avcodec --enable-protocol=file \
    --enable-demuxer=asf,ape,wv,iff \
    --enable-decoder=wmav1,wmav2,wmapro,wmalossless,ape,wavpack,dsd_msbf,dsd_msbf_planar,dsd_lsbf,dsd_lsbf_planar \
    --extra-cflags="-O2 -fPIC" $extra
  make -j"$(nproc)"
  make install
  rm -rf "$out/share" "$out/lib/pkgconfig"
}
build arm64-v8a aarch64-linux-android aarch64 armv8-a ""
build armeabi-v7a armv7a-linux-androideabi arm armv7-a "--disable-asm"

# Reference test files for the device test (sine 1 kHz), made with the container's ffmpeg CLI.
A=/work/app/src/androidTest/assets
mkdir -p "$A"
ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=1000:sample_rate=44100:duration=2" -ac 2 -c:a wmav2 -b:a 128k "$A/sine.wma"
ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=1000:sample_rate=44100:duration=2" -ac 2 -c:a wavpack -sample_fmt s16p "$A/sine16.wv"
ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=1000:sample_rate=96000:duration=1" -ac 2 -c:a wavpack -sample_fmt s32p -bits_per_raw_sample 24 "$A/sine24.wv" || true
# APE has no encoder in FFmpeg: a short sample from the FFmpeg test suite, if reachable.
curl -fsSL -o "$A/sample.ape" https://samples.ffmpeg.org/A-codecs/APE/mac3.97/oasis_-_dont_look_back_in_anger_extract.ape 2>/dev/null || rm -f "$A/sample.ape"
ls -la "$A" /work/app/src/main/cpp/ffmpeg/*/lib
