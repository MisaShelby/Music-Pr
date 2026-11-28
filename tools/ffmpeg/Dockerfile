# Builds a minimal FFmpeg (WMA, APE, WavPack, DSDIFF decoders only) for Android, as static libraries.
FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends \
      build-essential curl ca-certificates unzip pkg-config nasm python3 xz-utils ffmpeg \
    && rm -rf /var/lib/apt/lists/*
ARG NDK=android-ndk-r27c
RUN curl -fsSL -o /tmp/ndk.zip https://dl.google.com/android/repository/${NDK}-linux.zip \
    && unzip -q /tmp/ndk.zip -d /opt && rm /tmp/ndk.zip
ENV NDK_HOME=/opt/android-ndk-r27c
ARG FFMPEG=7.1
RUN curl -fsSL https://ffmpeg.org/releases/ffmpeg-${FFMPEG}.tar.xz | tar -xJ -C /opt && mv /opt/ffmpeg-${FFMPEG} /opt/ffmpeg
WORKDIR /opt/ffmpeg
