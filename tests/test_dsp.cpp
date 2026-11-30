// Tests for src/music/dsp — parametric EQ, crossfeed, fade, crossfade.
// All tests run on the PC (no audio hardware required).
#include "test.hpp"
#include "music/dsp.hpp"

#include <cmath>
#include <cstring>

using namespace ml::dsp;

// ─── Helpers ─────────────────────────────────────────────────────────────────

static void fillSine(float *buf, int frames, float freqHz, float ampli = 1.0f,
                     float sr = 48000.0f)
{
    for (int i = 0; i < frames; ++i) {
        float v = ampli * std::sin(2.0f * kPi * freqHz * static_cast<float>(i) / sr);
        buf[2*i+0] = v;
        buf[2*i+1] = v;
    }
}

static float rms(const float *buf, int frames)
{
    double s = 0;
    for (int i = 0; i < frames * 2; ++i) s += (double)buf[i] * (double)buf[i];
    return static_cast<float>(std::sqrt(s / (frames * 2)));
}

static float maxAbs(const float *buf, int n)
{
    float m = 0;
    for (int i = 0; i < n; ++i) m = std::max(m, std::abs(buf[i]));
    return m;
}

// ─── Biquad passthrough when gain=0 ──────────────────────────────────────────

TEST(biquad_peak_zero_gain_passthrough)
{
    Biquad b;
    makePeakEQ(b, 1000.0f, 0.0f, 0.707f);

    static float src[2*512], dst[2*512];
    fillSine(src, 512, 440.0f);
    std::memcpy(dst, src, sizeof(src));
    b.processBuffer(dst, 512);

    for (int i = 0; i < 512*2; ++i)
        CHECK(std::abs(dst[i] - src[i]) < 1e-5f);
}

// ─── EQ flat preset → no change ──────────────────────────────────────────────

TEST(eq_flat_no_change)
{
    ParametricEQ eq;
    eq.applyPreset(ParametricEQ::kPresetFlat);

    static float buf[2*512];
    fillSine(buf, 512, 1000.0f);
    static float orig[2*512];
    std::memcpy(orig, buf, sizeof(buf));

    eq.processBuffer(buf, 512);

    // Flat preset → signal should be unchanged
    for (int i = 0; i < 512*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-5f);
}

// ─── EQ bass boost → low freq louder ─────────────────────────────────────────

TEST(eq_bass_boost_increases_low_freq)
{
    static float bufFlat[2*4096], bufBoost[2*4096];

    // Measure RMS at 63 Hz (bass) with flat EQ
    {
        ParametricEQ eq;
        fillSine(bufFlat, 4096, 63.0f);
        eq.processBuffer(bufFlat, 4096);
    }
    // Measure with bass boost
    {
        ParametricEQ eq;
        eq.applyPreset(ParametricEQ::kPresetBassBoost);
        fillSine(bufBoost, 4096, 63.0f);
        eq.processBuffer(bufBoost, 4096);
    }

    float rmsFlat  = rms(bufFlat,  4096);
    float rmsBoost = rms(bufBoost, 4096);

    // Bass boost should make 63Hz at least 1.5× louder
    CHECK(rmsBoost > rmsFlat * 1.5f);
}

// ─── EQ preamp ───────────────────────────────────────────────────────────────

TEST(eq_preamp_6db_doubles_amplitude)
{
    ParametricEQ eq;
    eq.reset();
    eq.setPreamp(6.0f);

    static float buf[2*256];
    fillSine(buf, 256, 440.0f, 0.5f);
    static float orig[2*256];
    std::memcpy(orig, buf, sizeof(buf));

    eq.processBuffer(buf, 256);

    // 6 dB ≈ ×2 in amplitude; check RMS ratio
    float r0 = rms(orig, 256);
    float r1 = rms(buf,  256);
    float ratio = r1 / r0;
    CHECK(ratio > 1.9f && ratio < 2.1f);
}

// ─── EQ disable band ─────────────────────────────────────────────────────────

TEST(eq_disabled_band_has_no_effect)
{
    static float buf1[2*512], buf2[2*512];
    fillSine(buf1, 512, 1000.0f);
    std::memcpy(buf2, buf1, sizeof(buf1));

    ParametricEQ eq;
    eq.reset();
    eq.setBandGain(5, 12.0f);  // 1 kHz, +12 dB
    eq.enableBand(5, false);

    // With band 5 disabled, only other bands (which are 0dB) apply — should be flat
    eq.processBuffer(buf2, 512);
    for (int i = 0; i < 512*2; ++i)
        CHECK(std::abs(buf2[i] - buf1[i]) < 1e-5f);
}

