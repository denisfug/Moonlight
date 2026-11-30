// Stub de WinVideoEngine para builds sem libmpv (ex: cross-compile MinGW).
// Vídeo não reproduz; todas as outras funcionalidades (música, rádio, UI) funcionam normalmente.
#include "platform/win/win_video.hpp"

namespace ml::win {

WinVideoEngine::WinVideoEngine()  = default;
WinVideoEngine::~WinVideoEngine() = default;

void WinVideoEngine::setRequestHeaders(const std::vector<std::pair<std::string, std::string>> &) {}

bool WinVideoEngine::open(const std::string &, std::string *error) {
    if (error) *error = "Reprodução de vídeo não disponível nesta build Windows.";
    status_ = "sem suporte a vídeo";
    return false;
}

void WinVideoEngine::pause()          {}
void WinVideoEngine::resume()         {}
void WinVideoEngine::stop()           { finished_ = true; }
bool WinVideoEngine::seek(int64_t)    { return false; }
int64_t WinVideoEngine::positionMs()  { return 0; }
int64_t WinVideoEngine::durationMs()  { return 0; }
bool WinVideoEngine::paused()         { return false; }
bool WinVideoEngine::finished()       { return finished_.load(); }
bool WinVideoEngine::updateFrame(Framebuffer) { return false; }
std::string WinVideoEngine::status()  { return status_; }

std::string WinVideoEngine::diagnostics() {
    return "VideoEngine: stub (libmpv não disponível nesta build)";
}

// Funções privadas — nunca chamadas pelo stub
void WinVideoEngine::onUpdate(void *)  {}
bool WinVideoEngine::startEventThread(){ return false; }
void WinVideoEngine::joinEventThread() {}
void WinVideoEngine::eventLoop()       {}

}  // namespace ml::win
