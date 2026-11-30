// DSP pipeline for the Moonlight audio player.
// All processing is done on raw PCM samples (float32, stereo, 48 kHz) between
// minimp3 decode and the platform AudioOut.
//
// Design rules (PS4-safe):
//  - No exceptions (-fno-exceptions).
//  - No static objects with constructors (no .init_array on PS4).
//  - No dynamic allocation inside the hot path (pre-allocate at init time).
//  - Everything in this header; implementations are inline or in dsp.cpp.
#pragma once
#include <algorithm>
#include <array>
#include <cmath>
#include <cstring>
#include <cstdint>
#include <string>
#include <vector>

namespace ml::dsp {

// ─── constants ───────────────────────────────────────────────────────────────

static constexpr int   kSampleRate    = 48000;
static constexpr int   kChannels      = 2;
static constexpr float kPi            = 3.14159265358979323846f;
static constexpr float kTwoPi         = 2.0f * kPi;

// ─── Biquad filter ───────────────────────────────────────────────────────────
// Direct Form II Transposed — numerically stable, two multiplies per sample.
// Coefficients set by the helper functions below.
struct Biquad {
    // Transfer function coefficients H(z) = (b0 + b1*z^-1 + b2*z^-2)
    //                                       / (1 + a1*z^-1 + a2*z^-2)
    float b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
    // Per-channel state (stereo)
    float s1[2] = {}, s2[2] = {};

    void reset() { s1[0]=s1[1]=s2[0]=s2[1]=0; }

    // Process one sample for channel ch (0=L,1=R).
    inline float process(float x, int ch) {
        float y = b0*x + s1[ch];
        s1[ch]  = b1*x - a1*y + s2[ch];
        s2[ch]  = b2*x - a2*y;
        return y;
    }

