// VideoEngine for the desktop build using libmpv's software renderer (no OpenGL): video frames go
// straight into the page's framebuffer, sound goes to mpv's own audio output.
// audioOnly: the user's music files that are not MP3.
#pragma once

#include "platform/platform.hpp"

#include <atomic>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

struct mpv_handle;
struct mpv_render_context;

namespace ml::win {

class WinVideoEngine : public VideoEngine {
public:
    explicit WinVideoEngine(bool audioOnly = false) : audioOnly_(audioOnly) {}
    ~WinVideoEngine() override { stop(); }

    void setRequestHeaders(const std::vector<std::pair<std::string, std::string>> &hdrs) override { requestHeaders_ = hdrs; }
    bool open(const std::string &location, std::string *error) override;
    void setVolume(int percent) override;
    void pause() override { setPaused(true); }
    void resume() override { setPaused(false); }
    void stop() override;
    bool seek(int64_t ms) override;
    int64_t positionMs() override { return posMs_.load(); }
    int64_t durationMs() override { return durMs_.load(); }
    bool paused() override { return paused_.load(); }
    bool finished() override { return finished_.load(); }
    bool updateFrame(Framebuffer fb) override;
    std::string status() override;
    std::string diagnostics() override;

private:
    void setPaused(bool on);
    void setStatus(const std::string &s);
    void eventLoop();

    const bool audioOnly_;
    mpv_handle *mpv_ = nullptr;
    mpv_render_context *renderCtx_ = nullptr;
    std::thread thread_;
    std::atomic<bool> finished_{false}, paused_{false}, quit_{false}, loaded_{false};
    std::atomic<int64_t> posMs_{0}, durMs_{0};
    int volume_ = 100;
    std::mutex textLock_;   // status_ and log_ are written by the event thread
    std::string status_, log_;
    std::vector<std::pair<std::string, std::string>> requestHeaders_;
};

}  // namespace ml::win
