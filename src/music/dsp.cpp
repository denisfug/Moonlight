// DSP pipeline — implementations.
// See dsp.hpp for the full design description.
#include "music/dsp.hpp"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace ml::dsp {

// ─── ParametricEQ ────────────────────────────────────────────────────────────

static const float kDefaultFreqs[ParametricEQ::kBands] = {
    31.0f, 63.0f, 125.0f, 250.0f, 500.0f,
    1000.0f, 2000.0f, 4000.0f, 8000.0f, 16000.0f
};

void ParametricEQ::reset()
{
    for (int i = 0; i < kBands; ++i) {
        bands_[i].freqHz  = kDefaultFreqs[i];
        bands_[i].gainDb  = 0.0f;
        bands_[i].Q       = 0.707f;
        bands_[i].enabled = true;
        bands_[i].type    = (i == 0)
                              ? BandType::LowShelf
                              : (i == kBands-1 ? BandType::HighShelf : BandType::Peak);
        filters_[i].reset();
    }
    preampDb_ = 0.0f;
    dirty_    = true;
}

struct PresetBand { float freq, gain, Q; BandType type; };

static bool applyBuiltinPreset(ParametricEQ &eq, const std::string &name)
{
    // Each preset: 10 bands (freq already set by reset(); only gain matters here).
    static const struct { const char *name; float gains[10]; } kPresets[] = {
        { ParametricEQ::kPresetFlat,
          { 0,0,0,0,0,0,0,0,0,0 } },
        { ParametricEQ::kPresetBassBoost,
          { 6,5,4,2,0,0,0,0,0,0 } },
        { ParametricEQ::kPresetVocal,
          { -2,-2,-2,0,3,4,4,2,0,-1 } },
        { ParametricEQ::kPresetClassical,
          { 0,0,0,0,0,0,-2,-2,-2,-4 } },
        { ParametricEQ::kPresetElectronic,
          { 4,3,0,-2,0,2,0,0,2,3 } },
        { ParametricEQ::kPresetRock,
          { 5,4,3,1,-1,0,0,1,3,4 } },
        { ParametricEQ::kPresetJazz,
          { 4,3,2,0,-1,-1,0,1,2,3 } },
    };

    for (auto &p : kPresets) {
        if (p.name == name) {
            for (int i = 0; i < ParametricEQ::kBands; ++i)
                eq.setBandGain(i, p.gains[i]);
            return true;
        }
    }
    return false;
}

bool ParametricEQ::applyPreset(const std::string &name)
{
    reset();
    return applyBuiltinPreset(*this, name);
}

void ParametricEQ::setBand(int idx, float freqHz, float gainDb, float Q, BandType type)
{
    if (idx < 0 || idx >= kBands) return;
    bands_[idx].freqHz = freqHz;
    bands_[idx].gainDb = gainDb;
    bands_[idx].Q      = Q;
    bands_[idx].type   = type;
    dirty_ = true;
}

void ParametricEQ::setBandGain(int idx, float gainDb)
{
    if (idx < 0 || idx >= kBands) return;
    bands_[idx].gainDb = gainDb;
    dirty_ = true;
}

void ParametricEQ::enableBand(int idx, bool on)
{
    if (idx < 0 || idx >= kBands) return;
    bands_[idx].enabled = on;
    dirty_ = true;
}

void ParametricEQ::setPreamp(float db)
{
    preampDb_ = std::clamp(db, -12.0f, 12.0f);
}

bool ParametricEQ::isFlat() const
{
    if (preampDb_ != 0.0f) return false;
    for (int i = 0; i < kBands; ++i)
        if (bands_[i].enabled && bands_[i].gainDb != 0.0f) return false;
    return true;
}

void ParametricEQ::recompute()
{
    for (int i = 0; i < kBands; ++i) {
        const EQBand &b = bands_[i];
        switch (b.type) {
        case BandType::LowShelf:
            makeLowShelf(filters_[i], b.freqHz, b.gainDb);
            break;
        case BandType::HighShelf:
            makeHighShelf(filters_[i], b.freqHz, b.gainDb);
            break;
        case BandType::Peak:
        default:
            makePeakEQ(filters_[i], b.freqHz, b.gainDb, b.Q);
            break;
        }
        filters_[i].reset();
    }
    dirty_ = false;
}