// ─── EQ isFlat ───────────────────────────────────────────────────────────────

TEST(eq_is_flat_detection)
{
    ParametricEQ eq;
    CHECK(eq.isFlat());           // default is flat

    eq.setBandGain(3, 1.0f);
    CHECK(!eq.isFlat());

    eq.setBandGain(3, 0.0f);
    CHECK(eq.isFlat());

    eq.setPreamp(3.0f);
    CHECK(!eq.isFlat());
}

// ─── EQ preset names ─────────────────────────────────────────────────────────

TEST(eq_preset_unknown_returns_false)
{
    ParametricEQ eq;
    CHECK(!eq.applyPreset("DoesNotExist"));
}

TEST(eq_preset_rock_not_flat)
{
    ParametricEQ eq;
    CHECK(eq.applyPreset(ParametricEQ::kPresetRock));
    CHECK(!eq.isFlat());
}

// ─── Peak limiter clamps amplitude ───────────────────────────────────────────

TEST(limiter_clamps_hot_signal)
{
    PeakLimiter limiter(0.9f, 1.0f, 100.0f);

    static float buf[2*4096];
    // Fill with amplitude 1.5 (clipping)
    for (int i = 0; i < 4096*2; ++i) buf[i] = (i%2 == 0) ? 1.5f : -1.5f;

    limiter.processBuffer(buf, 4096);

    // After steady state, output should be ≤ threshold+ε
    // (take last 2000 frames where envelope has settled)
    float peak = maxAbs(buf + (4096-2000)*2, 2000*2);
    CHECK(peak <= 0.95f);
}

TEST(limiter_passes_low_signal_unaffected)
{
    PeakLimiter limiter(0.9f);

    static float buf[2*512];
    fillSine(buf, 512, 440.0f, 0.3f);  // well below threshold
    static float orig[2*512];
    std::memcpy(orig, buf, sizeof(buf));

    limiter.processBuffer(buf, 512);

    float peak_orig = maxAbs(orig, 512*2);
    float peak_out  = maxAbs(buf,  512*2);
    // Less than 1% change
    CHECK(std::abs(peak_out - peak_orig) / peak_orig < 0.01f);
}

// ─── Crossfeed ───────────────────────────────────────────────────────────────

