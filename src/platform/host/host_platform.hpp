// PC implementation of the platform, used for automated tests and screenshots.
// - Display: off-screen 1920x1080 buffer; present() can save PNG frames.
// - Input: scripted button events ("t_ms:BUTTONS" list) or set programmatically.
// - FileSystem: PS4-style absolute paths mapped under a sandbox directory.
// - Network: POSIX sockets under the app's own HTTP/TLS client (src/net), same code as on the PS4.
#pragma once
#include <cstdlib>
#include <string>
#include <vector>

#include "net/web_client.hpp"
#include "platform/platform.hpp"

#ifndef ML_HOST_VERSION
#define ML_HOST_VERSION "dev"
#endif

namespace ml::host {

class HostDisplay : public Display {
public:
    HostDisplay(int w, int h);
    Framebuffer backBuffer() override { return {pixels_.data(), w_, h_, w_}; }
    void present() override;
    bool savePng(const std::string &path) const;
    int frames() const { return frames_; }
    std::string autoSaveDir;   // when set, every present() writes frame_NNNN.png there

private:
    int w_, h_, frames_ = 0;
    std::vector<uint32_t> pixels_;
};

class ScriptedInput : public Input {
public:
    PadState read() override { return state; }
    PadState state{true, 0};
};

class HostFileSystem : public FileSystem {
public:
    explicit HostFileSystem(std::string sandbox) : root_(std::move(sandbox)) {}
    bool readFile(const std::string &path, std::string &out, size_t maxBytes) override;
    bool writeFile(const std::string &path, const std::string &data) override;
    bool listDir(const std::string &path, std::vector<DirEntry> &out) override;
    bool makeDirs(const std::string &path) override;
    bool exists(const std::string &path) override;
    // "/app0/assets/..." (packaged assets on PS4) maps to assetsRoot; everything else to the sandbox.
    std::string map(const std::string &path) const;
    std::string assetsRoot;

private:
    std::string root_;
};

class HostSockets : public Sockets {
public:
    std::unique_ptr<TcpConn> connect(const std::string &host, int port, int timeoutMs, std::string *err) override;
    std::unique_ptr<TcpListener> listen(int port, std::string *err) override;
    std::string localAddress() override;
};

// The shared client (src/net/web_client) over POSIX sockets.
class HostHttp : public WebClient {
public:
    HostHttp() : WebClient(&sockets_, "MoonlightHB/" ML_HOST_VERSION " (PC)") {}
    Sockets &sockets() { return sockets_; }

private:
    HostSockets sockets_;
};

class HostPlatform : public Platform {
public:
    HostPlatform(std::string sandbox, std::string assetsRoot, int w = 1920, int h = 1080);
    // ML_NAME=ps4: behave as on the console (ready-made sources, no made-up titles), for real screenshots.
    std::string name() const override { const char *n = std::getenv("ML_NAME"); return n ? n : "host"; }
    Display &display() override { return display_; }
    Input &input() override { return input_; }
    FileSystem &fs() override { return fs_; }
    std::unique_ptr<AudioOut> makeAudioOut() override;
    HttpClient *http() override { return &http_; }
    Sockets *sockets() override { return &http_.sockets(); }
    std::string dataDir() const override { return "/data/moonlight"; }
    std::string assetDir() const override { return "/app0/assets"; }
    std::vector<std::string> musicDirs() const override { return {"/data/moonlight/music", "/mnt/usb0/Music"}; }
    uint64_t nowMs() override;
    void sleepMs(unsigned ms) override;
    void notify(const std::string &text) override;
    bool startThread(void (*fn)(void *), void *arg, const char *name) override;

    HostDisplay display_;
    ScriptedInput input_;
    HostFileSystem fs_;
    HostHttp http_;
    bool realtimeAudio = false;      // false: audio blocks are consumed ~10x faster (quick tests)
    std::string audioDumpPath;       // optional raw s16le stereo dump
    std::vector<std::string> notifications;
};

}  // namespace ml::host
