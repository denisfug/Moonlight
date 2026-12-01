#include "platform/ps4/ps4_platform.hpp"

#include <orbis/libkernel.h>

#include <cstdio>
#include <cstdlib>
#include <cstring>

#if defined(ML_HAVE_GOLDHEN)
#include "GoldHEN.h"
#endif

namespace ml::ps4 {

bool Ps4Platform::init(std::string *err)
{
    if (!video_.init(err)) return false;
    // Hide the PS4 splash screen immediately so the user sees a black screen (not the splash)
    // while app.init() runs. Without this, a slow app.init() (font loading, music scan, etc.)
    // leaves the splash visible and makes the console appear frozen.
    video_.showLoadingScreen();
    // 01.47 DIAG: delay to let notification service settle before the first notify()
    sceKernelUsleep(500 * 1000);  // 500ms
    notify("01.47 video ok");
    if (!pad_.init(err)) {
        notify("01.47 pad FALHOU");
    } else {
        notify("01.47 pad ok");
    }
    httpOk_ = net_.init(&netErr_);
    if (!httpOk_) {
        notify("01.47 net FALHOU");
    } else {
        notify("01.47 net ok");
    }
    return true;
}

void Ps4Platform::afterAssetsLoaded()
{
#if defined(ML_HAVE_GOLDHEN)
    static jailbreak_backup jb;   // kept for the app's lifetime: /data and USB stay reachable
    jailbroken_ = sys_sdk_jailbreak(&jb) == 0;
    if (!jailbroken_) notify("Moonlight HB: acesso total aos arquivos indisponivel (GoldHEN SDK?)");
#endif
}

std::vector<std::string> Ps4Platform::musicDirs() const
{
    // /data/devhub/Music: songs already copied by the earlier Musica app, so they show up right away
    std::vector<std::string> d{"/data/moonlight/music", "/data/devhub/Music", "/data/music", "/data/Music"};
    for (int i = 0; i < 8; i++) d.push_back("/mnt/usb" + std::to_string(i) + "/Music");
    return d;
}

bool Ps4Platform::retryNetwork()
{
    if (httpOk_) return true;
    netErr_.clear();
    httpOk_ = net_.init(&netErr_);
    return httpOk_;
}

std::vector<std::string> Ps4Platform::videoDirs() const
{
    std::vector<std::string> d{"/data/moonlight/videos"};
    for (int i = 0; i < 8; i++) d.push_back("/mnt/usb" + std::to_string(i) + "/Videos");
    return d;
}

uint64_t Ps4Platform::nowMs() { return sceKernelGetProcessTime() / 1000; }
void Ps4Platform::sleepMs(unsigned ms) { sceKernelUsleep(ms * 1000); }

void Ps4Platform::notify(const std::string &text)
{
    // Use stack allocation like rpcs3-ps4 (heap vs stack should not matter, but let's match the reference).
    // 01.47: also memcpy instead of snprintf to avoid any printf locale/state issues.
    OrbisNotificationRequest r{};
    r.type = NotificationRequest;
    r.targetId = -1;
    const char *s = text.c_str();
    std::size_t n = text.size();
    if (n >= sizeof(r.message)) n = sizeof(r.message) - 1;
    std::memcpy(r.message, s, n);
    r.message[n] = '\0';
    sceKernelSendNotificationRequest(0, &r, sizeof(r), 0);
}

namespace {
struct ThreadStart {
    void (*fn)(void *);
    void *arg;
};
void *trampoline(void *p)
{
    ThreadStart s = *static_cast<ThreadStart *>(p);
    delete static_cast<ThreadStart *>(p);
    s.fn(s.arg);
    return nullptr;
}
}  // namespace

bool Ps4Platform::startThread(void (*fn)(void *), void *arg, const char *name)
{
    OrbisPthread t;
    auto *s = new ThreadStart{fn, arg};
    if (scePthreadCreate(&t, nullptr, trampoline, s, name) != 0) { delete s; return false; }
    scePthreadDetach(t);
    return true;
}

}  // namespace ml::ps4
