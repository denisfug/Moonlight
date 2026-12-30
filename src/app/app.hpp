// Application shell: services, sidebar navigation, screen stack, modal/toast/keyboard overlays,
// and the frame loop. Screens only talk to the platform through App's services.
#pragma once
#include <atomic>
#include <functional>
#include <memory>
#include <string>
#include <unordered_set>
#include <vector>

#include "account/account.hpp"
#include "addons/source_manager.hpp"
#include "library/library.hpp"
#include "live/m3u.hpp"
#include "music/music.hpp"
#include "platform/platform.hpp"
#include "player/player.hpp"
#include "radio/radio.hpp"
#include "app/music_hub.hpp"
#include "app/problem_log.hpp"
#include "app/remote.hpp"
#include "app/updater.hpp"
#include "music/subsonic.hpp"
#include "storage/store.hpp"
#include "ui/canvas.hpp"
#include "ui/font.hpp"
#include "ui/image_loader.hpp"
#include "ui/input_map.hpp"
#include "ui/widgets.hpp"

namespace ml {

class App;

using Hints = std::vector<std::pair<uint32_t, std::string>>;

class Screen {
public:
    explicit Screen(App &app) : app(app) {}
    virtual ~Screen() = default;
    virtual std::string title() const = 0;
    virtual void onEnter() {}
    // Returns true when the event was used; unused Circle on a pushed screen pops it,
    // unused Left at the content edge / Circle on a section root moves focus to the sidebar.
    virtual bool handle(uint32_t pressed) = 0;
    virtual void update(float dt) {}
    virtual bool animating() const { return false; }   // something is moving: redraw every frame
    // Waiting for the network with nothing moving: the screen is redrawn a few times a second only,
    // so the software renderer does not compete with the download/TLS threads for the CPU.
    virtual bool busy() const { return false; }
    virtual void draw(ui::Canvas &c, ui::Rect area) = 0;
    virtual Hints hints() const { return {{BtnCross, "Selecionar"}, {BtnCircle, "Voltar"}}; }
    virtual bool nowPlaying() const { return false; }   // the full-screen music player
    virtual bool fullscreen() const { return false; }   // true: no sidebar/hint bar (video player)
    virtual std::string describe() const { return ""; }   // short machine-readable state (tests)

protected:
    App &app;
};

enum class Section { Home, Music, Radio, Movies, Series, Videos, Live, Library, Games, Support, Sources, Settings, Count };

struct Settings {
    bool showDemo = true;     // made-up titles: tests and screenshots only
    bool remote = false;      // phone remote server (opt-in)
    int volume = 80;
    bool light = false;       // cream look; the default is the dark one, as on the Desktop
};

class App {
public:
    static const char *lastStep();   // where the start is now, for the console notice
    explicit App(Platform &p);
    ~App();
    bool init(std::string *error);   // fonts + data; false = fatal
    // One iteration: input -> update -> draw (only when something changed) -> present.
    // Returns false when the app should exit (never on PS4).
    bool frame();
    bool renderedLastFrame() const { return rendered_; }
    int stackDepth() const { return int(stack_.size()); }  // 0 = only root screen active

    // services
    Platform &platform;
    JsonStore store;
    Library library;
    SourceManager sources;
    music::MusicLibrary music;
    music::Queue queue;
    AudioPlayer audio;
    radio::RadioBrowser radio;
    radio::Favorites radioFavorites;
    radio::Station station;   // station being played when audio.live()
    subsonic::Config server;  // user's music server (Navidrome etc.)
    std::string serverStatus; // "" = not loaded yet
    Settings settings;
    AccountManager account;    // Moonlight Account local (accountId/deviceId estáveis; ver src/account)
    ui::Fonts fonts;
    ProblemLog problems;
    // Waiting times of the player and of the video test (tests shorten them), and where the known-good
    // test video lives (published next to the updates by tools/publish_update.sh).
    struct Tuning {
        uint64_t firstFrameMs = 25000;   // player: no picture after this -> reported as a problem
        uint64_t testWaitMs = 15000;     // video test: wait for the first picture
        uint64_t testPlayMs = 4000;      // video test: let it play a little
        uint64_t introFirstFrameMs = 3000;   // intro video: timeout waiting for first frame
        uint64_t introMaxDurationMs = 15000; // intro video: total safety timeout
    } tuning;
    std::string videoTestUrl = "https://raw.githubusercontent.com/denisfug/Moonlight/claude/updates/moonlight_teste.mp4";
    ui::ImageLoader images;
    ui::Keyboard keyboard;
    std::unique_ptr<RemoteControl> remote;
    std::unique_ptr<Updater> updater;
    std::unique_ptr<MusicHub> hub;

    // navigation
    void goSection(Section s, bool focusContent);
    Section section() const { return section_; }
    // The areas in the sidebar. The others stay reachable from inside Ajustes.
    bool visible(Section s) const
    {
        return s == Section::Home || s == Section::Music || s == Section::Movies || s == Section::Series || s == Section::Library ||
               s == Section::Games || s == Section::Settings;
    }
    Section step(Section from, int dir) const;   // next/previous visible section
    void push(std::unique_ptr<Screen> s);
    void pop();
    bool sidebarFocused() const { return sidebarFocus_; }
    void unfocusSidebar() { sidebarFocus_ = false; }
    void focusSidebar() { sidebarFocus_ = true; dirty(); }

