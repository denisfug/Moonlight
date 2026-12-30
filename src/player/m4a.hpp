// AAC in fragmented MP4 (what YouTube Music sends), read from memory while it is still arriving, and
// turned into 48 kHz stereo. Decoder: FAAD2 (GPL). No files, no network here.
#pragma once
#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace ml {

// Finds the audio frames. feed() may be called again as the data grows; it continues where it stopped.
class M4aIndex {
public:
    struct Frame { size_t pos, size; };
    bool feed(const char *data, size_t len);   // false = this is not a file we can read
    bool ready() const { return !config_.empty(); }
    const std::string &config() const { return config_; }   // AudioSpecificConfig
    const std::vector<Frame> &frames() const { return frames_; }
    int64_t durationMs() const { return durationMs_; }       // from the index (sidx), 0 = unknown

private:
    size_t at_ = 0;
    std::string config_;
    std::vector<Frame> frames_;
    int64_t durationMs_ = 0;
    uint32_t defaultSize_ = 0;
    void moov(const char *d, size_t n);
    void moof(const char *d, size_t n, size_t base);
};

class AacDecoder {
public:
    AacDecoder() = default;
    ~AacDecoder();
    AacDecoder(const AacDecoder &) = delete;
    AacDecoder &operator=(const AacDecoder &) = delete;
    bool open(const std::string &config);
    // Decodes one frame and appends 48 kHz stereo floats (-1..1) to out. false = damaged frame, skipped.
    bool decode(const char *frame, size_t size, std::vector<float> &out);
    void reset();   // after a jump
    double frameMs() const { return rate_ ? 1000.0 * samples_ / rate_ : 0; }

private:
    void *h_ = nullptr;
    unsigned long rate_ = 0;
    int samples_ = 1024;     // per channel, per frame
    double phase_ = 0;       // resampler position
    float hist_[8] = {};     // last 4 stereo samples
    void resample(const float *in, int frames, int channels, std::vector<float> &out);
};

}  // namespace ml