    // Process an interleaved stereo buffer in-place (L,R,L,R,...).
    void processBuffer(float *buf, int frames) {
        for (int i = 0; i < frames; ++i) {
            buf[2*i+0] = process(buf[2*i+0], 0);
            buf[2*i+1] = process(buf[2*i+1], 1);
        }
    }
};

// ─── Coefficient helpers ─────────────────────────────────────────────────────

// Peak (bell) EQ band.  gainDb: negative = cut, positive = boost.
// Q: bandwidth (0.5 narrow … 2.0 wide); typical: 0.707 (√2).
inline void makePeakEQ(Biquad &b, float freqHz, float gainDb, float Q,
                       float sr = kSampleRate)
{
    float A  = std::pow(10.0f, gainDb / 40.0f);
    float w0 = kTwoPi * freqHz / sr;
    float alpha = std::sin(w0) / (2.0f * Q);
    float cosw0 = std::cos(w0);
    float norm = 1.0f / (1.0f + alpha / A);
    b.b0 = (1.0f + alpha * A) * norm;
    b.b1 = (-2.0f * cosw0)   * norm;
    b.b2 = (1.0f - alpha * A) * norm;
    b.a1 = (-2.0f * cosw0)   * norm;
    b.a2 = (1.0f - alpha / A) * norm;
}

// Low-shelf.
inline void makeLowShelf(Biquad &b, float freqHz, float gainDb,
                         float sr = kSampleRate)
{
    float A  = std::pow(10.0f, gainDb / 40.0f);
    float w0 = kTwoPi * freqHz / sr;
    float cosw0 = std::cos(w0);
    float sinw0 = std::sin(w0);
    float alpha = sinw0 / 2.0f * std::sqrt((A + 1.0f/A) * (1.0f/0.9f - 1.0f) + 2.0f);
    float norm = 1.0f / ((A+1.0f) + (A-1.0f)*cosw0 + 2.0f*std::sqrt(A)*alpha);
    b.b0 =  A * ((A+1.0f) - (A-1.0f)*cosw0 + 2.0f*std::sqrt(A)*alpha) * norm;
    b.b1 =  2.0f*A*((A-1.0f) - (A+1.0f)*cosw0)                       * norm;
    b.b2 =  A * ((A+1.0f) - (A-1.0f)*cosw0 - 2.0f*std::sqrt(A)*alpha) * norm;
    b.a1 = -2.0f*((A-1.0f) + (A+1.0f)*cosw0)                          * norm;
    b.a2 =  ((A+1.0f) + (A-1.0f)*cosw0 - 2.0f*std::sqrt(A)*alpha)    * norm;
}

// High-shelf.
inline void makeHighShelf(Biquad &b, float freqHz, float gainDb,
                          float sr = kSampleRate)
{
    float A  = std::pow(10.0f, gainDb / 40.0f);
    float w0 = kTwoPi * freqHz / sr;
    float cosw0 = std::cos(w0);
    float sinw0 = std::sin(w0);
    float alpha = sinw0 / 2.0f * std::sqrt((A + 1.0f/A) * (1.0f/0.9f - 1.0f) + 2.0f);
    float norm = 1.0f / ((A+1.0f) - (A-1.0f)*cosw0 + 2.0f*std::sqrt(A)*alpha);
    b.b0 =  A * ((A+1.0f) + (A-1.0f)*cosw0 + 2.0f*std::sqrt(A)*alpha) * norm;
    b.b1 = -2.0f*A*((A-1.0f) + (A+1.0f)*cosw0)                        * norm;
    b.b2 =  A * ((A+1.0f) + (A-1.0f)*cosw0 - 2.0f*std::sqrt(A)*alpha) * norm;
    b.a1 =  2.0f*((A-1.0f) - (A+1.0f)*cosw0)                          * norm;
    b.a2 =  ((A+1.0f) - (A-1.0f)*cosw0 - 2.0f*std::sqrt(A)*alpha)    * norm;
}

// High-pass (crossfeed low-cut).
inline void makeHighPass(Biquad &b, float freqHz, float Q = 0.707f,
                         float sr = kSampleRate)
{
    float w0 = kTwoPi * freqHz / sr;
    float cosw0 = std::cos(w0);
    float alpha = std::sin(w0) / (2.0f * Q);
    float norm = 1.0f / (1.0f + alpha);
    b.b0 =  (1.0f + cosw0) / 2.0f * norm;
    b.b1 = -(1.0f + cosw0)         * norm;
    b.b2 =  (1.0f + cosw0) / 2.0f * norm;
    b.a1 = -2.0f * cosw0           * norm;
    b.a2 =  (1.0f - alpha)         * norm;
}

// ─── EQ band descriptor ──────────────────────────────────────────────────────

enum class BandType { LowShelf, Peak, HighShelf };

struct EQBand {
    BandType type    = BandType::Peak;
    float    freqHz  = 1000.0f;
    float    gainDb  = 0.0f;
    float    Q       = 0.707f;
    bool     enabled = true;
};

// ─── Parametric Equalizer ────────────────────────────────────────────────────
// 10-band parametric EQ; bands can be individually enabled/disabled.
// Default preset: flat (all gains 0).
//
// Preset centre frequencies follow the ISO 1/3-octave standard:
//   31, 63, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz

class ParametricEQ {
public:
    static constexpr int kBands = 10;

    // Built-in preset names.
    static constexpr const char *kPresetFlat       = "Flat";
    static constexpr const char *kPresetBassBoost  = "Bass Boost";
    static constexpr const char *kPresetVocal      = "Vocal";
    static constexpr const char *kPresetClassical  = "Classical";
    static constexpr const char *kPresetElectronic = "Electronic";
    static constexpr const char *kPresetRock       = "Rock";
    static constexpr const char *kPresetJazz       = "Jazz";

    ParametricEQ() { reset(); }

    // Set all gains to 0.
    void reset();

    // Apply a named preset.  Returns false if unknown.
    bool applyPreset(const std::string &name);

    // Per-band control.
    void setBand(int idx, float freqHz, float gainDb, float Q = 0.707f,
                 BandType type = BandType::Peak);
    void setBandGain(int idx, float gainDb);
    void enableBand(int idx, bool on);
    const EQBand &band(int idx) const { return bands_[idx]; }

