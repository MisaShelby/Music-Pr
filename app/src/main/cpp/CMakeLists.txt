# Native WAV converter for WMA / APE / WavPack / DSDIFF (minimal static FFmpeg built by tools/ffmpeg).
cmake_minimum_required(VERSION 3.22.1)
project(mptranscode C)
set(FF ${CMAKE_SOURCE_DIR}/ffmpeg/${ANDROID_ABI})
add_library(mptranscode SHARED transcode.c)
target_include_directories(mptranscode PRIVATE ${FF}/include)
target_link_libraries(mptranscode ${FF}/lib/libavformat.a ${FF}/lib/libavcodec.a ${FF}/lib/libavutil.a m log)
# 16 KB page devices (Android 15+), and no text relocations from the static libraries.
target_link_options(mptranscode PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-Bsymbolic")