void ParametricEQ::processBuffer(float *buf, int frames)
{
    if (!enabled_ || isFlat()) return;
    if (dirty_) recompute();

    // Preamp
    if (preampDb_ != 0.0f) {
        float gain = std::pow(10.0f, preampDb_ / 20.0f);
        for (int i = 0; i < frames * kChannels; ++i)
            buf[i] *= gain;
    }

    // Bands
    for (int i = 0; i < kBands; ++i)
        if (bands_[i].enabled && bands_[i].gainDb != 0.0f)
            filters_[i].processBuffer(buf, frames);
}

// ─── PeakLimiter ─────────────────────────────────────────────────────────────

PeakLimiter::PeakLimiter(float threshold, float attackMs, float releaseMs, float sr)
    : threshold_(threshold)
{
    attackCoef_  = std::exp(-1.0f / (attackMs  * 0.001f * sr));
    releaseCoef_ = std::exp(-1.0f / (releaseMs * 0.001f * sr));
}

void PeakLimiter::reset()
{
    envelope_ = 0.0f;
}

void PeakLimiter::processBuffer(float *buf, int frames)
{
    for (int i = 0; i < frames; ++i) {
        float L = buf[2*i+0];
        float R = buf[2*i+1];
        float peak = std::max(std::abs(L), std::abs(R));

        // Envelope follower
        float coef = (peak > envelope_) ? attackCoef_ : releaseCoef_;
        envelope_  = peak + coef * (envelope_ - peak);

        if (envelope_ > threshold_) {
            float gain = threshold_ / envelope_;
            buf[2*i+0] *= gain;
            buf[2*i+1] *= gain;
        }
    }
}

// ─── Crossfeed ───────────────────────────────────────────────────────────────

Crossfeed::Crossfeed()
{
    setIntensity(0.0f);
}

void Crossfeed::setIntensity(float v)
{
    intensity_ = std::clamp(v, 0.0f, 1.0f);
    // Crossfeed cutoff: 700 Hz (classic Bauer / BS2B approach).
    // Cross-feed level: 0 → 0, 1 → 0.45 (maximum useful before it sounds mono).
    xLevel_ = intensity_ * 0.45f;

    // Rebuild low-pass filters (one per channel).
    float fc = 700.0f;
    for (int ch = 0; ch < 2; ++ch) {
        float w0  = kTwoPi * fc / kSampleRate;
        float alpha = std::sin(w0) / (2.0f * 0.5f); // Q=0.5 for gentle slope
        float cosw = std::cos(w0);
        float norm = 1.0f / (1.0f + alpha);
        lpf_[ch].b0 = (1.0f - cosw) / 2.0f * norm;
        lpf_[ch].b1 = (1.0f - cosw)         * norm;
        lpf_[ch].b2 = (1.0f - cosw) / 2.0f * norm;
        lpf_[ch].a1 = -2.0f * cosw           * norm;
        lpf_[ch].a2 = (1.0f - alpha)         * norm;
        lpf_[ch].reset();
    }
}

void Crossfeed::reset()
{
    lpf_[0].reset();
    lpf_[1].reset();
}

void Crossfeed::processBuffer(float *buf, int frames)
{
    if (!enabled_ || intensity_ <= 0.001f) return;

    float xLvl  = xLevel_;
    float dLvl  = 1.0f - xLvl; // direct level (slight attenuation to conserve power)

    for (int i = 0; i < frames; ++i) {
        float L  = buf[2*i+0];
        float R  = buf[2*i+1];
        float xL = lpf_[0].process(L, 0); // low-passed L → feeds into R
        float xR = lpf_[1].process(R, 1); // low-passed R → feeds into L
        buf[2*i+0] = dLvl * L + xLvl * xR;
        buf[2*i+1] = dLvl * R + xLvl * xL;
    }
}

// ─── VolumeFade ──────────────────────────────────────────────────────────────

void VolumeFade::start(Direction dir, float durationMs, float sr)
{
    int samples = static_cast<int>(durationMs * 0.001f * sr);
    if (samples <= 0) {
        // Instant
        gain_  = (dir == Direction::FadeOut) ? 0.0f : 1.0f;
        dir_   = Direction::None;
        step_  = 0.0f;
        remain_= 0;
        return;
    }
    dir_    = dir;
    remain_ = samples;
    if (dir == Direction::FadeIn) {
        gain_ = 0.0f;
        step_ = 1.0f / static_cast<float>(samples);
    } else {
        gain_ = 1.0f;
        step_ = -1.0f / static_cast<float>(samples);
    }
}