    // Pre-amplification (dB), applied before the bands.  Clamps to [-12, +12].
    void setPreamp(float db);
    float preamp() const { return preampDb_; }

    // Whether any band deviates from 0 dB gain (or preamp != 0).
    bool isFlat() const;

    // Process an interleaved float stereo buffer.
    void processBuffer(float *buf, int frames);

    // Enabled / disabled (bypass).
    void enable(bool on) { enabled_ = on; }
    bool enabled() const { return enabled_; }

private:
    EQBand  bands_[kBands];
    Biquad  filters_[kBands];
    float   preampDb_ = 0.0f;
    bool    enabled_  = true;
    bool    dirty_    = true;   // filters need recomputation

    void recompute();
};

// ─── Volume normalisation ────────────────────────────────────────────────────
// Simple RMS-based gain stage + peak limiter.  Prevents clipping artifacts
// when EQ or crossfeed boosts the signal.
class PeakLimiter {
public:
    // threshold: level above which the limiter engages (0..1).
    // attackMs / releaseMs: time constants in milliseconds.
    explicit PeakLimiter(float threshold = 0.95f,
                         float attackMs  = 1.0f,
                         float releaseMs = 100.0f,
                         float sr        = kSampleRate);

    void processBuffer(float *buf, int frames);
    void reset();

private:
    float threshold_, attackCoef_, releaseCoef_;
    float envelope_ = 0.0f;
};

// ─── Crossfeed (headphone stereo widening/narrowing) ─────────────────────────
// Blends a band-pass filtered copy of each channel into the other, simulating
// the inter-aural crosstalk of loudspeaker listening.
// Intensity 0 = off (bypass); 1 = maximum crossfeed (nearly mono mid).
class Crossfeed {
public:
    Crossfeed();

    // 0.0 (off) … 1.0 (maximum).  Default: 0.3 (Bauer / BS2B "low" preset).
    void setIntensity(float v);
    float intensity() const { return intensity_; }

    void processBuffer(float *buf, int frames);
    void enable(bool on) { enabled_ = on; }
    bool enabled() const { return enabled_; }
    void reset();

private:
    float    intensity_ = 0.0f;
    bool     enabled_   = false;
    Biquad   lpf_[2];        // low-pass for the cross-feed path
    float    xLevel_  = 0.0f; // mix coefficient (0..0.45)
};

// ─── Volume fade ─────────────────────────────────────────────────────────────
// Linear fade-in / fade-out applied per-buffer.  Used for:
//   - pause/resume fade  (short: 20–50 ms)
//   - track-change fade  (medium: 200–500 ms)
//   - crossfade          (up to 8 s)
class VolumeFade {
public:
    enum class Direction { None, FadeIn, FadeOut };

    // Set the duration and direction; call before the buffer that should fade.
    void start(Direction dir, float durationMs, float sr = kSampleRate);

    // Returns true while still fading.
    bool active() const { return dir_ != Direction::None; }
    Direction direction() const { return dir_; }

    // Apply gain ramp to an interleaved stereo buffer.
    // gainOut: current gain after the buffer (for chaining).
    void processBuffer(float *buf, int frames);

    float currentGain() const { return gain_; }
    void  setGain(float g)    { gain_ = g; }

private:
    Direction dir_    = Direction::None;
    float     gain_   = 1.0f;    // current instantaneous gain
    float     step_   = 0.0f;    // gain change per sample
    int       remain_ = 0;       // samples left in the fade
};

// ─── Full DSP chain ───────────────────────────────────────────────────────────
// Applies all effects in order:
//   preamp → EQ → crossfeed → peak limiter → volume fade
//
// The chain is designed to be inserted into the AudioPlayer's decode→output
// pipeline.  Call processBuffer() on the decoded PCM block before writing to
// AudioOut.
class DspChain {
public:
    DspChain()  = default;

