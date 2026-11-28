// WMA / APE / WavPack / DSDIFF → WAV, with the app's minimal FFmpeg build (see tools/ffmpeg).
// Lossless: same rate and channels; 16-bit stays 16-bit, 24-bit sources give 24-bit, float sources give float.
#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>

enum { OUT_S16, OUT_S24, OUT_S32, OUT_F32 };

static void le16(uint8_t *p, uint16_t v) { p[0] = v; p[1] = v >> 8; }
static void le32(uint8_t *p, uint32_t v) { p[0] = v; p[1] = v >> 8; p[2] = v >> 16; p[3] = v >> 24; }

static int write_header(FILE *f, int channels, int rate, int bits, int is_float, uint32_t data_bytes) {
    uint8_t h[44];
    int block = channels * (bits / 8);
    memcpy(h, "RIFF", 4); le32(h + 4, 36 + data_bytes); memcpy(h + 8, "WAVEfmt ", 8);
    le32(h + 16, 16); le16(h + 20, is_float ? 3 : 1); le16(h + 22, channels); le32(h + 24, rate);
    le32(h + 28, rate * block); le16(h + 32, block); le16(h + 34, bits);
    memcpy(h + 36, "data", 4); le32(h + 40, data_bytes);
    return fwrite(h, 1, 44, f) == 44 ? 0 : -1;
}

/** One decoded sample as a double in [-1, 1) or as an int, depending on the format (for conversions). */
static int64_t sample_int(const AVFrame *fr, int planar, int ch, int i, int channels, enum AVSampleFormat sf) {
    const uint8_t *base = planar ? fr->extended_data[ch] : fr->extended_data[0];
    int idx = planar ? i : i * channels + ch;
    switch (av_get_packed_sample_fmt(sf)) {
        case AV_SAMPLE_FMT_U8: return ((int)((const uint8_t *)base)[idx] - 128) << 8;
        case AV_SAMPLE_FMT_S16: return ((const int16_t *)base)[idx];
        case AV_SAMPLE_FMT_S32: return ((const int32_t *)base)[idx];
        case AV_SAMPLE_FMT_S64: return ((const int64_t *)base)[idx] >> 32;
        default: return 0;
    }
}

static float sample_float(const AVFrame *fr, int planar, int ch, int i, int channels, enum AVSampleFormat sf) {
    const uint8_t *base = planar ? fr->extended_data[ch] : fr->extended_data[0];
    int idx = planar ? i : i * channels + ch;
    if (av_get_packed_sample_fmt(sf) == AV_SAMPLE_FMT_DBL) return (float)((const double *)base)[idx];
    return ((const float *)base)[idx];
}

static int write_frame(FILE *f, const AVFrame *fr, int out, int channels, uint8_t **buf, size_t *cap, uint64_t *written) {
    enum AVSampleFormat sf = fr->format;
    int planar = av_sample_fmt_is_planar(sf);
    int bytes = out == OUT_S16 ? 2 : out == OUT_S24 ? 3 : 4;
    size_t need = (size_t)fr->nb_samples * channels * bytes;
    if (need > *cap) { uint8_t *n = av_realloc(*buf, need); if (!n) return AVERROR(ENOMEM); *buf = n; *cap = need; }
    uint8_t *p = *buf;
    for (int i = 0; i < fr->nb_samples; i++) {
        for (int c = 0; c < channels; c++) {
            if (out == OUT_F32) {
                float v = sample_float(fr, planar, c, i, channels, sf);
                memcpy(p, &v, 4); p += 4;
            } else {
                int64_t v = sample_int(fr, planar, c, i, channels, sf);
                if (out == OUT_S16) { le16(p, (uint16_t)v); p += 2; }
                else if (out == OUT_S24) { int32_t s = (int32_t)(v >> 8); p[0] = s; p[1] = s >> 8; p[2] = s >> 16; p += 3; }
                else { le32(p, (uint32_t)v); p += 4; }
            }
        }
    }
    if (fwrite(*buf, 1, need, f) != need) return AVERROR(EIO);
    *written += need;
    return 0;
}

static int drain(AVCodecContext *ctx, AVFrame *fr, FILE *f, int out, int channels, uint8_t **buf, size_t *cap, uint64_t *written) {
    for (;;) {
        int r = avcodec_receive_frame(ctx, fr);
        if (r == AVERROR(EAGAIN) || r == AVERROR_EOF) return 0;
        if (r == AVERROR_INVALIDDATA) continue; // a damaged frame (cut file): skipped, like other players do
        if (r < 0) return r;
        r = write_frame(f, fr, out, channels, buf, cap, written);
        av_frame_unref(fr);
        if (r < 0) return r;
    }
}