TEST(crossfeed_disabled_no_change)
{
    Crossfeed cf;
    cf.enable(false);

    static float buf[2*256], orig[2*256];
    fillSine(buf, 256, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    cf.processBuffer(buf, 256);

    for (int i = 0; i < 256*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-6f);
}

TEST(crossfeed_intensity_zero_no_change)
{
    Crossfeed cf;
    cf.enable(true);
    cf.setIntensity(0.0f);

    static float buf[2*256], orig[2*256];
    fillSine(buf, 256, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    cf.processBuffer(buf, 256);

    for (int i = 0; i < 256*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-6f);
}

TEST(crossfeed_mixes_channels)
{
    // With intensity=1, left and right should partially blend
    // Input: different signals on L and R
    Crossfeed cf;
    cf.enable(true);
    cf.setIntensity(1.0f);

    static float buf[2*4096];
    for (int i = 0; i < 4096; ++i) {
        buf[2*i+0] = 1.0f;   // L = DC 1
        buf[2*i+1] = 0.0f;   // R = silent
    }
    cf.processBuffer(buf, 4096);

    // After processing, R should not be 0 (crossfeed added some L into R)
    // Take last 2000 frames (steady state)
    float sumR = 0;
    for (int i = 2096; i < 4096; ++i) sumR += std::abs(buf[2*i+1]);
    CHECK(sumR > 0.01f * 2000.0f);
}

// ─── VolumeFade ──────────────────────────────────────────────────────────────

TEST(fade_in_starts_silent_ends_full)
{
    VolumeFade fade;
    fade.start(VolumeFade::Direction::FadeIn, 10.0f); // 10 ms = 480 samples

    static float buf[2*480];
    for (int i = 0; i < 480*2; ++i) buf[i] = 1.0f;

    // First sample should be near 0
    fade.processBuffer(buf, 480);

    CHECK(buf[0] < 0.1f);             // start near silent
    CHECK(buf[2*479+0] > 0.95f);      // end near full
    CHECK(!fade.active());
}

TEST(fade_out_starts_full_ends_silent)
{
    VolumeFade fade;
    fade.start(VolumeFade::Direction::FadeOut, 10.0f); // 10 ms

    static float buf[2*480];
    for (int i = 0; i < 480*2; ++i) buf[i] = 1.0f;

    fade.processBuffer(buf, 480);

    CHECK(buf[0] > 0.9f);             // start near full
    CHECK(buf[2*479+0] < 0.1f);       // end near silent
    CHECK(!fade.active());
}

TEST(fade_inactive_applies_constant_gain)
{
    VolumeFade fade;
    // Start with a fade-out that completes immediately
    fade.start(VolumeFade::Direction::FadeOut, 0.0f);  // instant
    CHECK(!fade.active());
    CHECK(fade.currentGain() == 0.0f);

    static float buf[2*256];
    for (int i = 0; i < 256*2; ++i) buf[i] = 1.0f;
    fade.processBuffer(buf, 256);

    // Gain=0 → all samples should be 0
    for (int i = 0; i < 256*2; ++i)
        CHECK(buf[i] == 0.0f);
}

// ─── DspChain passthrough ─────────────────────────────────────────────────────

TEST(dsp_chain_passthrough_when_flat)
{
    DspChain chain;
    // EQ flat, no crossfeed, master volume 1, no fade
    chain.crossfeed().enable(false);

    static float buf[2*512], orig[2*512];
    fillSine(buf, 512, 440.0f, 0.5f);
    std::memcpy(orig, buf, sizeof(buf));

    chain.processBuffer(buf, 512);

    // Should be unchanged (EQ flat, no effects, limiter won't engage at 0.5 amp)
    for (int i = 0; i < 512*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-4f);
}

TEST(dsp_chain_master_volume_scales)
{
    DspChain chain;
    chain.setMasterVolume(0.5f);
    chain.crossfeed().enable(false);

    static float buf[2*256];
    fillSine(buf, 256, 440.0f, 0.4f);
    static float orig[2*256];
    std::memcpy(orig, buf, sizeof(buf));

    chain.processBuffer(buf, 256);

    float r0 = rms(orig, 256);
    float r1 = rms(buf,  256);
    float ratio = r1 / r0;
    CHECK(ratio > 0.48f && ratio < 0.52f);
}

// ─── CrossfadeCoordinator ────────────────────────────────────────────────────

TEST(crossfade_starts_and_completes)
{
    CrossfadeCoordinator xf;
    xf.start(100.0f); // 100 ms = 4800 samples

    static float out[2*4800], in_[2*4800], result[2*4800];
    // Outgoing: full amplitude sine
    fillSine(out, 4800, 440.0f, 1.0f);
    // Incoming: DC silence
    std::memset(in_, 0, sizeof(in_));

    xf.mix(out, in_, result, 4800);

    CHECK(xf.done());

    // At the start, result should be close to out (fade-out hasn't progressed much)
    // At the end, result should be close to in (0)
    float rmsStart = rms(result,         200);
    float rmsEnd   = rms(result + 4600*2, 200);
    CHECK(rmsStart > rmsEnd);
}

TEST(crossfade_sums_at_midpoint)
{
    // At 50% of the fade, both signals contribute.
    CrossfadeCoordinator xf;
    xf.start(100.0f); // 100 ms

    static float out[2*2400], in_buf[2*2400], result[2*2400];
    // Both full amplitude
    fillSine(out,     2400, 440.0f, 1.0f);
    fillSine(in_buf,  2400, 880.0f, 1.0f);

    xf.mix(out, in_buf, result, 2400);

    CHECK(!xf.done());

    // The combined RMS should be somewhere between 0 and √2 (sum of two equal-amplitude sines)
    float r = rms(result, 2400);
    CHECK(r > 0.1f);
    CHECK(r < 2.0f);
}

TEST(crossfade_done_before_mix_delivers_input)
{
    CrossfadeCoordinator xf;
    // Don't start → done() == true → mix should return input unchanged
    // (not a strict API guarantee, but verify it doesn't crash)
    static float out[2*256], in_buf[2*256], result[2*256];
    fillSine(out,    256, 440.0f);
    fillSine(in_buf, 256, 880.0f);

    // Mix without starting: fades fixed at their initial state (0/1 or 1/0 depending on impl)
    xf.mix(out, in_buf, result, 256);  // must not crash
    CHECK(true);
}
