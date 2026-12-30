// Sound of a YouTube Music song, the same way the phone app gets it: an anonymous session, one
// "player" request and the AAC stream, kept in memory only while it plays (nothing goes to disk).
// When YouTube refuses this network there is no way around it here: the message says so.
#pragma once
#include <atomic>
#include <cstdint>
#include <memory>
#include <string>

#include "core/json.hpp"
#include "core/net.hpp"
#include "platform/platform.hpp"

namespace ml::ytaudio {

// A song arriving. Written by the download thread, read by the player.
class File {
public:
    explicit File(std::string id) : id(std::move(id)) {}
    const std::string id;
    size_t size() const { return have_.load(std::memory_order_acquire); }
    // Copies [pos, pos+len) when it has arrived; false otherwise.
    bool read(size_t pos, size_t len, std::string &out);
    bool done() const { return done_.load(); }
    std::string error();              // "" while fine
    void cancel() { cancel_ = true; }

private:
    friend class Loader;
    friend struct Work;
    void append(const char *p, size_t n);
    void fail(const std::string &e);
    void lock() { while (lock_.test_and_set(std::memory_order_acquire)) {} }
    void unlock() { lock_.clear(std::memory_order_release); }
    std::atomic_flag lock_ = ATOMIC_FLAG_INIT;
    std::string data_, error_;
    std::atomic<size_t> have_{0};
    std::atomic<bool> done_{false}, cancel_{false};
};

struct Link { std::string url, error; int64_t bytes = 0; };

// Request bodies and answers, apart from the network so they can be tested.
std::string clientContext(const std::string &visitor);
std::string playerBody(const std::string &videoId, const std::string &cpn, const std::string &visitor);
Link parsePlayer(const Json &j, const std::string &videoId);   // best AAC stream
const char *userAgent();

// Keeps the song playing and the next one; asks for each only once.
class Loader {
public:
    explicit Loader(Platform &p) : platform_(p) {}
    std::shared_ptr<File> get(const std::string &videoId);   // starts the download if needed (UI thread)
    void keepOnly(const std::string &a, const std::string &b);
    std::string wwwBase = "https://www.youtube.com", apiBase = "https://youtubei.googleapis.com", musicBase = "https://music.youtube.com";   // tests

private:
    Platform &platform_;
    std::shared_ptr<File> files_[3];
    struct Session { std::atomic_flag lock = ATOMIC_FLAG_INIT; std::string visitor; uint64_t at = 0; };
    std::shared_ptr<Session> session_ = std::make_shared<Session>();
    friend struct Work;
};

}  // namespace ml::ytaudio
