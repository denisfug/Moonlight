#include "platform/win/mpv_dyn.hpp"

#if defined(_WIN32)
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#else
#include <dlfcn.h>
#include <unistd.h>
#endif

namespace ml::win {

std::string programDir()
{
#if defined(_WIN32)
    wchar_t w[1024] = {};
    GetModuleFileNameW(nullptr, w, 1023);
    char b[3072] = {};
    WideCharToMultiByte(CP_UTF8, 0, w, -1, b, int(sizeof b) - 1, nullptr, nullptr);
    std::string s = b;
#else
    char b[2048] = {};
    if (readlink("/proc/self/exe", b, sizeof b - 1) <= 0) return ".";
    std::string s = b;
#endif
    size_t p = s.find_last_of("\\/");
    return p == std::string::npos ? "." : s.substr(0, p);
}

static Mpv load()
{
    Mpv m;
#if defined(_WIN32)
    HMODULE h = LoadLibraryW(L"libmpv-2.dll");
    auto sym = [&](const char *n) { return h ? reinterpret_cast<void *>(GetProcAddress(h, n)) : nullptr; };
    if (!h) m.error = "falta o arquivo libmpv-2.dll ao lado do programa (código " + std::to_string(GetLastError()) + ")";
#else
    void *h = dlopen("libmpv.so.2", RTLD_NOW);
    if (!h) h = dlopen("libmpv.so", RTLD_NOW);
    auto sym = [&](const char *n) { return h ? dlsym(h, n) : nullptr; };
    if (!h) m.error = "libmpv não esta instalada";
#endif
    if (!h) return m;
#define ML_SYM(f) do { m.f = reinterpret_cast<decltype(m.f)>(sym("mpv_" #f)); if (!m.f) m.error = "libmpv sem mpv_" #f; } while (0)
    ML_SYM(create); ML_SYM(initialize); ML_SYM(terminate_destroy); ML_SYM(set_option_string); ML_SYM(command);
    ML_SYM(command_async); ML_SYM(set_property_async); ML_SYM(get_property); ML_SYM(wait_event); ML_SYM(wakeup);
    ML_SYM(error_string); ML_SYM(request_log_messages); ML_SYM(render_context_create); ML_SYM(render_context_update);
    ML_SYM(render_context_render); ML_SYM(render_context_free);
#undef ML_SYM
    return m;
}

const Mpv &mpvLib()
{
    static const Mpv m = load();
    return m;
}

}  // namespace ml::win
