// Implementação Windows de host_platform (HostDisplay, HostFileSystem, HostSockets, HostPlatform).
// Usa Winsock2 no lugar de POSIX sockets, e Win32 FindFirstFile para listagem de diretórios.
// Compilado apenas quando ML_WIN=1 no CMake.
#include "platform/host/host_platform.hpp"

#ifndef NOMINMAX
#define NOMINMAX
#endif
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#include <winsock2.h>
#include <ws2tcpip.h>
#include <iphlpapi.h>

#include <chrono>
#include <cstdio>
#include <cerrno>
#include <cstring>
#include <thread>

#define STB_IMAGE_WRITE_IMPLEMENTATION
#include "stb/stb_image_write.h"

// Inicializa Winsock uma única vez.
namespace {
struct WsaInit {
    WsaInit() { WSADATA d; WSAStartup(MAKEWORD(2,2), &d); }
    ~WsaInit() { WSACleanup(); }
};
static WsaInit g_wsa;
}  // namespace

extern "C" int ml_platform_random(unsigned char *buf, size_t len)
{
    // RtlGenRandom (advapi32) — disponível desde XP, sem depender de rand_s.
    typedef BOOLEAN (WINAPI *RtlGenRandom_t)(PVOID, ULONG);
    static RtlGenRandom_t fn = (RtlGenRandom_t)GetProcAddress(
        GetModuleHandleA("advapi32.dll"), "SystemFunction036");
    if (fn && fn(buf, (ULONG)len)) return 0;
    // Fallback: pseudo-random (não criptográfico; aceitável para tests/PC).
    for (size_t i = 0; i < len; i++) buf[i] = (unsigned char)(rand() & 0xFF);
    return 0;
}

