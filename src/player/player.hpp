// Playback abstraction. Audio and video have independent implementations.
//   AudioPlayer: local MP3 via minimp3 -> platform AudioOut (48 kHz stereo). Works on PC tests.
//   VideoPlayer: no engine integrated yet; open() fails with an explicit reason (docs/MEDIA_ENGINE.md).
#pragma once
#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#include "platform/platform.hpp"
#include "music/dsp.hpp"
#include "music/ytaudio.hpp"

namespace ml {

enum class PlayState { Idle, Ready, Playing, Paused, Ended, Error };

class MediaPlayer {
public:
    virtual ~MediaPlayer() = default;
    virtual bool open(const std::string &location, std::string *error) = 0;
    virtual void play() = 0;
    virtual void pause() = 0;
    virtual void stop() = 0;
    virtual void seek(int64_t ms) = 0;
    virtual void setVolume(int percent) = 0;   // 0..100
    virtual int volume() const = 0;
    virtual int64_t getPosition() const = 0;   // ms
    virtual int64_t getDuration() const = 0;   // ms, 0 = unknown
    virtual PlayState state() const = 0;
};

class AudioPlayer : public MediaPlayer {
public:
    explicit AudioPlayer(Platform &p) : platform_(p) {}
    ~AudioPlayer() override;
    bool open(const std::string &path, std::string *error) override;   // local file path
    // Live MP3 stream (internet radio). The connection is made by the playback thread when play()
    // is called; failures end in PlayState::Error with lastError().
    // live=false: a finite file served over HTTP (music server): ends normally, durationMs from metadata.
    bool openStream(const std::string &url, HttpClient *http, std::string *error, bool live = true, int64_t durationMs = 0);
    // A file played by the platform's own engine (PC: FLAC, M4A, OGG...).
    bool openExternal(std::unique_ptr<VideoEngine> engine, const std::string &location, int64_t durationMs, std::string *error);
    // A YouTube Music song arriving in memory. Can jump as soon as the point has arrived.
    bool openMemory(std::shared_ptr<ytaudio::File> file, int64_t durationMs);
    bool waiting() const { return waiting_.load(); }   // playing, but the sound has not arrived yet
    void tick();   // UI thread, once per frame: copies the external engine's position and state
    bool remote() const { return remote_; }
    bool live() const { return live_; }
    std::string lastError() const { return state_.load() == PlayState::Error ? lastError_ : std::string(); }
    void play() override;
    void pause() override;
    void stop() override;
    void seek(int64_t ms) override;
    void setVolume(int percent) override;
    int volume() const override { return volume_.load(); }
    int64_t getPosition() const override { return positionMs_.load(); }
    int64_t getDuration() const override { return durationMs_.load(); }
    PlayState state() const override { return state_.load(); }
    // Frames written to the audio device since open() (diagnostics/tests).
    uint64_t framesOut() const { return framesOut_.load(); }

    // DSP chain (EQ, crossfeed, fade, master volume).
    dsp::DspChain &dsp() { return dsp_; }
    const dsp::DspChain &dsp() const { return dsp_; }

    // Effects chain (delay/echo, reverb, flanger, phaser, stereo widener).
    // Applied after DspChain. Disabled by default; enable individual effects as needed.
    dsp::EffectsChain &effects() { return effects_; }
    const dsp::EffectsChain &effects() const { return effects_; }

    static constexpr size_t kMaxFileBytes = 64 * 1024 * 1024;

private:
    std::unique_ptr<VideoEngine> ext_;
    Platform &platform_;
    std::string data_;
    bool live_ = false, remote_ = false;
    std::shared_ptr<ytaudio::File> file_;
    std::atomic<bool> waiting_{false};
    std::string streamUrl_, lastError_;
    HttpClient *http_ = nullptr;
    std::atomic<PlayState> state_{PlayState::Idle};
    std::atomic<int64_t> positionMs_{0};
    std::atomic<int64_t> durationMs_{0};   // atomic: read by UI thread, written by open/openStream
    std::atomic<int64_t> seekTo_{-1};
    std::atomic<int> volume_{80};
    std::atomic<bool> quit_{false};
    std::atomic<bool> threadRunning_{false};
    std::atomic<uint64_t> framesOut_{0};

    dsp::DspChain    dsp_;
    dsp::EffectsChain effects_;

    static void threadMain(void *self);
    void run();
    void runMemory(AudioOut &out);
    void emit(AudioOut &out, std::vector<float> &flt, std::vector<int16_t> &buf);   // DSP, then the speaker
    void joinThread();
};

class VideoPlayer : public MediaPlayer {
public:
    bool open(const std::string &location, std::string *error) override;
    void play() override {}
    void pause() override {}
    void stop() override {}
    void seek(int64_t) override {}
    void setVolume(int p) override { volume_ = p; }
    int volume() const override { return volume_; }
    int64_t getPosition() const override { return 0; }
    int64_t getDuration() const override { return 0; }
    PlayState state() const override { return PlayState::Error; }
    static const char *unavailableReason();

private:
    int volume_ = 80;
};

}  // namespace ml