void VolumeFade::processBuffer(float *buf, int frames)
{
    if (dir_ == Direction::None) {
        if (gain_ != 1.0f) {
            for (int i = 0; i < frames * kChannels; ++i)
                buf[i] *= gain_;
        }
        return;
    }

    int process = std::min(frames, remain_);
    for (int i = 0; i < process; ++i) {
        gain_ = std::clamp(gain_ + step_, 0.0f, 1.0f);
        buf[2*i+0] *= gain_;
        buf[2*i+1] *= gain_;
    }
    remain_ -= process;

    if (remain_ <= 0) {
        // Snap to target
        gain_ = (dir_ == Direction::FadeIn) ? 1.0f : 0.0f;
        dir_  = Direction::None;
        step_ = 0.0f;

        // Apply final gain to the rest of the buffer (if any)
        if (process < frames && gain_ != 1.0f) {
            for (int i = process; i < frames; ++i) {
                buf[2*i+0] *= gain_;
                buf[2*i+1] *= gain_;
            }
        }
    }
}

// ─── DspChain ────────────────────────────────────────────────────────────────

void DspChain::processBuffer(float *buf, int frames)
{
    eq_.processBuffer(buf, frames);
    crossfeed_.processBuffer(buf, frames);
    limiter_.processBuffer(buf, frames);
    fade_.processBuffer(buf, frames);

    if (masterVolume_ != 1.0f) {
        int n = frames * kChannels;
        for (int i = 0; i < n; ++i)
            buf[i] *= masterVolume_;
    }
}

void DspChain::reset()
{
    eq_.reset();
    crossfeed_.reset();
    limiter_.reset();
    // Don't reset the fade — it may be in the middle of a pause-fade.
}

// ─── CrossfadeCoordinator ────────────────────────────────────────────────────

void CrossfadeCoordinator::start(float durationMs, float sr)
{
    int samples    = static_cast<int>(durationMs * 0.001f * sr);
    samplesLeft_   = std::max(samples, 1);
    stepPerSample_ = 1.0f / static_cast<float>(samplesLeft_);
    fadeOutGain_   = 1.0f;
    fadeInGain_    = 0.0f;
    active_        = true;
}

bool CrossfadeCoordinator::done() const
{
    return !active_;
}

void CrossfadeCoordinator::mix(const float *outBuf, const float *inBuf,
                               float *result, int frames)
{
    for (int i = 0; i < frames; ++i) {
        if (active_ && samplesLeft_ > 0) {
            fadeOutGain_ = std::clamp(fadeOutGain_ - stepPerSample_, 0.0f, 1.0f);
            fadeInGain_  = std::clamp(fadeInGain_  + stepPerSample_, 0.0f, 1.0f);
            --samplesLeft_;
            if (samplesLeft_ <= 0) active_ = false;
        }
        // Equal-power crossfade using sin/cos approximated with the linear ramp
        // (good enough; true equal-power needs sqrt which is costly per-sample).
        result[2*i+0] = outBuf[2*i+0]*fadeOutGain_ + inBuf[2*i+0]*fadeInGain_;
        result[2*i+1] = outBuf[2*i+1]*fadeOutGain_ + inBuf[2*i+1]*fadeInGain_;
    }
}

// ─── DelayEffect ─────────────────────────────────────────────────────────────

DelayEffect::DelayEffect()
{
    std::memset(buffer_, 0, sizeof(buffer_));
}

void DelayEffect::setParams(float delayMs, float feedback, float wet, bool pingPong)
{
    int d = static_cast<int>(delayMs * 0.001f * kSampleRate);
    delaySamples_ = std::clamp(d, 1, kMaxDelaySamples - 1);
    feedback_ = std::clamp(feedback, 0.0f, 0.95f);
    wet_      = std::clamp(wet,      0.0f, 1.0f);
    pingPong_ = pingPong;
}

void DelayEffect::reset()
{
    std::memset(buffer_, 0, sizeof(buffer_));
    writePos_ = 0;
}