namespace ml::host {

// ---------------------------------------------------------------- display
HostDisplay::HostDisplay(int w, int h) : w_(w), h_(h), pixels_(static_cast<size_t>(w) * h, 0xFF000000u) {}

void HostDisplay::present()
{
    frames_++;
    if (!autoSaveDir.empty()) {
        char name[64];
        std::snprintf(name, sizeof name, "/frame_%04d.png", frames_);
        savePng(autoSaveDir + name);
    }
}

bool HostDisplay::savePng(const std::string &path) const
{
    std::vector<unsigned char> rgb(static_cast<size_t>(w_) * h_ * 3);
    for (size_t i = 0; i < pixels_.size(); i++) {
        uint32_t p = pixels_[i];
        rgb[i * 3]     = (p >> 16) & 0xFF;
        rgb[i * 3 + 1] = (p >>  8) & 0xFF;
        rgb[i * 3 + 2] =  p        & 0xFF;
    }
    return stbi_write_png(path.c_str(), w_, h_, 3, rgb.data(), w_ * 3) != 0;
}

// ---------------------------------------------------------------- files
namespace {
// All paths in the app are UTF-8; Windows wants UTF-16 (folder names with accents).
std::wstring wide(const std::string &s)
{
    int n = MultiByteToWideChar(CP_UTF8, 0, s.c_str(), -1, nullptr, 0);
    std::wstring w(size_t(n > 0 ? n - 1 : 0), L'\0');
    if (n > 1) MultiByteToWideChar(CP_UTF8, 0, s.c_str(), -1, &w[0], n);
    for (auto &c : w) if (c == L'/') c = L'\\';
    return w;
}
std::string utf8(const wchar_t *w)
{
    int n = WideCharToMultiByte(CP_UTF8, 0, w, -1, nullptr, 0, nullptr, nullptr);
    std::string s(size_t(n > 0 ? n - 1 : 0), '\0');
    if (n > 1) WideCharToMultiByte(CP_UTF8, 0, w, -1, &s[0], n, nullptr, nullptr);
    return s;
}
bool absolute(const std::string &p)
{
    return (p.size() > 2 && p[1] == ':' && (p[2] == '\\' || p[2] == '/')) || p.compare(0, 2, "\\\\") == 0;
}
}  // namespace

std::string HostFileSystem::map(const std::string &path) const
{
    static const std::string kAssets = "/app0/assets";
    if (!assetsRoot.empty() && path.compare(0, kAssets.size(), kAssets) == 0)
        return assetsRoot + path.substr(kAssets.size());
    return absolute(path) ? path : root_ + path;
}

bool HostFileSystem::readFile(const std::string &path, std::string &out, size_t maxBytes)
{
    FILE *f = _wfopen(wide(map(path)).c_str(), L"rb");
    if (!f) return false;
    out.clear();
    char buf[65536];
    size_t n;
    while (out.size() < maxBytes && (n = std::fread(buf, 1, sizeof buf, f)) > 0)
        out.append(buf, std::min(n, maxBytes - out.size()));
    std::fclose(f);
    return true;
}

bool HostFileSystem::writeFile(const std::string &path, const std::string &data)
{
    std::wstring to = wide(map(path)), tmp = to + L".tmp";
    FILE *f = _wfopen(tmp.c_str(), L"wb");
    if (!f) return false;
    bool ok = std::fwrite(data.data(), 1, data.size(), f) == data.size();
    ok = (std::fclose(f) == 0) && ok;
    if (ok) ok = MoveFileExW(tmp.c_str(), to.c_str(), MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH) != 0;
    if (!ok) DeleteFileW(tmp.c_str());
    return ok;
}

bool HostFileSystem::listDir(const std::string &path, std::vector<DirEntry> &out)
{
    out.clear();
    WIN32_FIND_DATAW fd;
    HANDLE h = FindFirstFileW((wide(map(path)) + L"\\*").c_str(), &fd);
    if (h == INVALID_HANDLE_VALUE) return false;
    do {
        std::string name = utf8(fd.cFileName);
        if (name == "." || name == "..") continue;
        bool isDir = (fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) != 0;
        out.push_back({name, isDir, ((uint64_t)fd.nFileSizeHigh << 32) | fd.nFileSizeLow});
    } while (FindNextFileW(h, &fd));
    FindClose(h);
    return true;
}

bool HostFileSystem::makeDirs(const std::string &path)
{
    std::wstring full = wide(map(path));
    for (size_t i = 3; i <= full.size(); i++)
        if (i == full.size() || full[i] == L'\\') CreateDirectoryW(full.substr(0, i).c_str(), nullptr);   // existing parents just fail
    DWORD a = GetFileAttributesW(full.c_str());
    return a != INVALID_FILE_ATTRIBUTES && (a & FILE_ATTRIBUTE_DIRECTORY);
}

bool HostFileSystem::exists(const std::string &path)
{
    return GetFileAttributesW(wide(map(path)).c_str()) != INVALID_FILE_ATTRIBUTES;
}

// ---------------------------------------------------------------- sockets (Winsock2)
namespace {

void setTimeoutsWin(SOCKET s, int ms)
{
    DWORD t = (DWORD)ms;
    setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, (const char *)&t, sizeof t);
    setsockopt(s, SOL_SOCKET, SO_SNDTIMEO, (const char *)&t, sizeof t);
}

class WinConn : public TcpConn {
public:
    SOCKET s;
    std::string err;
    explicit WinConn(SOCKET sock) : s(sock) {}
    ~WinConn() override { if (s != INVALID_SOCKET) closesocket(s); }
    long send(const void *buf, size_t len) override
    {
        int n = ::send(s, (const char *)buf, (int)len, 0);
        if (n == SOCKET_ERROR) err = "erro de envio";
        return (long)n;
    }
    long recv(void *buf, size_t len) override
    {
        int n = ::recv(s, (char *)buf, (int)len, 0);
        if (n == SOCKET_ERROR) err = "erro de recepção";
        return (long)n;
    }
    std::string lastError() const override { return err; }
};

class WinListener : public TcpListener {
public:
    SOCKET s;
    explicit WinListener(SOCKET sock) : s(sock) {}
    ~WinListener() override { if (s != INVALID_SOCKET) closesocket(s); }
    std::unique_ptr<TcpConn> accept(int timeoutMs, std::string *peer) override
    {
        fd_set rd;
        FD_ZERO(&rd);
        FD_SET(s, &rd);
        timeval tv{timeoutMs / 1000, (timeoutMs % 1000) * 1000};
        if (select(0, &rd, nullptr, nullptr, &tv) <= 0) return nullptr;
        sockaddr_in a{};
        int al = sizeof a;
        SOCKET c = ::accept(s, (sockaddr *)&a, &al);
        if (c == INVALID_SOCKET) return nullptr;
        setTimeoutsWin(c, 10000);
        if (peer) {
            char b[INET_ADDRSTRLEN] = "";
            inet_ntop(AF_INET, &a.sin_addr, b, sizeof b);
            *peer = b;
        }
        return std::unique_ptr<TcpConn>(new WinConn(c));
    }
};
}  // namespace

