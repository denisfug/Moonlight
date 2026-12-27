// Windows desktop platform — janela SDL2 + renderizador software (Canvas -> SDL_Texture -> tela).
// Herda FileSystem, Network, Audio e threads do HostPlatform (POSIX / std::).
// Substitui Display (janela real) e Input (teclado + mouse + gamepad).
// Compilado apenas quando ML_WIN está definido.
#pragma once
#include "platform/host/host_platform.hpp"
#include <SDL2/SDL.h>
#include <atomic>
#include <mutex>

#ifndef ML_WIN_VERSION
#define ML_WIN_VERSION "dev"
#endif

namespace ml::win {

// ---------------------------------------------------------------- display
// Mantém um framebuffer em software (igual ao PS4) e faz blit para a janela SDL a cada present().
class WinDisplay : public Display {
public:
    WinDisplay(SDL_Window *win, int w, int h);
    ~WinDisplay() override;

    Framebuffer backBuffer() override { return {pixels_.data(), w_, h_, w_}; }
    void present() override;   // SDL_UpdateTexture + SDL_RenderCopy + SDL_RenderPresent

    // Window pixels -> page pixels (the page is always 1920x1080, scaled to fit the window).
    void toPage(int wx, int wy, int *x, int *y) const;

    int width()  const { return w_; }
    int height() const { return h_; }

private:
    SDL_Window   *win_      = nullptr;
    SDL_Renderer *renderer_ = nullptr;
    SDL_Texture  *texture_  = nullptr;
    int w_, h_;
    std::vector<uint32_t> pixels_;
};

// ---------------------------------------------------------------- input
// Lê eventos SDL e mapeia para PadState (igual ao controle PS4 na interface).
// Mouse: setas virtuais via cursor nas bordas/cards (hover simples por enquanto).
// Teclado: teclas de seta → D-pad, Enter → Cross, Esc → Circle, etc.
// Gamepad SDL: DualShock 4 / DualSense reconhecidos como joystick.
class WinInput : public Input {
public:
    WinInput();
    ~WinInput() override;

    PadState read() override;

    // Chamado pelo loop principal — processa fila de eventos SDL antes do read().
    // Retorna false quando a janela foi fechada.
    bool pollEvents();

    bool quit = false;

    // Chamado pelo WinPlatform::pollEvents antes de delegar aqui,
    // para permitir que eventos de janela sejam filtrados externamente.

private:
    PadState state_;
    SDL_GameController *gc_ = nullptr;

    bool typing_ = false;
    std::vector<UiEvent> queue_;
    void key(const SDL_KeyboardEvent &k);

public:
    bool nextEvent(UiEvent *e);
    void setTyping(bool on) { typing_ = on; }
    void push(uint32_t buttons) { UiEvent e; e.buttons = buttons; queue_.push_back(e); }
    void push(const UiEvent &e) { queue_.push_back(e); }
    const WinDisplay *display = nullptr;

private:
    // Mapeamento: botão SDL → bit Button do Moonlight
    uint32_t sdlButtonToMl(SDL_GameControllerButton b) const;
};

// ---------------------------------------------------------------- platform
class WinPlatform : public host::HostPlatform {
public:
    // sandbox: diretório de dados do usuário (%APPDATA%\Moonlight ou argumento).
    // assetsDir: onde estão os assets (fonts, etc.) — normalmente ao lado do .exe.
    WinPlatform(const std::string &sandbox, const std::string &assetsDir,
                int w = 1920, int h = 1080);
    ~WinPlatform() override;

    bool initWindow(std::string *err);   // cria janela SDL; chame antes de App::init()

    std::string name() const override { return "win"; }
    Display &display() override { return *winDisplay_; }
    Input   &input()   override { return winInput_; }

    void notify(const std::string &text) override;
    bool desktop() const override { return true; }
    bool nextEvent(UiEvent *e) override { return winInput_.nextEvent(e); }
    void setTyping(bool on) override { winInput_.setTyping(on); }
    std::unique_ptr<AudioOut> makeAudioOut() override;
    std::unique_ptr<VideoEngine> makeFileAudio() override;
    bool playsAllAudio() const override;
    bool openUrl(const std::string &url) override { return url.compare(0, 8, "https://") == 0 && SDL_OpenURL(url.c_str()) == 0; }
    std::string videoEngineError() override;
    std::vector<std::string> videoDirs() const override;
    WinInput &winInput() { return winInput_; }
    WinDisplay &winDisplay() { return *winDisplay_; }

    // Retorna false quando a janela foi fechada (sinal para encerrar o loop principal).
    // Trata resize de janela internamente; redesenha ao redimensionar.
    bool pollEvents();

    std::string dataDir()  const override { return dataDir_; }
    std::string assetDir() const override { return "/app0/assets"; }   // mapeado pelo HostFileSystem

    // Descoberta real das pastas de música do OS (Linux: XDG/HOME; Windows: KnownFolder).
    std::vector<std::string> musicDirs() const override;

    std::unique_ptr<VideoEngine> makeVideoEngine() override;

private:
    std::string dataDir_;
    int w_, h_;
    SDL_Window *window_ = nullptr;
    std::unique_ptr<WinDisplay> winDisplay_;
    WinInput winInput_;

};

}  // namespace ml::win
