#include "platform/win/win_video.hpp"
#include "platform/win/mpv_dyn.hpp"

namespace ml::win {

bool WinVideoEngine::open(const std::string &location, std::string *error)
{
    stop();
    finished_ = paused_ = quit_ = loaded_ = false;
    posMs_ = durMs_ = 0;
    const Mpv &m = mpvLib();
    auto fail = [&](const std::string &why) {
        if (error) *error = why;
        stop();
        setStatus("erro: " + why);
        return false;
    };
    if (!m.ok()) return fail(m.error);
    mpv_ = m.create();
    if (!mpv_) return fail("o motor de vídeo não iniciou");
    auto opt = [&](const char *k, const std::string &v) { m.set_option_string(mpv_, k, v.c_str()); };
    if (audioOnly_) {
        opt("vid", "no");
    } else {
        opt("profile", "sw-fast");
        opt("vo", "libmpv");
        opt("hwdec", "auto-copy");
        opt("sub-auto", "no");
    }
    opt("ytdl", "no");   // direct links only
    opt("cache", "yes");
    opt("demuxer-max-bytes", audioOnly_ ? "20MiB" : "80MiB");
    opt("volume", std::to_string(volume_));
    opt("audio-client-name", "Moonlight");
    opt("network-timeout", "20");
    m.request_log_messages(mpv_, "warn");
    int r = m.initialize(mpv_);
    if (r < 0) return fail(std::string("mpv: ") + m.error_string(r));
    for (const auto &h : requestHeaders_) {   // one by one: values may contain commas
        std::string line = h.first + ": " + h.second;
        const char *cmd[] = {"change-list", "http-header-fields", "append", line.c_str(), nullptr};
        m.command(mpv_, cmd);
    }
    if (!audioOnly_) {
        mpv_render_param params[] = {{MPV_RENDER_PARAM_API_TYPE, const_cast<char *>(MPV_RENDER_API_TYPE_SW)}, {MPV_RENDER_PARAM_INVALID, nullptr}};
        r = m.render_context_create(&renderCtx_, mpv_, params);
        if (r < 0) { renderCtx_ = nullptr; return fail(std::string("tela: ") + m.error_string(r)); }
    }
    const char *cmd[] = {"loadfile", location.c_str(), nullptr};
    r = m.command(mpv_, cmd);
    if (r < 0) return fail(std::string("abrir: ") + m.error_string(r));
    setStatus("carregando");
    thread_ = std::thread([this] { eventLoop(); });
    return true;
}

void WinVideoEngine::stop()
{
    const Mpv &m = mpvLib();
    if (!mpv_) return;
    quit_ = true;
    m.wakeup(mpv_);
    if (thread_.joinable()) thread_.join();
    if (renderCtx_) { m.render_context_free(renderCtx_); renderCtx_ = nullptr; }
    m.terminate_destroy(mpv_);
    mpv_ = nullptr;
    finished_ = true;
}

void WinVideoEngine::setVolume(int percent)
{
    volume_ = percent;
    if (!mpv_) return;
    double v = percent;
    mpvLib().set_property_async(mpv_, 0, "volume", MPV_FORMAT_DOUBLE, &v);
}

void WinVideoEngine::setPaused(bool on)
{
    if (!mpv_) return;
    int f = on ? 1 : 0;
    mpvLib().set_property_async(mpv_, 0, "pause", MPV_FORMAT_FLAG, &f);
    paused_ = on;
}

bool WinVideoEngine::seek(int64_t ms)
{
    if (!mpv_) return false;
    if (ms < 0) ms = 0;
    std::string s = std::to_string(double(ms) / 1000.0);
    for (char &c : s) if (c == ',') c = '.';
    const char *cmd[] = {"seek", s.c_str(), "absolute", nullptr};
    mpvLib().command_async(mpv_, 0, cmd);
    posMs_ = ms;
    return true;
}

bool WinVideoEngine::updateFrame(Framebuffer fb)
{
    if (!renderCtx_ || !fb.pixels || fb.width <= 0 || fb.height <= 0) return false;
    const Mpv &m = mpvLib();
    if (!(m.render_context_update(renderCtx_) & MPV_RENDER_UPDATE_FRAME)) return false;
    int size[2] = {fb.width, fb.height};
    size_t stride = size_t(fb.stride) * 4;
    int block = 0;
    mpv_render_param p[] = {
        {MPV_RENDER_PARAM_SW_SIZE, size},
        {MPV_RENDER_PARAM_SW_FORMAT, const_cast<char *>("bgr0")},
        {MPV_RENDER_PARAM_SW_STRIDE, &stride},
        {MPV_RENDER_PARAM_SW_POINTER, fb.pixels},
        {MPV_RENDER_PARAM_BLOCK_FOR_TARGET_TIME, &block},
        {MPV_RENDER_PARAM_INVALID, nullptr},
    };
    if (m.render_context_render(renderCtx_, p) < 0) return false;
    for (int y = 0; y < fb.height; y++) {   // the 4th byte is undefined: make the picture opaque
        uint32_t *row = fb.pixels + size_t(y) * size_t(fb.stride);
        for (int x = 0; x < fb.width; x++) row[x] |= 0xFF000000u;
    }
    return loaded_.load();   // the black frame before the file opens is not a picture yet
}

void WinVideoEngine::setStatus(const std::string &s) { std::lock_guard<std::mutex> l(textLock_); status_ = s; }
std::string WinVideoEngine::status() { std::lock_guard<std::mutex> l(textLock_); return status_; }
std::string WinVideoEngine::diagnostics() { std::lock_guard<std::mutex> l(textLock_); return log_; }

void WinVideoEngine::eventLoop()
{
    const Mpv &m = mpvLib();
    while (!quit_.load()) {
        mpv_event *ev = m.wait_event(mpv_, 0.1);
        switch (ev->event_id) {
        case MPV_EVENT_PLAYBACK_RESTART:
            loaded_ = true;
            finished_ = false;
            setStatus("reproduzindo");
            break;
        case MPV_EVENT_END_FILE: {
            auto *d = static_cast<mpv_event_end_file *>(ev->data);
            if (d->reason == MPV_END_FILE_REASON_EOF) { setStatus("concluido"); finished_ = true; }
            else if (d->reason == MPV_END_FILE_REASON_ERROR) {
                setStatus(std::string("erro: ") + m.error_string(d->error));
                finished_ = true;
            }
            break;
        }
        case MPV_EVENT_LOG_MESSAGE: {
            auto *l = static_cast<mpv_event_log_message *>(ev->data);
            std::lock_guard<std::mutex> g(textLock_);
            log_ += std::string("[") + l->prefix + "] " + l->text;
            if (log_.size() > 4096) log_.erase(0, log_.size() - 4096);
            break;
        }
        default: break;
        }
        double v = 0;
        if (m.get_property(mpv_, "time-pos", MPV_FORMAT_DOUBLE, &v) >= 0) posMs_ = int64_t(v * 1000);
        if (m.get_property(mpv_, "duration", MPV_FORMAT_DOUBLE, &v) >= 0) durMs_ = int64_t(v * 1000);
    }
}

}  // namespace ml::win