    // overlays
    void toast(const std::string &text);
    void modal(const std::string &title, const std::string &body, std::vector<std::string> buttons = {"OK"},
               std::function<void(int)> onChoice = nullptr);
    void openKeyboard(const std::string &title, const std::string &initial, bool url,
                      std::function<void(const std::string &)> onDone);
    void dirty() { dirty_ = true; }
    // Mouse areas (PC). Registered while drawing, topmost last. A click runs focus() and then sends press.
    void hit(ui::Canvas &c, ui::Rect r, std::function<void()> focus, uint32_t press = BtnCross);
    void hitHints(ui::Canvas &c, const std::vector<ui::HintBox> &boxes);
    bool desktop() const { return platform.desktop(); }
    bool onDevice() const { return platform.name() != "host"; }   // false: headless test runner
    bool modalOpen() const { return modal_.open; }
    const std::string &modalTitle() const { return modal_.title; }   // tests
    const std::string &modalBody() const { return modal_.body; }
    std::string currentTitle() { return current().title(); }
    std::string currentState() { return current().describe(); }
    // Demo movies/series only while there is no active source of the user's.
    bool videoDemo() const;
    // Source the user typed/imported/sent from the phone. An http:// address the user chose himself is
    // accepted (plain HTTP opt-in for that source); TLS verification for https:// is never relaxed.
    // Blocking version (used by remote control, which already runs off the UI thread):
    std::string addSourceByUser(const std::string &url);
    // Non-blocking version: fetches the manifest on a background thread, then calls onDone(error)
    // on the UI thread (via pendingSourceResult_). onDone("") means success. The UI must check
    // drainPendingSource() every frame and call onDone if it returns true.
    void addSourceAsync(const std::string &url,
                        std::function<void(const std::string &)> onDone);
    // Called by App::frame(); returns true and fills *result if a background source add finished.
    bool drainPendingSource(std::string *name, std::string *error);
    int sourcesVersion = 0;   // bumped when sources change, screens reload their catalogs

    // Playback resilience (Ember-style dead-tracks + error-streak guard).
    // deadTracks: URLs that failed permanently this session (e.g. server 404, file removed).
    //   Auto-advance skips these so the queue does not get stuck retrying a broken track.
    // errorStreak: consecutive auto-advance failures. Stops auto-advance after kMaxAutoSkip
    //   to prevent an infinite loop when most tracks in a queue are broken.
    std::unordered_set<std::string> deadTracks;
    int errorStreak = 0;
    static constexpr int kMaxAutoSkip = 3;

    // music helpers shared by screens
    void playTracks(const std::vector<size_t> &tracks, size_t start);
    void openNowPlaying();     // full-screen player (once)
    void togglePause();
    void playStation(const radio::Station &s);
    // Opens the full-screen video player, or explains why video is not available here.
    // ctx.title is what the screen and the problem log show; a failure is recorded with ctx.
    void playVideo(const std::string &location, const PlayContext &ctx);
    void playVideo(const std::string &location, const std::string &title)
    {
        PlayContext ctx;
        ctx.title = title;
        playVideo(location, ctx);
    }
    // Records a playback problem (console clock) and tells the user where to find it.
    void reportProblem(Problem p);
    bool startTrack(size_t t, std::string *err);   // local file or server song
    std::string loadServerMusic();                 // playlists + random mix from the server (blocking)
    std::vector<size_t> searchServer(const std::string &q, std::string *err);
    void setServer(const subsonic::Config &c);
    void skip(int dir);
    void saveSettings();
    void rescanMusic();
    // Push current library snapshot to RemoteControl (safe to call from any screen on UI thread).
    void updateSyncExport();

    // live tv: user list at <dataDir>/channels.m3u, else demo channels
    std::vector<Channel> channels;
    std::string channelsSource;

    uint64_t now() const { return now_; }
    float animT() const { return animT_; }   // seconds since start (for subtle motion)

private:
    Section section_ = Section::Home;
    bool sidebarFocus_ = false;
    int sidebarSel_ = int(Section::Home);
    std::vector<std::unique_ptr<Screen>> roots_;   // one per section
    std::vector<std::unique_ptr<Screen>> stack_;   // pushed screens on top of the current root
    std::unique_ptr<ui::Font> regular_, bold_, display_;
    ui::Image logo_, logoLight_;
    ui::InputMap input_;
    bool dirty_ = true, rendered_ = false, renderedOnce_ = false;
    uint64_t now_ = 0, last_ = 0;
    float animT_ = 0;
    uint64_t lastDrawMs_ = 0;      // when the last frame was rendered
    bool wasBusy_ = false;         // current().busy() on the previous frame
    bool imagesPending_ = false;   // covers arrived, redraw not done yet (several arrivals share one redraw)