JNIEXPORT jint JNICALL
Java_fr_offlinetune_playback_formats_FfmpegTranscoder_nativeTranscode(JNIEnv *env, jclass cls, jint fd, jstring jout) {
    (void)cls;
    const char *outPath = (*env)->GetStringUTFChars(env, jout, NULL);
    char in[64];
    snprintf(in, sizeof in, "/proc/self/fd/%d", fd);
    AVFormatContext *fmt = NULL;
    AVCodecContext *ctx = NULL;
    AVPacket *pkt = av_packet_alloc();
    AVFrame *fr = av_frame_alloc();
    FILE *f = NULL;
    uint8_t *buf = NULL; size_t cap = 0; uint64_t written = 0;
    int r = 0;

    if (!pkt || !fr) { r = AVERROR(ENOMEM); goto done; }
    if ((r = avformat_open_input(&fmt, in, NULL, NULL)) < 0) goto done;
    if ((r = avformat_find_stream_info(fmt, NULL)) < 0) goto done;
    int si = av_find_best_stream(fmt, AVMEDIA_TYPE_AUDIO, -1, -1, NULL, 0);
    if (si < 0) { r = si; goto done; }
    AVCodecParameters *par = fmt->streams[si]->codecpar;
    const AVCodec *dec = avcodec_find_decoder(par->codec_id);
    if (!dec) { r = AVERROR_DECODER_NOT_FOUND; goto done; }
    ctx = avcodec_alloc_context3(dec);
    if (!ctx) { r = AVERROR(ENOMEM); goto done; }
    if ((r = avcodec_parameters_to_context(ctx, par)) < 0) goto done;
    if ((r = avcodec_open2(ctx, dec, NULL)) < 0) goto done;

    int channels = ctx->ch_layout.nb_channels;
    enum AVSampleFormat packed = av_get_packed_sample_fmt(ctx->sample_fmt);
    int out, bits;
    if (packed == AV_SAMPLE_FMT_FLT || packed == AV_SAMPLE_FMT_DBL) { out = OUT_F32; bits = 32; }
    else if (packed == AV_SAMPLE_FMT_S32 || packed == AV_SAMPLE_FMT_S64) {
        int raw = ctx->bits_per_raw_sample ? ctx->bits_per_raw_sample : par->bits_per_raw_sample;
        if (raw > 0 && raw <= 24) { out = OUT_S24; bits = 24; } else { out = OUT_S32; bits = 32; }
    } else { out = OUT_S16; bits = 16; }
    if (channels <= 0 || ctx->sample_rate <= 0) { r = AVERROR_INVALIDDATA; goto done; }

    f = fopen(outPath, "wb");
    if (!f) { r = AVERROR(EIO); goto done; }
    if (write_header(f, channels, ctx->sample_rate, bits, out == OUT_F32, 0) < 0) { r = AVERROR(EIO); goto done; }

    while ((r = av_read_frame(fmt, pkt)) >= 0) {
        if (pkt->stream_index == si) {
            r = avcodec_send_packet(ctx, pkt);
            if (r < 0 && r != AVERROR_INVALIDDATA) { av_packet_unref(pkt); goto done; }
            // A damaged packet is skipped, like other players do.
            if ((r = drain(ctx, fr, f, out, channels, &buf, &cap, &written)) < 0) { av_packet_unref(pkt); goto done; }
        }
        av_packet_unref(pkt);
    }
    // A read error once sound was written = a cut or damaged end: keep what was decoded.
    if (r != AVERROR_EOF && written == 0) goto done;
    avcodec_send_packet(ctx, NULL);
    if ((r = drain(ctx, fr, f, out, channels, &buf, &cap, &written)) < 0) goto done;
    if (written == 0 || written > 0xFFFFFFF0u - 36) { r = AVERROR_INVALIDDATA; goto done; }
    if (fseek(f, 0, SEEK_SET) != 0 || write_header(f, channels, ctx->sample_rate, bits, out == OUT_F32, (uint32_t)written) < 0) {
        r = AVERROR(EIO); goto done;
    }
    r = 0;

done:
    if (f && fclose(f) != 0 && r == 0) r = AVERROR(EIO);
    av_free(buf);
    av_frame_free(&fr);
    av_packet_free(&pkt);
    avcodec_free_context(&ctx);
    avformat_close_input(&fmt);
    (*env)->ReleaseStringUTFChars(env, jout, outPath);
    return r;
}