void DelayEffect::processBuffer(float *buf, int frames)
{
    if (!enabled_) return;
    for (int i = 0; i < frames; ++i) {
        float L = buf[2*i+0];
        float R = buf[2*i+1];
        int readPos = (writePos_ - delaySamples_ * 2 + kMaxDelaySamples * 2) % (kMaxDelaySamples * 2);
        // Ensure readPos is even (stereo alignment)
        readPos &= ~1;
        float dL = buffer_[readPos + 0];
        float dR = buffer_[readPos + 1];
        if (pingPong_) {
            buffer_[writePos_ + 0] = L + feedback_ * dR;
            buffer_[writePos_ + 1] = R + feedback_ * dL;
        } else {
            float mix = (dL + dR) * 0.5f;
            buffer_[writePos_ + 0] = L + feedback_ * mix;
            buffer_[writePos_ + 1] = R + feedback_ * mix;
        }
        buf[2*i+0] = L * (1.0f - wet_) + dL * wet_;
        buf[2*i+1] = R * (1.0f - wet_) + dR * wet_;
        writePos_ = (writePos_ + 2) % (kMaxDelaySamples * 2);
    }
}

// ─── Reverb ──────────────────────────────────────────────────────────────────

static const int kCombLengths[2][Reverb::kNumCombs] = {
    {1557, 1617, 1491, 1422},  // channel 0
    {1617, 1557, 1422, 1491},  // channel 1 (slightly offset for stereo spread)
};
static const int kApLengths[Reverb::kNumAllPass] = {556, 441};

Reverb::Reverb()
{
    for (int ch = 0; ch < 2; ++ch) {
        for (int c = 0; c < kNumCombs; ++c)
            combs_[ch][c].len = kCombLengths[ch][c];
        for (int a = 0; a < kNumAllPass; ++a)
            allpass_[ch][a].len = kApLengths[a];
    }
    rebuild();
}

float Reverb::Comb::process(float in)
{
    float out = buf[pos];
    store = out * (1.0f - damp) + store * damp;
    buf[pos] = in + store * feedback;
    if (++pos >= len) pos = 0;
    return out;
}

float Reverb::AllPass::process(float in)
{
    float bufOut = buf[pos];
    buf[pos] = in + bufOut * 0.5f;
    if (++pos >= len) pos = 0;
    return bufOut - in;
}

void Reverb::rebuild()
{
    for (int ch = 0; ch < 2; ++ch) {
        for (int c = 0; c < kNumCombs; ++c) {
            combs_[ch][c].feedback = roomSize_;
            combs_[ch][c].damp     = damp_;
        }
    }
}

void Reverb::setParams(float roomSize, float damp, float wet)
{
    roomSize_ = std::clamp(roomSize, 0.0f, 1.0f) * 0.28f + 0.7f; // 0.7 … 0.98
    damp_     = std::clamp(damp,     0.0f, 1.0f);
    wet_      = std::clamp(wet,      0.0f, 1.0f);
    rebuild();
}

void Reverb::reset()
{
    for (int ch = 0; ch < 2; ++ch) {
        for (int c = 0; c < kNumCombs; ++c)
            std::memset(combs_[ch][c].buf, 0, sizeof(combs_[ch][c].buf));
        for (int a = 0; a < kNumAllPass; ++a)
            std::memset(allpass_[ch][a].buf, 0, sizeof(allpass_[ch][a].buf));
    }
}

void Reverb::processBuffer(float *buf, int frames)
{
    if (!enabled_) return;
    for (int i = 0; i < frames; ++i) {
        for (int ch = 0; ch < 2; ++ch) {
            float in  = buf[2*i + ch];
            float out = 0.0f;
            for (int c = 0; c < kNumCombs; ++c)
                out += combs_[ch][c].process(in);
            for (int a = 0; a < kNumAllPass; ++a)
                out = allpass_[ch][a].process(out);
            buf[2*i + ch] = in * (1.0f - wet_) + out * wet_ * 0.015f;
        }
    }
}

// ─── Flanger ─────────────────────────────────────────────────────────────────

Flanger::Flanger()
{
    std::memset(buffer_, 0, sizeof(buffer_));
    setParams(0.5f, 0.5f, 0.5f, 0.5f);
}

