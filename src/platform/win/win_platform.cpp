// Windows desktop platform — SDL2 Display + Input sobre HostPlatform.
#include "platform/win/win_platform.hpp"
#include "platform/win/mpv_dyn.hpp"
#include "platform/win/win_video.hpp"

#include <algorithm>
#include <cstdio>
#include <cstring>

// musicDirs(): descobre as pastas de música do sistema operacional.
// Linux/macOS: lê XDG_MUSIC_DIR de ~/.config/user-dirs.dirs, cai em $HOME/Music.
// Windows:     usa SHGetFolderPathW(CSIDL_MYMUSIC) — compatível com MinGW e MSVC;
//              fallback: SHGetKnownFolderPath(FOLDERID_Music) em compiladores modernos.
// Retorna apenas diretórios que existam no sistema de arquivos.
#if defined(_WIN32)
#  ifndef NOMINMAX
#    define NOMINMAX
#  endif
#  ifndef WIN32_LEAN_AND_MEAN
#    define WIN32_LEAN_AND_MEAN
#  endif
#  include <windows.h>
#  include <shlobj.h>   // SHGetFolderPathW (CSIDL_MYMUSIC), SHGetKnownFolderPath, FOLDERID_Music
#  include <wchar.h>
#else
// Linux / macOS — usa cstdlib/cstdio, já incluídos acima.
#  include <unistd.h>
#  include <sys/stat.h>
#endif