    // Accessors for each module (configure before/between calls).
    ParametricEQ &eq()          { return eq_; }
    Crossfeed    &crossfeed()   { return crossfeed_; }
    PeakLimiter  &limiter()     { return limiter_; }
    VolumeFade   &fade()        { return fade_; }

    const ParametricEQ &eq()       const { return eq_; }
    const Crossfeed    &crossfeed()const { return crossfeed_; }

    // Master volume scale (0.0 … 1.0).  Applied after the limiter.
    void  setMasterVolume(float v) { masterVolume_ = std::clamp(v, 0.0f, 1.0f); }
    float masterVolume()    const  { return masterVolume_; }

    // Process one buffer.  buf is interleaved float stereo, modified in-place.
    void processBuffer(float *buf, int frames);

    // Reset all state (call when switching tracks to avoid clicks).
    void reset();

private:
    ParametricEQ eq_;
    Crossfeed    crossfeed_;
    PeakLimiter  limiter_;
    VolumeFade   fade_;
    float        masterVolume_ = 1.0f;
};

// ─── Crossfade coordinator ───────────────────────────────────────────────────
// Manages the transition between two DspChain instances: the outgoing track
// fades out while the incoming track fades in.  Both chains share the same
// output buffer (summed).
//
// Usage (called from the audio thread):
//   1. start(durationMs) — begins a crossfade.
//   2. Each tick: mixInto(outBuf, outFrames, inBuf, inFrames) — mixes both.
//   3. done() — true when the fade is complete.
class CrossfadeCoordinator {
public:
    // durationMs: total crossfade duration (100 … 8000 ms).
    void start(float durationMs, float sr = kSampleRate);
    bool done() const;

    // Mix outgoing (fading out) + incoming (fading in) into result[].
    // outBuf, inBuf: interleaved float stereo, 'frames' long.
    // result: pre-allocated buffer of at least frames*2 floats.
    void mix(const float *outBuf, const float *inBuf,
             float *result, int frames);

private:
    float fadeOutGain_ = 1.0f;
    float fadeInGain_  = 0.0f;
    float stepPerSample_ = 0.0f;
    int   samplesLeft_   = 0;
    bool  active_        = false;
};

// ─── Delay / Echo ────────────────────────────────────────────────────────────
// Simple stereo delay line.  Mono delay fed into both channels, or ping-pong.
// Max delay: 2 seconds.  Operates at kSampleRate.
class DelayEffect {
public:
    static constexpr int kMaxDelaySamples = kSampleRate * 2;  // 2 s

    DelayEffect();
    // delayMs: 1 … 2000 ms.  feedback: 0.0 (no echo) … 0.95 (long echo).
    // wet: 0.0 (dry) … 1.0 (all wet).  pingPong: alternate L/R.
    void setParams(float delayMs, float feedback, float wet, bool pingPong = false);
    void processBuffer(float *buf, int frames);
    void enable(bool on) { enabled_ = on; }
    bool enabled() const { return enabled_; }
    void reset();

private:
    float buffer_[kMaxDelaySamples * 2]{};  // stereo circular buffer
    int   writePos_ = 0;
    int   delaySamples_ = 24000;  // 500 ms default
    float feedback_ = 0.3f;
    float wet_      = 0.3f;
    bool  pingPong_ = false;
    bool  enabled_  = false;
};

// ─── Reverb (Schroeder / Freeverb simplified) ─────────────────────────────────
// 4 comb filters + 2 all-pass per channel — classic plate/room reverb.
class Reverb {
public:
    static constexpr int kNumCombs   = 4;
    static constexpr int kNumAllPass = 2;
    // Max comb length: ~100 ms at 48 kHz
    static constexpr int kMaxCombLen  = 4800;
    static constexpr int kMaxApLen    = 1200;

