// Entry point of the PC version (Windows, SDL2).
//   --data=DIR --assets=DIR   other folders
//   --script="ms:ACTION;..."  automated check used by CI: UP DOWN LEFT RIGHT ENTER ESC SPACE FIND SIDE,
//                             TAP=x,y  TYPE=text  SHOT=file.png  QUIT  (ms counts from the start)
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#ifdef _WIN32
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#include <shlobj.h>
#endif

#include "app/app.hpp"
#include "platform/win/mpv_dyn.hpp"
#include "platform/win/win_platform.hpp"
#include "stb/stb_image_write.h"

#ifndef ML_VERSION
#define ML_VERSION "dev"
#endif

static std::string defaultDataDir()
{
#ifdef _WIN32
    wchar_t w[MAX_PATH] = {};
    char b[MAX_PATH * 3] = {};
    if (SUCCEEDED(SHGetFolderPathW(nullptr, CSIDL_APPDATA, nullptr, 0, w)) &&
        WideCharToMultiByte(CP_UTF8, 0, w, -1, b, int(sizeof b), nullptr, nullptr) > 0)
        return std::string(b) + "\\Moonlight";
    return ml::win::programDir() + "\\dados";
#else
    const char *home = std::getenv("HOME");
    return std::string(home ? home : ".") + "/.moonlight";
#endif
}

#ifdef _WIN32
// A crash leaves its place in moonlight.log (offsets inside the program), so it can be found later.
static LONG WINAPI onCrash(EXCEPTION_POINTERS *e)
{
    char *base = reinterpret_cast<char *>(GetModuleHandleW(nullptr));
    std::fprintf(stderr, "FECHOU SOZINHO: codigo %08lx em %llx\n", e->ExceptionRecord->ExceptionCode,
                 (unsigned long long)(static_cast<char *>(e->ExceptionRecord->ExceptionAddress) - base));
    void *f[32];
    int n = CaptureStackBackTrace(0, 32, f, nullptr);
    for (int i = 0; i < n; i++) std::fprintf(stderr, "  %llx\n", (unsigned long long)(static_cast<char *>(f[i]) - base));
    return EXCEPTION_EXECUTE_HANDLER;
}
#endif

struct Step { uint64_t at; std::string what; };

static std::vector<Step> parseScript(const std::string &s)
{
    std::vector<Step> v;
    size_t p = 0;
    while (p < s.size()) {
        size_t e = s.find(';', p);
        if (e == std::string::npos) e = s.size();
        std::string one = s.substr(p, e - p);
        p = e + 1;
        size_t c = one.find(':');
        if (c != std::string::npos) v.push_back({std::strtoull(one.c_str(), nullptr, 10), one.substr(c + 1)});
    }
    return v;
}

static bool runStep(const std::string &w, ml::win::WinPlatform &pf, ml::App &app)
{
    static const struct { const char *n; uint32_t b; } keys[] = {
        {"UP", ml::BtnUp}, {"DOWN", ml::BtnDown}, {"LEFT", ml::BtnLeft}, {"RIGHT", ml::BtnRight}, {"ENTER", ml::BtnCross},
        {"ESC", ml::BtnCircle}, {"SPACE", ml::BtnSquare}, {"FIND", ml::BtnOptions}, {"E", ml::BtnTriangle}, {"NEXT", ml::BtnR1}};
    for (const auto &k : keys) if (w == k.n) { pf.winInput().push(k.b); return true; }
    ml::UiEvent e;
    if (w.compare(0, 4, "TAP=") == 0) {
        e.kind = ml::UiEvent::Tap;
        std::sscanf(w.c_str() + 4, "%d,%d", &e.x, &e.y);
        pf.winInput().push(e);
    } else if (w.compare(0, 5, "TYPE=") == 0) {
        e.kind = ml::UiEvent::Type;
        e.text = w.substr(5);
        pf.winInput().push(e);
    } else if (w.compare(0, 5, "SHOT=") == 0) {
        ml::Framebuffer fb = pf.winDisplay().backBuffer();
        std::vector<unsigned char> rgb(size_t(fb.width) * fb.height * 3);
        for (size_t i = 0; i < size_t(fb.width) * fb.height; i++) {
            uint32_t p = fb.pixels[i];
            rgb[i * 3] = (p >> 16) & 255; rgb[i * 3 + 1] = (p >> 8) & 255; rgb[i * 3 + 2] = p & 255;
        }
        stbi_write_png(w.c_str() + 5, fb.width, fb.height, 3, rgb.data(), fb.width * 3);
        std::fprintf(stderr, "[teste] %s | %s | %s | som=%d pos=%lld dur=%lld %s\n", w.c_str() + 5, app.currentTitle().c_str(), app.currentState().c_str(),
                     int(app.audio.state()), (long long)app.audio.getPosition(), (long long)app.audio.getDuration(), app.audio.lastError().c_str());
    } else if (w == "QUIT") return false;
    return true;
}

int main(int argc, char **argv)
{
    std::string dataDir = defaultDataDir(), assetsDir = ml::win::programDir() + "/assets", script;
    for (int i = 1; i < argc; i++) {
        if (std::strncmp(argv[i], "--data=", 7) == 0) dataDir = argv[i] + 7;
        if (std::strncmp(argv[i], "--assets=", 9) == 0) assetsDir = argv[i] + 9;
        if (std::strncmp(argv[i], "--script=", 9) == 0) script = argv[i] + 9;
    }
#ifdef _WIN32
    SetUnhandledExceptionFilter(onCrash);
#endif
    ml::win::WinPlatform platform(dataDir, assetsDir);
    platform.fs().makeDirs(dataDir);
#ifdef _WIN32
    {   // no console window: messages go to a file the user can send
        std::string log = dataDir + "\\moonlight.log";
        wchar_t w[1024] = {};
        MultiByteToWideChar(CP_UTF8, 0, log.c_str(), -1, w, 1023);
        if (_wfreopen(w, L"w", stderr)) std::setvbuf(stderr, nullptr, _IONBF, 0);
    }
#endif
    std::fprintf(stderr, "Moonlight PC %s\n  dados: %s\n  assets: %s\n  mpv: %s\n", ML_VERSION, dataDir.c_str(), assetsDir.c_str(),
                 ml::win::mpvLib().ok() ? "ok" : ml::win::mpvLib().error.c_str());

    std::string err;
    bool ok = platform.initWindow(&err);
    ml::App app(platform);
    ok = ok && app.init(&err);
    if (!ok) {
        std::fprintf(stderr, "ERRO: %s\n", err.c_str());
        SDL_ShowSimpleMessageBox(SDL_MESSAGEBOX_ERROR, "Moonlight", ("O Moonlight n\xC3\xA3o conseguiu abrir: " + err).c_str(), nullptr);
        return 1;
    }
    app.showIntroIfEnabled();

    std::vector<Step> steps = parseScript(script);
    size_t next = 0;
    const uint64_t t0 = platform.nowMs();
    for (unsigned n = 0;; n++) {
        if (!platform.pollEvents()) break;
        while (next < steps.size() && platform.nowMs() - t0 >= steps[next].at)
            if (!runStep(steps[next++].what, platform, app)) return 0;
        if (n < 5 || n % 60 == 0) app.dirty();
        app.frame();
        platform.sleepMs(app.renderedLastFrame() ? 1 : 12);
    }
    return 0;
}
