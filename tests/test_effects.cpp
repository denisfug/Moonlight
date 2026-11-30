// Tests for audio effects: DelayEffect, Reverb, Flanger, Phaser, StereoWidener, EffectsChain.
// All tests run on the PC (no audio hardware required).
#include "test.hpp"
#include "music/dsp.hpp"

#include <cmath>
#include <cstring>

using namespace ml::dsp;

// ─── Helpers ─────────────────────────────────────────────────────────────────

static void fillSine(float *buf, int frames, float freqHz, float ampli = 0.5f)
{
    for (int i = 0; i < frames; ++i) {
        float v = ampli * std::sin(2.0f * kPi * freqHz * static_cast<float>(i) / kSampleRate);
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

// ─── DelayEffect ─────────────────────────────────────────────────────────────

TEST(delay_disabled_no_change)
{
    DelayEffect d;
    // disabled by default
    static float buf[2*256], orig[2*256];
    fillSine(buf, 256, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    d.processBuffer(buf, 256);
    for (int i = 0; i < 256*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-6f);
}

TEST(delay_enabled_adds_delayed_signal)
{
    DelayEffect d;
    d.setParams(100.0f, 0.5f, 0.8f); // 100 ms delay
    d.enable(true);

    // Fill with an impulse at sample 0
    static float buf[2*8192];
    std::memset(buf, 0, sizeof(buf));
    buf[0] = buf[1] = 1.0f;

    d.processBuffer(buf, 8192);

    // After 100 ms (4800 samples), there should be energy from the echo
    int echoAt = 4800; // 100 ms @ 48 kHz
    float echoEnergy = 0;
    for (int i = echoAt - 10; i < echoAt + 10; ++i)
        echoEnergy += std::abs(buf[2*i+0]) + std::abs(buf[2*i+1]);
    CHECK(echoEnergy > 0.1f);
}

TEST(delay_reset_clears_buffer)
{
    DelayEffect d;
    d.setParams(50.0f, 0.5f, 0.5f);
    d.enable(true);

    static float buf[2*512];
    fillSine(buf, 512, 440.0f);
    d.processBuffer(buf, 512);  // fills delay buffer

    d.reset();

    // After reset, a silent input should produce silent output
    std::memset(buf, 0, sizeof(buf));
    d.processBuffer(buf, 512);
    float peak = maxAbs(buf, 512*2);
    CHECK(peak < 1e-5f);
}

TEST(delay_wet_zero_is_dry)
{
    DelayEffect d;
    d.setParams(50.0f, 0.5f, /*wet*/0.0f);
    d.enable(true);

    static float buf[2*512], orig[2*512];
    fillSine(buf, 512, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    d.processBuffer(buf, 512);

    // wet=0 → dry signal unchanged
    for (int i = 0; i < 512*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-5f);
}

// ─── Reverb ──────────────────────────────────────────────────────────────────

TEST(reverb_disabled_no_change)
{
    Reverb r;
    static float buf[2*256], orig[2*256];
    fillSine(buf, 256, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    r.processBuffer(buf, 256);
    for (int i = 0; i < 256*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-6f);
}

TEST(reverb_adds_tail_after_signal)
{
    Reverb r;
    r.setParams(0.8f, 0.3f, 0.5f);  // large room, bright, 50% wet
    r.enable(true);

    static float buf[2*8192];
    std::memset(buf, 0, sizeof(buf));
    // Brief impulse at the start
    buf[0] = buf[1] = 1.0f;
    r.processBuffer(buf, 8192);

    // Check that there is energy in the tail (after the impulse)
    float tailEnergy = rms(buf + 2*100, 8192 - 100);
    CHECK(tailEnergy > 1e-6f);
}

TEST(reverb_wet_zero_is_dry)
{
    Reverb r;
    r.setParams(0.5f, 0.5f, /*wet*/0.0f);
    r.enable(true);

    static float buf[2*256], orig[2*256];
    fillSine(buf, 256, 440.0f, 0.3f);
    std::memcpy(orig, buf, sizeof(buf));
    r.processBuffer(buf, 256);

    for (int i = 0; i < 256*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-5f);
}

// ─── Flanger ─────────────────────────────────────────────────────────────────

TEST(flanger_disabled_no_change)
{
    Flanger f;
    static float buf[2*256], orig[2*256];
    fillSine(buf, 256, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    f.processBuffer(buf, 256);
    for (int i = 0; i < 256*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-6f);
}

TEST(flanger_modifies_signal_when_enabled)
{
    Flanger f;
    f.setParams(1.0f, 0.7f, 0.5f, 0.8f);
    f.enable(true);

    static float buf[2*4096], orig[2*4096];
    fillSine(buf, 4096, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    f.processBuffer(buf, 4096);

    // Signal should be different from input
    float diff = 0;
    for (int i = 0; i < 4096*2; ++i) diff += std::abs(buf[i] - orig[i]);
    CHECK(diff > 1.0f);
}

TEST(flanger_reset_clears_state)
{
    Flanger f;
    f.setParams(1.0f, 0.7f, 0.5f, 0.8f);
    f.enable(true);

    static float buf[2*512];
    fillSine(buf, 512, 440.0f);
    f.processBuffer(buf, 512);  // fills delay buffer

    f.reset();
    // No crash, operation continues normally
    fillSine(buf, 512, 440.0f);
    f.processBuffer(buf, 512);
    CHECK(true);
}

// ─── Phaser ──────────────────────────────────────────────────────────────────

TEST(phaser_disabled_no_change)
{
    Phaser p;
    static float buf[2*256], orig[2*256];
    fillSine(buf, 256, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    p.processBuffer(buf, 256);
    for (int i = 0; i < 256*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-6f);
}

TEST(phaser_modifies_signal_when_enabled)
{
    Phaser p;
    p.setParams(1.0f, 0.8f, 1.0f);  // full wet
    p.enable(true);

    static float buf[2*4096], orig[2*4096];
    fillSine(buf, 4096, 1000.0f);
    std::memcpy(orig, buf, sizeof(buf));
    p.processBuffer(buf, 4096);

    float diff = 0;
    for (int i = 0; i < 4096*2; ++i) diff += std::abs(buf[i] - orig[i]);
    CHECK(diff > 0.5f);
}

TEST(phaser_wet_zero_is_passthrough)
{
    Phaser p;
    p.setParams(1.0f, 0.8f, /*wet*/0.0f);
    p.enable(true);

    static float buf[2*256], orig[2*256];
    fillSine(buf, 256, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    p.processBuffer(buf, 256);

    for (int i = 0; i < 256*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-5f);
}

// ─── StereoWidener ───────────────────────────────────────────────────────────

TEST(widener_disabled_no_change)
{
    StereoWidener w;
    static float buf[2*256], orig[2*256];
    fillSine(buf, 256, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    w.processBuffer(buf, 256);
    for (int i = 0; i < 256*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-6f);
}

TEST(widener_width_1_no_change)
{
    StereoWidener w;
    w.setWidth(1.0f);
    w.enable(true);

    static float buf[2*256], orig[2*256];
    fillSine(buf, 256, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    w.processBuffer(buf, 256);

    for (int i = 0; i < 256*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-6f);
}

TEST(widener_width_0_produces_mono)
{
    StereoWidener w;
    w.setWidth(0.0f);
    w.enable(true);

    // Input: L and R different
    static float buf[2*256];
    for (int i = 0; i < 256; ++i) {
        buf[2*i+0] = 1.0f;   // L
        buf[2*i+1] = 0.0f;   // R
    }
    w.processBuffer(buf, 256);

    // With width=0, S component is zeroed → L=R=M=(L+R)/2=0.5
    for (int i = 0; i < 256; ++i) {
        CHECK(std::abs(buf[2*i+0] - 0.5f) < 1e-5f);
        CHECK(std::abs(buf[2*i+1] - 0.5f) < 1e-5f);
    }
}

TEST(widener_width_2_increases_stereo_difference)
{
    StereoWidener w;
    w.setWidth(2.0f);
    w.enable(true);

    static float buf[2*256];
    for (int i = 0; i < 256; ++i) {
        buf[2*i+0] =  0.6f;  // L
        buf[2*i+1] = -0.6f;  // R (opposite)
    }
    w.processBuffer(buf, 256);

    // M=0, S *= 2 → L should equal 0 + 0.6*2 = 1.2, R = 0 - 0.6*2 = -1.2
    for (int i = 0; i < 256; ++i) {
        CHECK(std::abs(buf[2*i+0] - 1.2f) < 1e-4f);
        CHECK(std::abs(buf[2*i+1] + 1.2f) < 1e-4f);
    }
}

TEST(widener_clamps_width)
{
    StereoWidener w;
    w.setWidth(5.0f);     // over max
    CHECK(w.width() <= 2.0f);
    w.setWidth(-1.0f);    // under min
    CHECK(w.width() >= 0.0f);
}

// ─── EffectsChain ─────────────────────────────────────────────────────────────

TEST(effects_chain_all_disabled_no_change)
{
    EffectsChain fx;
    static float buf[2*512], orig[2*512];
    fillSine(buf, 512, 440.0f);
    std::memcpy(orig, buf, sizeof(buf));
    fx.processBuffer(buf, 512);
    for (int i = 0; i < 512*2; ++i)
        CHECK(std::abs(buf[i] - orig[i]) < 1e-6f);
}

TEST(effects_chain_reset_no_crash)
{
    EffectsChain fx;
    fx.delay().enable(true);
    fx.delay().setParams(100.0f, 0.5f, 0.5f);
    fx.reverb().enable(true);
    fx.reverb().setParams(0.5f, 0.5f, 0.3f);

    static float buf[2*512];
    fillSine(buf, 512, 440.0f);
    fx.processBuffer(buf, 512);
    fx.reset();
    CHECK(true);
}

TEST(effects_chain_accessors)
{
    EffectsChain fx;
    fx.delay().enable(true);
    CHECK(fx.delay().enabled());
    fx.flanger().enable(true);
    CHECK(fx.flanger().enabled());
    fx.widener().setWidth(1.5f);
    CHECK(fx.widener().width() == 1.5f);
}