    Reverb();
    // roomSize: 0.0 (small) … 1.0 (large).  damp: 0.0 (bright) … 1.0 (dark).
    // wet: 0.0 (dry) … 1.0 (all wet).
    void setParams(float roomSize, float damp, float wet);
    void processBuffer(float *buf, int frames);
    void enable(bool on) { enabled_ = on; }
    bool enabled() const { return enabled_; }
    void reset();

private:
    // Comb filter
    struct Comb {
        float buf[kMaxCombLen]{};
        int   len = 1557;
        int   pos = 0;
        float feedback = 0.84f;
        float damp     = 0.2f;
        float store    = 0.0f;
        float process(float in);
    };
    // All-pass filter
    struct AllPass {
        float buf[kMaxApLen]{};
        int   len = 556;
        int   pos = 0;
        float process(float in);
    };

    Comb    combs_[2][kNumCombs];    // [channel][comb]
    AllPass allpass_[2][kNumAllPass];
    float   wet_      = 0.3f;
    float   roomSize_ = 0.5f;
    float   damp_     = 0.5f;
    bool    enabled_  = false;

    void rebuild();
};

// ─── Flanger ─────────────────────────────────────────────────────────────────
// Modulated short delay (0.1–15 ms), LFO-driven.
class Flanger {
public:
    static constexpr int kMaxDelaySamples = 1024;  // ~21 ms at 48 kHz

    Flanger();
    // rate: LFO Hz (0.05 … 5).  depth: modulation depth (0.0 … 1.0).
    // feedback: 0.0 … 0.9.  wet: 0.0 … 1.0.
    void setParams(float rateHz, float depth, float feedback, float wet);
    void processBuffer(float *buf, int frames);
    void enable(bool on) { enabled_ = on; }
    bool enabled() const { return enabled_; }
    void reset();

private:
    float buffer_[2][kMaxDelaySamples]{};  // per channel
    int   writePos_  = 0;
    float lfoPhase_  = 0.0f;
    float lfoStep_   = 0.0f;
    float depth_     = 0.5f;
    float feedback_  = 0.5f;
    float wet_       = 0.5f;
    bool  enabled_   = false;
};

// ─── Phaser ──────────────────────────────────────────────────────────────────
// 4-stage all-pass phaser with LFO modulation.
class Phaser {
public:
    Phaser();
    // rate: LFO Hz (0.05 … 5).  depth: 0.0 … 1.0.  wet: 0.0 … 1.0.
    void setParams(float rateHz, float depth, float wet);
    void processBuffer(float *buf, int frames);
    void enable(bool on) { enabled_ = on; }
    bool enabled() const { return enabled_; }
    void reset();

private:
    static constexpr int kStages = 4;
    float z_[2][kStages]{};   // all-pass state per channel
    float lfoPhase_ = 0.0f;
    float lfoStep_  = 0.0f;
    float depth_    = 0.5f;
    float wet_      = 0.5f;
    bool  enabled_  = false;
};

// ─── Stereo Widener ──────────────────────────────────────────────────────────
// Mid-side processing: M = (L+R)/2, S = (L-R)/2.
// width > 1 boosts S (wider), width < 1 narrows toward mono.
class StereoWidener {
public:
    // width: 0.0 (mono) … 1.0 (original) … 2.0 (extra wide).
    void setWidth(float w) { width_ = std::clamp(w, 0.0f, 2.0f); }
    float width() const { return width_; }
    void processBuffer(float *buf, int frames);
    void enable(bool on) { enabled_ = on; }
    bool enabled() const { return enabled_; }

private:
    float width_   = 1.0f;
    bool  enabled_ = false;
};

// ─── EffectsChain ─────────────────────────────────────────────────────────────
// Optional FX chain inserted between DspChain and the audio output.
// Order: delay → reverb → flanger → phaser → widener.
class EffectsChain {
public:
    DelayEffect    &delay()   { return delay_;   }
    Reverb         &reverb()  { return reverb_;  }
    Flanger        &flanger() { return flanger_; }
    Phaser         &phaser()  { return phaser_;  }
    StereoWidener  &widener() { return widener_; }

    void processBuffer(float *buf, int frames);
    void reset();

private:
    DelayEffect   delay_;
    Reverb        reverb_;
    Flanger       flanger_;
    Phaser        phaser_;
    StereoWidener widener_;
};

} // namespace ml::dsp
