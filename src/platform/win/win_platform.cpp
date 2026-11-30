// Windows desktop platform — SDL2 Display + Input sobre HostPlatform.
#include "platform/win/win_platform.hpp"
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
    SDL_RenderCopy(renderer_, texture_, nullptr, nullptr);
    SDL_RenderPresent(renderer_);
}

void WinDisplay::resize(int w, int h)
{
    if (w == w_ && h == h_) return;
    w_ = w; h_ = h;
    pixels_.assign(static_cast<size_t>(w) * h, 0xFF000000u);
    if (texture_) { SDL_DestroyTexture(texture_); texture_ = nullptr; }
    if (renderer_) {
        texture_ = SDL_CreateTexture(renderer_,
            SDL_PIXELFORMAT_ARGB8888, SDL_TEXTUREACCESS_STREAMING, w_, h_);
    }
}

// ================================================================ WinInput

WinInput::WinInput()
{
    SDL_InitSubSystem(SDL_INIT_GAMECONTROLLER);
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

bool WinInput::pollEvents()
{
    // Zera botões a cada poll — o App::frame() chama read() logo depois.
    // Mantemos apenas o estado do eixo analógico (lx/ly).
    state_.buttons = 0;

    SDL_Event ev;
    while (SDL_PollEvent(&ev)) {
        switch (ev.type) {
        case SDL_QUIT:
            quit = true;
            return false;

        // ---- teclado ----
        case SDL_KEYDOWN: {
            switch (ev.key.keysym.sym) {
            case SDLK_UP:        state_.buttons |= BtnUp;      break;
            case SDLK_DOWN:      state_.buttons |= BtnDown;    break;
            case SDLK_LEFT:      state_.buttons |= BtnLeft;    break;
            case SDLK_RIGHT:     state_.buttons |= BtnRight;   break;
            case SDLK_RETURN:
            case SDLK_KP_ENTER:  state_.buttons |= BtnCross;   break;
            case SDLK_BACKSPACE:
            case SDLK_ESCAPE:    state_.buttons |= BtnCircle;  break;
            case SDLK_PAGEUP:    state_.buttons |= BtnL1;      break;
            case SDLK_PAGEDOWN:  state_.buttons |= BtnR1;      break;
            case SDLK_TAB:       state_.buttons |= BtnR1;      break;
            case SDLK_SPACE:     state_.buttons |= BtnCross;   break;
            case SDLK_F1:        state_.buttons |= BtnTriangle; break;
            case SDLK_F4:        state_.buttons |= BtnOptions; break;
            case SDLK_F11:
                // Alterna tela cheia (a janela é acessada via evento window ID)
                {
                    SDL_Window *w = SDL_GetWindowFromID(ev.key.windowID);
                    if (w) {
                        Uint32 flags = SDL_GetWindowFlags(w);
                        SDL_SetWindowFullscreen(w,
                            (flags & SDL_WINDOW_FULLSCREEN_DESKTOP)
                                ? 0 : SDL_WINDOW_FULLSCREEN_DESKTOP);
                    }
                }
                break;
            default: break;
            }
            break;
        }

        // ---- mouse (scroll = navegar) ----
        case SDL_MOUSEWHEEL:
            if (ev.wheel.y > 0) state_.buttons |= BtnUp;
            if (ev.wheel.y < 0) state_.buttons |= BtnDown;
            if (ev.wheel.x < 0) state_.buttons |= BtnLeft;
            if (ev.wheel.x > 0) state_.buttons |= BtnRight;
            break;

        // ---- clique esquerdo = Cross (confirmar) ----
        case SDL_MOUSEBUTTONDOWN:
            if (ev.button.button == SDL_BUTTON_LEFT)  state_.buttons |= BtnCross;
            if (ev.button.button == SDL_BUTTON_RIGHT) state_.buttons |= BtnCircle;
            break;

        // ---- gamepad ----
        case SDL_CONTROLLERBUTTONDOWN:
            state_.buttons |= sdlButtonToMl(
                static_cast<SDL_GameControllerButton>(ev.cbutton.button));
            break;

        case SDL_CONTROLLERAXISMOTION: {
            // Eixo analógico esquerdo → D-pad digital (threshold 50%)
            if (ev.caxis.axis == SDL_CONTROLLER_AXIS_LEFTX) {
                state_.lx = uint8_t((ev.caxis.value + 32768) >> 8);
                if (ev.caxis.value < -16384) state_.buttons |= BtnLeft;
                if (ev.caxis.value >  16384) state_.buttons |= BtnRight;
            }
            if (ev.caxis.axis == SDL_CONTROLLER_AXIS_LEFTY) {
                state_.ly = uint8_t((ev.caxis.value + 32768) >> 8);
                if (ev.caxis.value < -16384) state_.buttons |= BtnUp;
                if (ev.caxis.value >  16384) state_.buttons |= BtnDown;
            }
            // Gatilhos L2/R2
            if (ev.caxis.axis == SDL_CONTROLLER_AXIS_TRIGGERLEFT  && ev.caxis.value > 16384)
                state_.buttons |= BtnL2;
            if (ev.caxis.axis == SDL_CONTROLLER_AXIS_TRIGGERRIGHT && ev.caxis.value > 16384)
                state_.buttons |= BtnR2;
            break;
        }

        case SDL_CONTROLLERDEVICEADDED:
            if (!gc_ && SDL_IsGameController(ev.cdevice.which)) {
                gc_ = SDL_GameControllerOpen(ev.cdevice.which);
                if (gc_)
                    std::fprintf(stderr, "[win] controle conectado: %s\n",
                        SDL_GameControllerName(gc_));
            }
            break;

        case SDL_CONTROLLERDEVICEREMOVED:
            if (gc_ && SDL_GameControllerGetJoystick(gc_) ==
                       SDL_JoystickFromInstanceID(ev.cdevice.which)) {
                SDL_GameControllerClose(gc_);
                gc_ = nullptr;
                std::fprintf(stderr, "[win] controle desconectado\n");
            }
            break;

        // IME / entrada de texto (usado por startTextInput)
        case SDL_TEXTINPUT:
            // Acumulado pelo WinPlatform via evento interno — não tratado aqui.
            break;

        default: break;
        }
    }
    return true;
}

PadState WinInput::read()
{
    return state_;
}

// ================================================================ WinPlatform

WinPlatform::WinPlatform(const std::string &sandbox, const std::string &assetsDir,
                         int w, int h)
    : host::HostPlatform(sandbox, assetsDir, w, h), dataDir_(sandbox), w_(w), h_(h)
{
}

WinPlatform::~WinPlatform()
{
    winDisplay_.reset();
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

// Verifica se um caminho é um diretório existente.
static bool isDir(const std::string &path)
{
    if (path.empty()) return false;
#if defined(_WIN32)
    DWORD attrs = GetFileAttributesA(path.c_str());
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
    std::vector<std::string> dirs;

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
    if (dirs.empty()) {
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
    if (SDL_Init(SDL_INIT_VIDEO | SDL_INIT_AUDIO | SDL_INIT_GAMECONTROLLER) != 0) {
        if (err) *err = std::string("SDL_Init falhou: ") + SDL_GetError();
        return false;
    }

    SDL_Window *win = SDL_CreateWindow(
        "Moonlight HB",
        SDL_WINDOWPOS_CENTERED, SDL_WINDOWPOS_CENTERED,
        w_, h_,
        SDL_WINDOW_SHOWN | SDL_WINDOW_RESIZABLE);

    if (!win) {
        if (err) *err = std::string("SDL_CreateWindow falhou: ") + SDL_GetError();
        return false;
    }

    winDisplay_ = std::unique_ptr<WinDisplay>(new WinDisplay(win, w_, h_));
    return true;
}

void WinPlatform::notify(const std::string &text)
{
    std::fprintf(stderr, "[moonlight] %s\n", text.c_str());
}

bool WinPlatform::startTextInput(const std::string &/*title*/,
                                  const std::string &initial, bool /*url*/)
{
    imeText_      = initial;
    imeDone_      = false;
    imeCancelled_ = false;
    imeActive_    = true;
    SDL_StartTextInput();
    return false;   // usa teclado próprio do Moonlight (IME SDL é bônus futuro)
}

int WinPlatform::pollTextInput(std::string *out)
{
    if (!imeActive_) return -1;
    if (imeCancelled_) { imeActive_ = false; return -1; }
    if (imeDone_)      { imeActive_ = false; if (out) *out = imeText_; return 1; }
    return 0;
}

std::unique_ptr<VideoEngine> WinPlatform::makeVideoEngine()
{
    return std::make_unique<WinVideoEngine>();
}

bool WinPlatform::pollEvents()
{
    // Processa eventos de janela (resize, fullscreen) antes de delegar ao WinInput.
    // SDL_PumpEvents garante que a fila esteja atualizada.
    SDL_PumpEvents();

    // Consome apenas SDL_WINDOWEVENT da fila sem remover os outros.
    SDL_Event ev;
    while (SDL_PeepEvents(&ev, 1, SDL_GETEVENT,
                          SDL_WINDOWEVENT, SDL_WINDOWEVENT) > 0) {
        if (ev.window.event == SDL_WINDOWEVENT_RESIZED) {
            int nw = ev.window.data1;
            int nh = ev.window.data2;
            if (nw > 0 && nh > 0 && winDisplay_)
                winDisplay_->resize(nw, nh);
        }
    }

    // WinInput processa o restante da fila normalmente.
    return winInput_.pollEvents();
}

}  // namespace ml::win