namespace ml::win {

// ================================================================ WinDisplay

WinDisplay::WinDisplay(SDL_Window *win, int w, int h)
    : win_(win), w_(w), h_(h), pixels_(static_cast<size_t>(w) * h, 0xFF000000u)
{
    renderer_ = SDL_CreateRenderer(win_, -1,
        SDL_RENDERER_ACCELERATED | SDL_RENDERER_PRESENTVSYNC);
    if (!renderer_)
        renderer_ = SDL_CreateRenderer(win_, -1, SDL_RENDERER_SOFTWARE);

    SDL_RenderSetLogicalSize(renderer_, w_, h_);   // keeps 16:9, borders when the window is not

    // ARGB8888 = 0xAARRGGBB em memória little-endian — igual ao Canvas do Moonlight.
    texture_ = SDL_CreateTexture(renderer_,
        SDL_PIXELFORMAT_ARGB8888,
        SDL_TEXTUREACCESS_STREAMING,
        w_, h_);
}

WinDisplay::~WinDisplay()
{
    if (texture_)  SDL_DestroyTexture(texture_);
    if (renderer_) SDL_DestroyRenderer(renderer_);
    // A janela é destruída pelo WinPlatform.
}

void WinDisplay::present()
{
    if (!texture_ || !renderer_) return;
    SDL_UpdateTexture(texture_, nullptr, pixels_.data(), w_ * 4);
    SDL_SetRenderDrawColor(renderer_, 253, 240, 213, 255);
    SDL_RenderClear(renderer_);
    SDL_RenderCopy(renderer_, texture_, nullptr, nullptr);
    SDL_RenderPresent(renderer_);
}

void WinDisplay::toPage(int wx, int wy, int *x, int *y) const
{
    float fx = 0, fy = 0;
    SDL_RenderWindowToLogical(renderer_, wx, wy, &fx, &fy);
    *x = int(fx);
    *y = int(fy);
}

// ================================================================ WinInput

WinInput::WinInput()
{
    // Abre o primeiro controle disponível (DualShock 4, DualSense, Xbox…)
    for (int i = 0; i < SDL_NumJoysticks(); i++) {
        if (SDL_IsGameController(i)) {
            gc_ = SDL_GameControllerOpen(i);
            if (gc_) {
                std::fprintf(stderr, "[win] controle: %s\n",
                    SDL_GameControllerName(gc_));
                break;
            }
        }
    }
    state_.connected = true;
}

WinInput::~WinInput()
{
    if (gc_) SDL_GameControllerClose(gc_);
}

uint32_t WinInput::sdlButtonToMl(SDL_GameControllerButton b) const
{
    // DualShock 4 / DualSense: SDL mapeia Cross→A, Circle→B, Square→X, Triangle→Y
    switch (b) {
        case SDL_CONTROLLER_BUTTON_DPAD_UP:        return BtnUp;
        case SDL_CONTROLLER_BUTTON_DPAD_DOWN:      return BtnDown;
        case SDL_CONTROLLER_BUTTON_DPAD_LEFT:      return BtnLeft;
        case SDL_CONTROLLER_BUTTON_DPAD_RIGHT:     return BtnRight;
        case SDL_CONTROLLER_BUTTON_A:              return BtnCross;
        case SDL_CONTROLLER_BUTTON_B:              return BtnCircle;
        case SDL_CONTROLLER_BUTTON_X:              return BtnSquare;
        case SDL_CONTROLLER_BUTTON_Y:              return BtnTriangle;
        case SDL_CONTROLLER_BUTTON_LEFTSHOULDER:   return BtnL1;
        case SDL_CONTROLLER_BUTTON_RIGHTSHOULDER:  return BtnR1;
        case SDL_CONTROLLER_BUTTON_BACK:           return BtnOptions;
        case SDL_CONTROLLER_BUTTON_START:          return BtnOptions;
        case SDL_CONTROLLER_BUTTON_LEFTSTICK:      return BtnL3;
        case SDL_CONTROLLER_BUTTON_RIGHTSTICK:     return BtnR3;
        default: return 0;
    }
}

// Keyboard shortcuts (the hint bar shows the same keys, see pillLabel in ui/widgets.cpp).
void WinInput::key(const SDL_KeyboardEvent &k)
{
    const SDL_Keycode c = k.keysym.sym;
    const bool ctrl = (k.keysym.mod & KMOD_CTRL) != 0;
    if (c == SDLK_F11 || (c == SDLK_RETURN && (k.keysym.mod & KMOD_ALT))) {
        if (k.repeat) return;
        if (SDL_Window *w = SDL_GetWindowFromID(k.windowID))
            SDL_SetWindowFullscreen(w, (SDL_GetWindowFlags(w) & SDL_WINDOW_FULLSCREEN_DESKTOP) ? 0 : SDL_WINDOW_FULLSCREEN_DESKTOP);
        return;
    }
    switch (c) {   // same meaning everywhere
    case SDLK_UP: push(BtnUp); return;
    case SDLK_DOWN: push(BtnDown); return;
    case SDLK_LEFT: push(BtnLeft); return;
    case SDLK_RIGHT: push(BtnRight); return;
    case SDLK_ESCAPE: if (!k.repeat) push(BtnCircle); return;
    default: break;
    }
    if (typing_) {
        if (c == SDLK_RETURN || c == SDLK_KP_ENTER) { if (!k.repeat) push(BtnOptions); return; }
        if (c == SDLK_BACKSPACE) { UiEvent e; e.kind = UiEvent::Backspace; push(e); return; }
        if (ctrl && c == SDLK_v) {
            if (char *t = SDL_GetClipboardText()) {
                UiEvent e;
                e.kind = UiEvent::Paste;
                e.text = t;
                SDL_free(t);
                push(e);
            }
        }
        return;   // letters arrive as SDL_TEXTINPUT
    }
    if (c == SDLK_MINUS || c == SDLK_KP_MINUS) { push(BtnL2); return; }
    if (c == SDLK_EQUALS || c == SDLK_PLUS || c == SDLK_KP_PLUS) { push(BtnR2); return; }
    if (k.repeat) return;
    switch (c) {
    case SDLK_RETURN: case SDLK_KP_ENTER: push(BtnCross); break;
    case SDLK_BACKSPACE: push(BtnCircle); break;
    case SDLK_SPACE: case SDLK_AUDIOPLAY: push(BtnSquare); break;
    case SDLK_a: case SDLK_PAGEUP: case SDLK_AUDIOPREV: push(BtnL1); break;
    case SDLK_d: case SDLK_PAGEDOWN: case SDLK_AUDIONEXT: push(BtnR1); break;
    case SDLK_e: push(BtnTriangle); break;
    case SDLK_f: case SDLK_SLASH: case SDLK_F3: push(BtnOptions); break;
    case SDLK_r: push(BtnR3); break;
    default: break;
    }
}

bool WinInput::nextEvent(UiEvent *e)
{
    if (queue_.empty()) return false;
    *e = queue_.front();
    queue_.erase(queue_.begin());
    return true;
}

bool WinInput::pollEvents()
{
    SDL_Event ev;
    while (SDL_PollEvent(&ev)) {
        switch (ev.type) {
        case SDL_QUIT:
            quit = true;
            return false;
        case SDL_KEYDOWN: key(ev.key); break;
        case SDL_TEXTINPUT:
            if (typing_) { UiEvent e; e.kind = UiEvent::Type; e.text = ev.text.text; push(e); }
            break;
        case SDL_MOUSEWHEEL: {
            bool side = (SDL_GetModState() & KMOD_SHIFT) != 0;
            if (ev.wheel.y > 0) push(side ? BtnLeft : BtnUp);
            if (ev.wheel.y < 0) push(side ? BtnRight : BtnDown);
            if (ev.wheel.x < 0) push(BtnLeft);
            if (ev.wheel.x > 0) push(BtnRight);
            break;
        }
        case SDL_MOUSEBUTTONDOWN:
            if (ev.button.button == SDL_BUTTON_LEFT) {
                // the renderer's logical size already converts mouse events to page coordinates
                UiEvent e;
                e.kind = UiEvent::Tap;
                e.x = ev.button.x;
                e.y = ev.button.y;
                push(e);
            }
            if (ev.button.button == SDL_BUTTON_RIGHT || ev.button.button == SDL_BUTTON_X1) push(BtnCircle);
            break;
        case SDL_CONTROLLERDEVICEADDED:
            if (!gc_ && SDL_IsGameController(ev.cdevice.which)) gc_ = SDL_GameControllerOpen(ev.cdevice.which);
            break;
        case SDL_CONTROLLERDEVICEREMOVED:
            if (gc_ && SDL_GameControllerGetJoystick(gc_) == SDL_JoystickFromInstanceID(ev.cdevice.which)) {
                SDL_GameControllerClose(gc_);
                gc_ = nullptr;
            }
            break;
        default: break;
        }
    }
    // controller: the held state, so holding a direction repeats like on the PS4
    state_.buttons = 0;
    state_.lx = state_.ly = 128;
    if (gc_) {
        for (int b = 0; b < SDL_CONTROLLER_BUTTON_MAX; b++)
            if (SDL_GameControllerGetButton(gc_, SDL_GameControllerButton(b))) state_.buttons |= sdlButtonToMl(SDL_GameControllerButton(b));
        state_.lx = uint8_t((SDL_GameControllerGetAxis(gc_, SDL_CONTROLLER_AXIS_LEFTX) + 32768) >> 8);
        state_.ly = uint8_t((SDL_GameControllerGetAxis(gc_, SDL_CONTROLLER_AXIS_LEFTY) + 32768) >> 8);
        if (SDL_GameControllerGetAxis(gc_, SDL_CONTROLLER_AXIS_TRIGGERLEFT) > 16384) state_.buttons |= BtnL2;
        if (SDL_GameControllerGetAxis(gc_, SDL_CONTROLLER_AXIS_TRIGGERRIGHT) > 16384) state_.buttons |= BtnR2;
    }
    return true;
}

PadState WinInput::read() { return state_; }

// ================================================================ WinPlatform

WinPlatform::WinPlatform(const std::string &sandbox, const std::string &assetsDir,
                         int w, int h)
    : host::HostPlatform(sandbox, assetsDir, w, h), dataDir_(sandbox), w_(w), h_(h)
{
}

WinPlatform::~WinPlatform()
{
    winDisplay_.reset();
    if (window_) SDL_DestroyWindow(window_);
    SDL_Quit();
}

// ================================================================ musicDirs

#if defined(_WIN32)
// Converte wstring UTF-16 → string UTF-8 sem dependência de <codecvt> (deprecated em C++17).
static std::string wstrToUtf8(const wchar_t *ws)
{
    if (!ws || !*ws) return {};
    int n = WideCharToMultiByte(CP_UTF8, 0, ws, -1, nullptr, 0, nullptr, nullptr);
    if (n <= 0) return {};
    std::string s(static_cast<size_t>(n - 1), '\0');
    WideCharToMultiByte(CP_UTF8, 0, ws, -1, s.data(), n, nullptr, nullptr);
    return s;
}
#endif

#if defined(_WIN32)
static std::wstring utf8ToW(const std::string &s)
{
    int n = MultiByteToWideChar(CP_UTF8, 0, s.c_str(), -1, nullptr, 0);
    std::wstring w(size_t(n > 0 ? n - 1 : 0), L'\0');
    if (n > 1) MultiByteToWideChar(CP_UTF8, 0, s.c_str(), -1, &w[0], n);
    return w;
}
#endif

// Verifica se um caminho é um diretório existente.
static bool isDir(const std::string &path)
{
    if (path.empty()) return false;
#if defined(_WIN32)
    DWORD attrs = GetFileAttributesW(utf8ToW(path).c_str());
    return attrs != INVALID_FILE_ATTRIBUTES && (attrs & FILE_ATTRIBUTE_DIRECTORY);
#else
    struct stat st{};
    return stat(path.c_str(), &st) == 0 && S_ISDIR(st.st_mode);
#endif
}

#if !defined(_WIN32)
// Lê o valor de XDG_MUSIC_DIR em ~/.config/user-dirs.dirs.
// Formato da linha: XDG_MUSIC_DIR="$HOME/Música" ou XDG_MUSIC_DIR="/caminho/absoluto"
static std::string readXdgMusicDir()
{
    const char *home = std::getenv("HOME");
    if (!home) return {};

    // Tenta XDG_CONFIG_HOME primeiro, depois ~/.config
    const char *cfg = std::getenv("XDG_CONFIG_HOME");
    std::string configFile;
    if (cfg && *cfg) {
        configFile = std::string(cfg) + "/user-dirs.dirs";
    } else {
        configFile = std::string(home) + "/.config/user-dirs.dirs";
    }

    FILE *f = std::fopen(configFile.c_str(), "r");
    if (!f) return {};

    char line[512];
    std::string result;
    while (std::fgets(line, sizeof(line), f)) {
        // Ignora comentários
        const char *p = line;
        while (*p == ' ' || *p == '\t') ++p;
        if (*p == '#') continue;

        // Procura XDG_MUSIC_DIR=
        if (std::strncmp(p, "XDG_MUSIC_DIR=", 14) != 0) continue;
        p += 14;

        // Remove aspas
        if (*p == '"') ++p;
        std::string val;
        while (*p && *p != '"' && *p != '\n' && *p != '\r') {
            val += *p++;
        }

        // Expande $HOME
        if (val.rfind("$HOME", 0) == 0) {
            val = std::string(home) + val.substr(5);
        }
        result = val;
        break;
    }
    std::fclose(f);
    return result;
}
#endif

std::vector<std::string> WinPlatform::musicDirs() const
{
    std::vector<std::string> dirs{dataDir_ + "/music"};

#if defined(_WIN32)
    // Windows: pasta Música conhecida pelo shell.
    // SHGetFolderPathW + CSIDL_MYMUSIC: disponível em MinGW antigo e MSVC.
    {
        wchar_t buf[MAX_PATH] = {};
        HRESULT hr = SHGetFolderPathW(nullptr, CSIDL_MYMUSIC, nullptr, SHGFP_TYPE_CURRENT, buf);
        if (SUCCEEDED(hr)) {
            std::string utf8 = wstrToUtf8(buf);
            if (!utf8.empty() && isDir(utf8))
                dirs.push_back(utf8);
        }
    }
    // Fallback: %USERPROFILE%\Music (caso SHGetFolderPathW falhe ou retorne vazio)
    if (dirs.size() < 2) {
        const char *profile = std::getenv("USERPROFILE");
        if (profile) {
            std::string candidate = std::string(profile) + "\\Music";
            if (isDir(candidate)) dirs.push_back(candidate);
        }
    }
#else
    // Linux / macOS
    // 1. XDG_MUSIC_DIR definido como variável de ambiente (raro mas válido)
    const char *xdgEnv = std::getenv("XDG_MUSIC_DIR");
    if (xdgEnv && *xdgEnv && isDir(xdgEnv)) {
        dirs.push_back(xdgEnv);
        return dirs;   // variável de ambiente tem prioridade
    }

    // 2. Lê ~/.config/user-dirs.dirs
    std::string xdgFile = readXdgMusicDir();
    if (!xdgFile.empty() && isDir(xdgFile)) {
        dirs.push_back(xdgFile);
    }

    // 3. Fallback: $HOME/Music e $HOME/Música (nome localizado)
    const char *home = std::getenv("HOME");
    if (home) {
        for (const char *name : {"Music", "Música", "Musica", "music"}) {
            std::string candidate = std::string(home) + "/" + name;
            if (isDir(candidate) &&
                std::find(dirs.begin(), dirs.end(), candidate) == dirs.end()) {
                dirs.push_back(candidate);
            }
        }
    }
#endif
    return dirs;
}

bool WinPlatform::initWindow(std::string *err)
{
    SDL_SetHint(SDL_HINT_RENDER_SCALE_QUALITY, "1");
    SDL_SetHint(SDL_HINT_WINDOWS_DPI_AWARENESS, "permonitorv2");
    if (SDL_Init(SDL_INIT_VIDEO | SDL_INIT_GAMECONTROLLER) != 0) {
        if (err) *err = std::string("SDL_Init falhou: ") + SDL_GetError();
        return false;
    }
    SDL_InitSubSystem(SDL_INIT_AUDIO);   // no sound card is not a reason to stay closed
    // The page is 1920x1080; the window takes what fits on the screen, 16:9.
    SDL_Rect use{0, 0, 1280, 720};
    SDL_GetDisplayUsableBounds(0, &use);
    int ww = std::min(1600, use.w * 94 / 100), wh = ww * 9 / 16;
    if (wh > use.h * 88 / 100) { wh = use.h * 88 / 100; ww = wh * 16 / 9; }
    window_ = SDL_CreateWindow("Moonlight", SDL_WINDOWPOS_CENTERED, SDL_WINDOWPOS_CENTERED, ww, wh,
                               SDL_WINDOW_SHOWN | SDL_WINDOW_RESIZABLE | SDL_WINDOW_ALLOW_HIGHDPI);
    if (!window_) {
        if (err) *err = std::string("SDL_CreateWindow falhou: ") + SDL_GetError();
        return false;
    }
    SDL_SetWindowMinimumSize(window_, 640, 360);
    winDisplay_ = std::unique_ptr<WinDisplay>(new WinDisplay(window_, w_, h_));
    SDL_StartTextInput();
    return true;
}

void WinPlatform::notify(const std::string &text) { std::fprintf(stderr, "[moonlight] %s\n", text.c_str()); }

// ================================================================ som (SDL)
namespace {
class SdlAudioOut : public AudioOut {
public:
    ~SdlAudioOut() override { close(); }
    bool open() override
    {
        SDL_AudioSpec want{}, have{};
        want.freq = 48000;
        want.format = AUDIO_S16SYS;
        want.channels = 2;
        want.samples = 1024;
        dev_ = SDL_OpenAudioDevice(nullptr, 0, &want, &have, 0);   // SDL converts to what the card wants
        if (dev_) SDL_PauseAudioDevice(dev_, 0);
        return dev_ != 0;
    }
    int framesPerBlock() const override { return 1024; }
    bool write(const int16_t *s) override
    {
        const Uint32 bytes = 1024 * 4;
        // about 85 ms queued: short enough for pause, long enough for a busy PC
        for (int i = 0; i < 400 && SDL_GetQueuedAudioSize(dev_) > bytes * 3; i++) SDL_Delay(3);
        return SDL_QueueAudio(dev_, s, bytes) == 0;
    }
    void close() override
    {
        if (!dev_) return;
        for (int i = 0; i < 40 && SDL_GetQueuedAudioSize(dev_) > 0; i++) SDL_Delay(3);
        SDL_CloseAudioDevice(dev_);
        dev_ = 0;
    }

private:
    SDL_AudioDeviceID dev_ = 0;
};
}  // namespace

std::unique_ptr<AudioOut> WinPlatform::makeAudioOut() { return std::unique_ptr<AudioOut>(new SdlAudioOut()); }

std::unique_ptr<VideoEngine> WinPlatform::makeVideoEngine()
{
    if (!mpvLib().ok()) return nullptr;
    return std::unique_ptr<VideoEngine>(new WinVideoEngine());
}
std::unique_ptr<VideoEngine> WinPlatform::makeFileAudio()
{
    if (!mpvLib().ok()) return nullptr;
    return std::unique_ptr<VideoEngine>(new WinVideoEngine(true));
}
bool WinPlatform::playsAllAudio() const { return mpvLib().ok(); }
std::string WinPlatform::videoEngineError() { return mpvLib().error; }

std::vector<std::string> WinPlatform::videoDirs() const
{
    std::vector<std::string> v{dataDir_ + "/videos"};
#if defined(_WIN32)
    wchar_t buf[MAX_PATH] = {};
    if (SUCCEEDED(SHGetFolderPathW(nullptr, CSIDL_MYVIDEO, nullptr, SHGFP_TYPE_CURRENT, buf))) v.push_back(wstrToUtf8(buf));
#endif
    return v;
}

bool WinPlatform::pollEvents() { return winInput_.pollEvents(); }

}  // namespace ml::win