std::unique_ptr<TcpConn> HostSockets::connect(const std::string &host, int port, int timeoutMs, std::string *err)
{
    addrinfo hints{}, *res = nullptr;
    hints.ai_socktype = SOCK_STREAM;
    if (getaddrinfo(host.c_str(), std::to_string(port).c_str(), &hints, &res) != 0 || !res) {
        if (err) *err = "DNS falhou";
        return nullptr;
    }
    SOCKET s = socket(res->ai_family, res->ai_socktype, res->ai_protocol);
    bool ok = false;
    if (s != INVALID_SOCKET) {   // connect() alone would wait ~21 s for a dead server
        setTimeoutsWin(s, timeoutMs);
        u_long nb = 1;
        ioctlsocket(s, FIONBIO, &nb);
        ok = ::connect(s, res->ai_addr, (int)res->ai_addrlen) == 0;
        if (!ok && WSAGetLastError() == WSAEWOULDBLOCK) {
            fd_set wr, ex;
            FD_ZERO(&wr); FD_ZERO(&ex);
            FD_SET(s, &wr); FD_SET(s, &ex);
            int ms = timeoutMs > 0 && timeoutMs < 6000 ? timeoutMs : 6000;
            timeval tv{ms / 1000, (ms % 1000) * 1000};
            ok = select(0, nullptr, &wr, &ex, &tv) > 0 && FD_ISSET(s, &wr) && !FD_ISSET(s, &ex);
        }
        nb = 0;
        ioctlsocket(s, FIONBIO, &nb);
    }
    freeaddrinfo(res);
    if (!ok) {
        if (err) *err = "conexão recusada";
        if (s != INVALID_SOCKET) closesocket(s);
        return nullptr;
    }
    return std::unique_ptr<TcpConn>(new WinConn(s));
}

std::unique_ptr<TcpListener> HostSockets::listen(int port, std::string *err)
{
    SOCKET s = socket(AF_INET, SOCK_STREAM, 0);
    int one = 1;
    setsockopt(s, SOL_SOCKET, SO_REUSEADDR, (const char *)&one, sizeof one);
    sockaddr_in a{};
    a.sin_family = AF_INET;
    a.sin_port = htons((u_short)port);
    a.sin_addr.s_addr = htonl(INADDR_ANY);
    if (s == INVALID_SOCKET || bind(s, (sockaddr *)&a, sizeof a) != 0 || ::listen(s, 8) != 0) {
        if (err) *err = "porta ocupada";
        if (s != INVALID_SOCKET) closesocket(s);
        return nullptr;
    }
    return std::unique_ptr<TcpListener>(new WinListener(s));
}

std::string HostSockets::localAddress()
{
    // Conecta a um endereço externo para descobrir o IP local.
    SOCKET s = socket(AF_INET, SOCK_DGRAM, 0);
    if (s == INVALID_SOCKET) return "127.0.0.1";
    sockaddr_in a{};
    a.sin_family = AF_INET;
    a.sin_port = htons(80);
    inet_pton(AF_INET, "8.8.8.8", &a.sin_addr);
    ::connect(s, (sockaddr *)&a, sizeof a);
    sockaddr_in local{};
    int len = sizeof local;
    getsockname(s, (sockaddr *)&local, &len);
    closesocket(s);
    char b[INET_ADDRSTRLEN] = "127.0.0.1";
    inet_ntop(AF_INET, &local.sin_addr, b, sizeof b);
    return b;
}

// ---------------------------------------------------------------- audio (stub — sem SDL_Audio aqui)
namespace {
class HostAudioOut : public AudioOut {
public:
    HostAudioOut(bool realtime, std::string dump) : realtime_(realtime), dumpPath_(std::move(dump)) {}
    bool open() override
    {
        if (!dumpPath_.empty()) f_ = std::fopen(dumpPath_.c_str(), "ab");
        return true;
    }
    int framesPerBlock() const override { return 1024; }
    bool write(const int16_t *s) override
    {
        if (f_) std::fwrite(s, 4, 1024, f_);
        std::this_thread::sleep_for(std::chrono::microseconds(realtime_ ? 21333 : 2000));
        return true;
    }
    void close() override
    {
        if (f_) std::fclose(f_);
        f_ = nullptr;
    }
private:
    bool realtime_;
    std::string dumpPath_;
    FILE *f_ = nullptr;
};
}  // namespace

// ---------------------------------------------------------------- platform
HostPlatform::HostPlatform(std::string sandbox, std::string assetsRoot, int w, int h)
    : display_(w, h), fs_(std::move(sandbox))
{
    fs_.assetsRoot = std::move(assetsRoot);
}

std::unique_ptr<AudioOut> HostPlatform::makeAudioOut()
{
    return std::unique_ptr<AudioOut>(new HostAudioOut(realtimeAudio, audioDumpPath));
}

uint64_t HostPlatform::nowMs()
{
    using namespace std::chrono;
    return static_cast<uint64_t>(duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count());
}

void HostPlatform::sleepMs(unsigned ms) { std::this_thread::sleep_for(std::chrono::milliseconds(ms)); }

void HostPlatform::notify(const std::string &text)
{
    notifications.push_back(text);
    std::fprintf(stderr, "[notify] %s\n", text.c_str());
}

bool HostPlatform::startThread(void (*fn)(void *), void *arg, const char *)
{
    std::thread(fn, arg).detach();
    return true;
}

}  // namespace ml::host
