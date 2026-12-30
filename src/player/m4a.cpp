#include "player/m4a.hpp"

#include <cstring>

#include "neaacdec.h"

namespace ml {

namespace {
uint32_t u32(const char *p) { const auto *b = reinterpret_cast<const unsigned char *>(p); return uint32_t(b[0]) << 24 | uint32_t(b[1]) << 16 | uint32_t(b[2]) << 8 | b[3]; }
uint64_t u64(const char *p) { return uint64_t(u32(p)) << 32 | u32(p + 4); }
bool is(const char *p, const char *t) { return std::memcmp(p, t, 4) == 0; }

// Calls f(type, body, size) for every complete box in d[0..n).
template <class F> void boxes(const char *d, size_t n, F f)
{
    size_t at = 0;
    while (at + 8 <= n) {
        uint64_t size = u32(d + at);
        size_t head = 8;
        if (size == 1 && at + 16 <= n) { size = u64(d + at + 8); head = 16; }
        if (size == 0) size = n - at;
        if (size < head || size > n - at) return;
        f(d + at + 4, d + at + head, size_t(size) - head);
        at += size_t(size);
    }
}

// esds: nested descriptors with variable length sizes; tag 5 is what the decoder needs.
std::string decoderConfig(const char *d, size_t n)
{
    size_t at = 4;
    while (at + 2 <= n) {
        int tag = static_cast<unsigned char>(d[at++]);
        size_t len = 0;
        for (int i = 0; i < 4 && at < n; i++) { unsigned char b = static_cast<unsigned char>(d[at++]); len = len << 7 | (b & 0x7F); if (!(b & 0x80)) break; }
        if (tag == 5) return at + len <= n ? std::string(d + at, len) : "";
        if (tag == 3) at += 3;           // id + flags, then the next descriptor inside
        else if (tag == 4) at += 13;
        else at += len;
    }
    return "";
}
}  // namespace

bool M4aIndex::feed(const char *data, size_t len)
{
    while (at_ + 8 <= len) {
        uint64_t size = u32(data + at_);
        size_t head = 8;
        if (size == 1) { if (at_ + 16 > len) return true; size = u64(data + at_ + 8); head = 16; }
        const char *type = data + at_ + 4;
        if (size < head) return !frames_.empty();
        if (at_ == 0 && !is(type, "ftyp") && !is(type, "styp") && !is(type, "moov")) return false;
        // Only the media itself may be used before it is complete: its frames were listed by the moof.
        if (!is(type, "mdat") && at_ + size > len) return size < (64u << 20);
        const char *body = data + at_ + head;
        const size_t n = size_t(size) - head;
        if (is(type, "moov")) { moov(body, n); if (config_.empty()) return false; }
        else if (is(type, "sidx") && n >= 24) {
            const bool v1 = body[0] != 0;
            const uint32_t scale = u32(body + 8);
            size_t p = v1 ? 28 : 20;
            uint64_t total = 0;
            if (p + 4 <= n) for (uint32_t i = 0, c = u32(body + p) & 0xFFFF; i < c && p + 4 + (i + 1) * 12 <= n; i++) total += u32(body + p + 4 + i * 12 + 4);
            if (scale) durationMs_ = int64_t(total * 1000 / scale);
        } else if (is(type, "moof")) moof(body, n, at_);
        at_ += size_t(size);
    }
    return true;
}

void M4aIndex::moov(const char *d, size_t n)
{
    boxes(d, n, [&](const char *t, const char *b, size_t m) {
        if (is(t, "mvex")) boxes(b, m, [&](const char *t2, const char *b2, size_t m2) { if (is(t2, "trex") && m2 >= 24) defaultSize_ = u32(b2 + 16); });
        if (!is(t, "trak")) return;
        boxes(b, m, [&](const char *t2, const char *b2, size_t m2) {
            if (!is(t2, "mdia")) return;
            boxes(b2, m2, [&](const char *t3, const char *b3, size_t m3) {
                if (!is(t3, "minf")) return;
                boxes(b3, m3, [&](const char *t4, const char *b4, size_t m4) {
                    if (!is(t4, "stbl")) return;
                    boxes(b4, m4, [&](const char *t5, const char *b5, size_t m5) {
                        if (!is(t5, "stsd") || m5 < 8) return;
                        boxes(b5 + 8, m5 - 8, [&](const char *t6, const char *b6, size_t m6) {
                            if (!is(t6, "mp4a") || m6 < 28) return;
                            boxes(b6 + 28, m6 - 28, [&](const char *t7, const char *b7, size_t m7) { if (is(t7, "esds")) config_ = decoderConfig(b7, m7); });
                        });
                    });
                });
            });
        });
    });
}

void M4aIndex::moof(const char *d, size_t n, size_t base)
{
    boxes(d, n, [&](const char *t, const char *b, size_t m) {
        if (!is(t, "traf")) return;
        uint32_t size = defaultSize_;
        size_t start = base;
        boxes(b, m, [&](const char *t2, const char *b2, size_t m2) {
            if (is(t2, "tfhd") && m2 >= 8) {
                uint32_t fl = u32(b2) & 0xFFFFFF;
                size_t p = 8;
                if (fl & 1) { if (p + 8 <= m2) start = size_t(u64(b2 + p)); p += 8; }
                if (fl & 2) p += 4;
                if (fl & 8) p += 4;
                if ((fl & 0x10) && p + 4 <= m2) size = u32(b2 + p);
            } else if (is(t2, "trun") && m2 >= 8) {
                uint32_t fl = u32(b2) & 0xFFFFFF, count = u32(b2 + 4);
                size_t p = 8, pos = start;
                if (fl & 1) { if (p + 4 <= m2) pos = size_t(int64_t(start) + int32_t(u32(b2 + p))); p += 4; }
                if (fl & 4) p += 4;
                const size_t step = 4 * (size_t((fl >> 8) & 1) + ((fl >> 9) & 1) + ((fl >> 10) & 1) + ((fl >> 11) & 1)), skip = (fl & 0x100) ? 4 : 0;
                if (step && count > (m2 - p) / step) return;
                if (count > 200000) return;
                for (uint32_t i = 0; i < count; i++, p += step) {
                    size_t s = (fl & 0x200) ? u32(b2 + p + skip) : size;
                    if (s > 0 && s < 65536) frames_.push_back({pos, s});
                    pos += s;
                }
            }
        });
    });
}

AacDecoder::~AacDecoder() { if (h_) NeAACDecClose(h_); }

bool AacDecoder::open(const std::string &config)
{
    if (h_) NeAACDecClose(h_);
    h_ = NeAACDecOpen();
    if (!h_) return false;
    NeAACDecConfigurationPtr c = NeAACDecGetCurrentConfiguration(h_);
    c->outputFormat = FAAD_FMT_FLOAT;
    c->downMatrix = 1;
    NeAACDecSetConfiguration(h_, c);
    std::string cfg = config;
    unsigned char ch = 0;
    if (NeAACDecInit2(h_, reinterpret_cast<unsigned char *>(&cfg[0]), cfg.size(), &rate_, &ch) < 0 || rate_ < 8000 || rate_ > 96000) return false;
    samples_ = 1024;
    reset();
    return true;
}

void AacDecoder::reset()
{
    phase_ = 0;
    std::memset(hist_, 0, sizeof hist_);
    if (h_) NeAACDecPostSeekReset(h_, 0);
}

bool AacDecoder::decode(const char *frame, size_t size, std::vector<float> &out)
{
    if (!h_) return false;
    NeAACDecFrameInfo info;
    std::string copy(frame, size);   // FAAD2 wants a writable buffer
    void *pcm = NeAACDecDecode(h_, &info, reinterpret_cast<unsigned char *>(&copy[0]), copy.size());
    if (info.error || !pcm) return false;
    if (info.samples == 0 || info.channels == 0) return true;   // the first frame only primes the decoder
    samples_ = int(info.samples / info.channels);
    rate_ = info.samplerate;
    resample(static_cast<const float *>(pcm), samples_, info.channels, out);
    return true;
}

// Cubic (Hermite) from the file's rate to 48 kHz.
void AacDecoder::resample(const float *in, int frames, int channels, std::vector<float> &out)
{
    const double step = double(rate_) / 48000.0;
    auto at = [&](int i, int ch) -> float { return i < 4 ? hist_[i * 2 + ch] : in[(i - 4) * channels + (channels > 1 ? ch : 0)]; };
    while (int(phase_) + 3 < frames + 4) {
        const int i = int(phase_);
        const float t = float(phase_ - i);
        for (int ch = 0; ch < 2; ch++) {
            const float a = at(i, ch), b = at(i + 1, ch), c = at(i + 2, ch), d = at(i + 3, ch);
            const float c1 = 0.5f * (c - a), c2 = a - 2.5f * b + 2 * c - 0.5f * d, c3 = 0.5f * (d - a) + 1.5f * (b - c);
            out.push_back(((c3 * t + c2) * t + c1) * t + b);
        }
        phase_ += step;
    }
    float last[8];
    for (int k = 0; k < 4; k++) for (int ch = 0; ch < 2; ch++) last[k * 2 + ch] = at(frames + k, ch);
    std::memcpy(hist_, last, sizeof hist_);
    phase_ -= frames;
}

}  // namespace ml