void Flanger::setParams(float rateHz, float depth, float feedback, float wet)
{
    lfoStep_  = kTwoPi * std::clamp(rateHz, 0.05f, 5.0f) / kSampleRate;
    depth_    = std::clamp(depth,    0.0f, 1.0f);
    feedback_ = std::clamp(feedback, 0.0f, 0.9f);
    wet_      = std::clamp(wet,      0.0f, 1.0f);
}

void Flanger::reset()
{
    std::memset(buffer_, 0, sizeof(buffer_));
    writePos_ = 0;
    lfoPhase_ = 0.0f;
}

void Flanger::processBuffer(float *buf, int frames)
{
    if (!enabled_) return;
    for (int i = 0; i < frames; ++i) {
        // LFO → modulated delay 0.5 … 7.5 ms
        float lfo = 0.5f + 0.5f * std::sin(lfoPhase_);
        lfoPhase_ += lfoStep_;
        if (lfoPhase_ > kTwoPi) lfoPhase_ -= kTwoPi;

        int maxOffset = static_cast<int>(depth_ * (kMaxDelaySamples - 2));
        int offset    = std::max(1, static_cast<int>(lfo * maxOffset));

        for (int ch = 0; ch < 2; ++ch) {
            float dry = buf[2*i + ch];
            int r = (writePos_ - offset + kMaxDelaySamples) % kMaxDelaySamples;
            float delayed = buffer_[ch][r];
            buffer_[ch][writePos_] = dry + delayed * feedback_;
            buf[2*i + ch] = dry * (1.0f - wet_) + delayed * wet_;
        }
        writePos_ = (writePos_ + 1) % kMaxDelaySamples;
    }
}

// ─── Phaser ──────────────────────────────────────────────────────────────────

Phaser::Phaser()
{
    std::memset(z_, 0, sizeof(z_));
    setParams(0.5f, 0.7f, 0.5f);
}

void Phaser::setParams(float rateHz, float depth, float wet)
{
    lfoStep_ = kTwoPi * std::clamp(rateHz, 0.05f, 5.0f) / kSampleRate;
    depth_   = std::clamp(depth, 0.0f, 1.0f);
    wet_     = std::clamp(wet,   0.0f, 1.0f);
}

void Phaser::reset()
{
    std::memset(z_, 0, sizeof(z_));
    lfoPhase_ = 0.0f;
}

void Phaser::processBuffer(float *buf, int frames)
{
    if (!enabled_) return;
    for (int i = 0; i < frames; ++i) {
        float lfo = 0.5f + 0.5f * std::sin(lfoPhase_);
        lfoPhase_ += lfoStep_;
        if (lfoPhase_ > kTwoPi) lfoPhase_ -= kTwoPi;
        // All-pass coefficient: sweeps between 0.1 and 0.9
        float a = 0.1f + depth_ * 0.8f * lfo;
        for (int ch = 0; ch < 2; ++ch) {
            float x = buf[2*i + ch];
            // 4-stage first-order all-pass: y = -a*x + z; z = x + a*y
            for (int s = 0; s < kStages; ++s) {
                float y  = -a * x + z_[ch][s];
                z_[ch][s] = x + a * y;
                x = y;
            }
            buf[2*i + ch] = buf[2*i + ch] * (1.0f - wet_) + x * wet_;
        }
    }
}

// ─── StereoWidener ───────────────────────────────────────────────────────────

void StereoWidener::processBuffer(float *buf, int frames)
{
    if (!enabled_ || width_ == 1.0f) return;
    for (int i = 0; i < frames; ++i) {
        float L = buf[2*i+0];
        float R = buf[2*i+1];
        float M = (L + R) * 0.5f;
        float S = (L - R) * 0.5f * width_;
        buf[2*i+0] = M + S;
        buf[2*i+1] = M - S;
    }
}

// ─── EffectsChain ─────────────────────────────────────────────────────────────

void EffectsChain::processBuffer(float *buf, int frames)
{
    delay_.processBuffer(buf, frames);
    reverb_.processBuffer(buf, frames);
    flanger_.processBuffer(buf, frames);
    phaser_.processBuffer(buf, frames);
    widener_.processBuffer(buf, frames);
}

void EffectsChain::reset()
{
    delay_.reset();
    reverb_.reset();
    flanger_.reset();
    phaser_.reset();
}

} // namespace ml::dsp