    struct Toast { std::string text; uint64_t until = 0; } toast_;
    struct Modal {
        bool open = false;
        std::string title, body;
        std::vector<std::string> buttons;
        int sel = 0;
        std::function<void(int)> cb;
    } modal_;
    std::function<void(const std::string &)> kbDone_;
    bool systemKeyboard_ = false;   // PS4 system keyboard open: keep presenting frames, poll for the result
    PlayState lastAudioState_ = PlayState::Idle;
    int64_t lastAudioPos_ = -1;
    uint64_t trackStartMs_ = 0;   // now_ when play() was last called; guards against instant auto-advance

    // Async source-add state (addSourceAsync / drainPendingSource).
    // Written by background thread, read on UI thread inside frame().
    struct PendingSource {
        std::atomic<bool> done{false};
        std::string name;   // display name (from manifest title or the URL itself)
        std::string error;  // "" = success
        std::function<void(const std::string &)> cb;
    };
    std::shared_ptr<PendingSource> pendingSource_;

    struct Hit { ui::Rect r; std::function<void()> focus; uint32_t press; };
    std::vector<Hit> hits_;
    void handleEvent(const UiEvent &e);
    Screen &current();
    void handleInput(uint32_t pressed);
    void serviceRemote();
    // Start-up diagnostics (see setNetTrace): last risky step in <data>/startup.txt.
    void crumb(const std::string &step);
    std::string crashedAt_;      // step the previous run stopped at ("" = closed normally)
    struct Seed { std::string url, mark; };
    std::vector<Seed> seeds_;    // sources still to add on the first start
    bool stableWritten_ = false;
    bool updateCheckDone_ = false;
    uint64_t startMs_ = 0;
    std::string remoteState_;
    Updater::Phase lastUpdatePhase_ = Updater::Phase::Idle;
    void draw(ui::Canvas &c);
    void drawSidebar(ui::Canvas &c);
    int drawNowPlaying(ui::Canvas &c, int x, int y, int h);   // width used
    void drawModal(ui::Canvas &c);
    void loadChannels();
    void loadSettings();
};

// screen factories (screens_*.cpp)
std::unique_ptr<Screen> makeHome(App &);
std::unique_ptr<Screen> makeCatalog(App &, const std::string &type);
std::unique_ptr<Screen> makeDetail(App &, const std::string &type, const std::string &id, const std::string &name);
std::unique_ptr<Screen> makeMusic(App &);
std::unique_ptr<Screen> makeNowPlaying(App &);
// One page of songs: an artist, album or playlist of YouTube Music, a search, or songs already here.
struct SongPage {
    enum Kind { Artist, ArtistNamed, Collection, Search, Here, Mine } kind = Here;
    std::string id, params;          // Artist / Collection
    ytcatalog::Page page;            // Here: everything; others: what is known before the answer
    size_t playlist = 0;             // Mine: index in hub->playlists
};
std::unique_ptr<Screen> makeSongPage(App &, SongPage);
std::unique_ptr<Screen> makeVideos(App &);
std::unique_ptr<Screen> makePlayer(App &, std::unique_ptr<VideoEngine> engine, const std::string &location, const PlayContext &ctx);
std::unique_ptr<Screen> makeVideoTest(App &);   // step-by-step check of the system player
std::unique_ptr<Screen> makeProblems(App &);    // Configuracoes > Problemas ao reproduzir
std::unique_ptr<Screen> makeLinkQr(App &, const std::string &title, const std::string &from, const std::string &url);
std::unique_ptr<Screen> makeLive(App &);
std::unique_ptr<Screen> makeLibrary(App &);
std::unique_ptr<Screen> makeSources(App &);
std::unique_ptr<Screen> makeSettings(App &);
std::unique_ptr<Screen> makeGames(App &);
std::unique_ptr<Screen> makeSupport(App &);

// shared drawing helpers (screens_browse.cpp)
// badge: small label over the top left corner of the picture.
// Clickable search field at the top of a section (PC only).
void drawSearchBox(App &app, ui::Canvas &c, ui::Rect area, const std::string &text, uint32_t button);
void drawPosterCard(App &app, ui::Canvas &c, ui::Rect r, const std::string &seed, const std::string &title,
                    const std::string &subtitle, bool focused, double progress = -1, const std::string &posterUrl = "",
                    const std::string &badge = "");
// Round buttons and chips; both return their width.
int drawPill(App &app, ui::Canvas &c, int x, int y, const std::string &label, ui::Icon icon, bool primary, bool focused);
int drawChip(App &app, ui::Canvas &c, int x, int y, const std::string &label, bool on, bool focused);
std::string genreName(const std::string &g);      // Cinemeta writes them in English
std::string backdropOf(const std::string &id);   // wide picture of a title, "" when there is none
// Cover of a song or list; without a picture, a drawing of the app.
void drawCover(App &app, ui::Canvas &c, ui::Rect r, int radius, const std::string &art, const std::string &seed);
void drawSectionHeader(App &app, ui::Canvas &c, ui::Rect area, const std::string &title, const std::string &subtitle);

}  // namespace ml
