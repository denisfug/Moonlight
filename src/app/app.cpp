#include "app/app.hpp"
#include "addons/free_cinema.hpp"
#include "app/multi_fetch.hpp"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <ctime>
#include <cstdlib>  // std::rand / std::srand for bg shuffle

#include "app/demo_data.hpp"
#include "ui/theme.hpp"

#ifndef ML_VERSION
#define ML_VERSION "dev"
#endif

namespace ml {

using namespace ui;

namespace {
struct NavItem { Section s; Icon icon; const char *label; };
const NavItem kNav[] = {
    {Section::Home, Icon::Home, "Início"},
    {Section::Music, Icon::Music, "Música"},
    {Section::Movies, Icon::Film, "Filmes"},
    {Section::Series, Icon::Series, "Séries"},
    {Section::Library, Icon::Library, "Biblioteca"},
    {Section::Games, Icon::Games, "Jogos"},
    {Section::Settings, Icon::Settings, "Ajustes"},
};
}  // namespace

App::App(Platform &p)
    : platform(p), store(p.fs(), p.dataDir()), library(store), sources(store, p.http()), audio(p),
      radio(p.http()), radioFavorites(store), account(store), problems(store), images(p, p.http()),
      remote(new RemoteControl(p)), updater(new Updater(p, "denisfug/Moonlight", ML_VERSION))
{
}

namespace {
Platform *gCrumbPlatform = nullptr;   // plain pointer: no static constructor
std::atomic_flag gCrumbLock = ATOMIC_FLAG_INIT;
const char kStable[] = "estavel";
char gLastStep[160] = "carregando as letras";

void writeCrumb(const char *step, bool done)
{
    if (!done) { std::strncpy(gLastStep, step, sizeof(gLastStep) - 1); }
    if (!gCrumbPlatform) return;
    while (gCrumbLock.test_and_set(std::memory_order_acquire)) {}
    gCrumbPlatform->fs().writeFile(gCrumbPlatform->dataDir() + "/startup.txt", done ? kStable : step);
    gCrumbLock.clear(std::memory_order_release);
}
}  // namespace

const char *App::lastStep() { return gLastStep; }
void App::crumb(const std::string &step) { writeCrumb(step.c_str(), false); }

App::~App()
{
    // background requests (title details, stream links) use the platform's HTTP client: let them end
    for (int i = 0; i < 6000 && MultiFetch::activeThreads() > 0; i++) platform.sleepMs(10);
    setNetTrace(nullptr);
    gCrumbPlatform = nullptr;
    remote->stop();
    audio.stop();
}


bool App::init(std::string *error)
{
    std::string r, b;
    platform.fs().readFile(platform.assetDir() + "/fonts/Outfit-Regular.ttf", r, 4 << 20);
    platform.fs().readFile(platform.assetDir() + "/fonts/Outfit-Bold.ttf", b, 4 << 20);
    regular_.reset(new Font(std::move(r)));
    bold_.reset(new Font(std::move(b)));
    if (!regular_->ok() || !bold_->ok()) {
        if (error) *error = "fontes não carregaram de " + platform.assetDir() + "/fonts";
        return false;
    }
    // The titles' letter, as on the Desktop. Without it, titles stay in Outfit.
    std::string title, logo;
    if (platform.fs().readFile(platform.assetDir() + "/fonts/Bricolage-Bold.ttf", title, 4 << 20)) {
        display_.reset(new Font(std::move(title)));
        if (display_->ok()) bold_->setDisplay(display_.get(), 26);
    }
    if (platform.fs().readFile(platform.assetDir() + "/logo.png", logo, 1 << 20)) decodeImage(logo, 76, 76, logo_);
    if (platform.fs().readFile(platform.assetDir() + "/logo-claro.png", logo, 1 << 20)) decodeImage(logo, 76, 76, logoLight_);
    fonts = {regular_.get(), bold_.get()};
    platform.afterAssetsLoaded();
    platform.fs().makeDirs(platform.dataDir());
    platform.fs().makeDirs(platform.dataDir() + "/music");
    {
        std::string prev;
        if (platform.fs().readFile(platform.dataDir() + "/startup.txt", prev, 4096) && !prev.empty() && prev != kStable)
            crashedAt_ = prev;
        gCrumbPlatform = &platform;
        crumb("abrindo o app (lendo dados e telas)");
        setNetTrace(&writeCrumb);
    }
    gDesktopHints = desktop();
    loadSettings();
    library.load();
    taste.load(store.load("music_taste.json"));
    problems.load();
    sources.load();
    if (onDevice()) {   // the catalogue and the free films come ready; both can be removed in Fontes
        auto once = [&](const char *mark, bool wanted, const char *url) {
            std::string f = platform.dataDir() + "/" + mark;
            if (platform.fs().exists(f)) return;
            if (wanted) seeds_.push_back({url, f});
        };
        once("cinemeta.txt", sources.sources().empty(), "https://v3-cinemeta.strem.io/manifest.json");
        once("cinemalivre.txt", true, freecinema::kManifest);
    }
    radioFavorites.load();
    crumb("abrindo o app (musicas e canais)");
    server = subsonic::loadConfig(store);
    crumb("escaneando musicas");
    rescanMusic();
    crumb("carregando canais");
    loadChannels();
    audio.setVolume(settings.volume);
    images.start();

    crumb("abrindo o app (montando as telas)");
    roots_.resize(size_t(Section::Count));
    crumb("montando: home");
    roots_[size_t(Section::Home)] = makeHome(*this);
    crumb("montando: musica");
    roots_[size_t(Section::Music)] = makeMusic(*this);
    crumb("montando: filmes");
    roots_[size_t(Section::Movies)] = makeCatalog(*this, "movie");
    crumb("montando: series");
    roots_[size_t(Section::Series)] = makeCatalog(*this, "series");
    crumb("montando: videos");
    roots_[size_t(Section::Videos)] = makeVideos(*this);
    crumb("montando: ao vivo");
    roots_[size_t(Section::Live)] = makeLive(*this);
    crumb("montando: biblioteca");
    roots_[size_t(Section::Library)] = makeLibrary(*this);
    crumb("montando: jogos");
    roots_[size_t(Section::Games)] = makeGames(*this);
    crumb("montando: suporte");
    roots_[size_t(Section::Support)] = makeSupport(*this);
    crumb("montando: fontes");
    roots_[size_t(Section::Sources)] = makeSources(*this);
    crumb("montando: configurações");
    roots_[size_t(Section::Settings)] = makeSettings(*this);
    crumb("entrando na tela inicial");
    current().onEnter();
    crumb("abrindo o app (primeira tela)");
    now_ = last_ = startMs_ = platform.nowMs();
    if (!crashedAt_.empty()) {
        // Safe start: what runs on its own (phone server, update check) stays off this time.
        modal("O Moonlight fechou da ultima vez",
              "Ele parou durante: " + crashedAt_ +
                  ".\nNesta abertura a busca de atualização e o controle pelo celular ficam desligados."
                  "\nMande esta mensagem (foto) para quem esta desenvolvendo o app.");
        updateCheckDone_ = true;
    } else if (settings.remote) {
        std::string e;
        // Wire library sync before starting so the first export is ready on connect.
        remote->setSyncImportCallback([this](const std::string &json) {
            bool ok = library.mergeFrom(json, int64_t(platform.nowMs()));
            if (ok) updateSyncExport();   // push updated snapshot after merge
            return ok;
        });
        if (remote->start(&e)) toast("Controle pelo celular: " + remote->address() + "  PIN " + remote->pin());
        else toast("Controle pelo celular não ligou: " + e);
        updateSyncExport();   // initial snapshot
    }
    if (platform.name() != "ps4") updateCheckDone_ = true;   // the PC build never checks on its own
    return true;
}

void App::loadSettings()
{
    Json j = store.load("settings.json");
    settings.showDemo = !onDevice();   // made-up titles are for the tests only
    settings.remote = j["remote"].asBool(false);
    settings.archive = j["archive"].asBool(true);
    settings.audius = j["audius"].asBool(true);
    settings.deezer = j["deezer"].asBool(true);
    settings.jamendo = j["jamendo"].asBool(true);
    settings.jamendoClientId = j["jamendoClientId"].str("");
    settings.openverse = j["openverse"].asBool(true);
    settings.ytmusic = j["ytmusic"].asBool(desktop());
    settings.jiosaavn = !onDevice();   // names and covers only: nothing in it plays here
    settings.volume = platform.name() == "ps4" ? 100 : int(j["volume"].asInt(80));   // on the TV, the remote does it
    settings.light = j["light"].asBool(false);
    theme::use(settings.light);
    // Load YTMusic auth session (never logged)
    ytauth::loadSession(store, ytSession);
    // Moonlight Account local: gera accountId/deviceId estáveis na primeira
    // execução (idempotente depois disso). Nenhuma rede envolvida.
    account.load();
    account.ensureInitialized(static_cast<int64_t>(platform.nowMs()), platform.name());
}

void App::saveSettings()
{
    Json j = Json::object();
    j.set("remote", Json::boolean(settings.remote));
    j.set("archive", Json::boolean(settings.archive));
    j.set("audius", Json::boolean(settings.audius));
    j.set("deezer", Json::boolean(settings.deezer));
    j.set("jamendo", Json::boolean(settings.jamendo));
    j.set("jamendoClientId", Json::string(settings.jamendoClientId));
    j.set("openverse", Json::boolean(settings.openverse));
    j.set("ytmusic", Json::boolean(settings.ytmusic));
    j.set("volume", Json::number(settings.volume));
    j.set("light", Json::boolean(settings.light));
    store.save("settings.json", j);
}

void App::rescanMusic()
{
    audio.stop();
    music = music::MusicLibrary();
    std::vector<std::string> dirs = platform.musicDirs();
    music.scan(platform.fs(), dirs, platform.playsAllAudio());
    if (settings.showDemo) music.addDemo();
    serverStatus.clear();   // server playlists are fetched again by the Music screen
}

void App::loadChannels()
{
    std::string text, path = platform.dataDir() + "/channels.m3u";
    channels.clear();
    if (platform.fs().exists(path) && platform.fs().readFile(path, text, 16 << 20)) {
        M3uResult r = parseM3u(text);
        if (r.error.empty()) {
            channels = std::move(r.channels);
            channelsSource = "channels.m3u (" + std::to_string(channels.size()) + " canais)";
            return;
        }
        toast("channels.m3u invalido: " + r.error);
    }
    if (settings.showDemo) channels = demo::channels();
    channelsSource = "demonstração (coloque sua lista em " + path + ")";
}

Screen &App::current() { return stack_.empty() ? *roots_[size_t(section_)] : *stack_.back(); }

void App::goSection(Section s, bool focusContent)
{
    stack_.clear();
    if (s != section_) {
        section_ = s;
    }
    sidebarSel_ = int(s);
    sidebarFocus_ = !focusContent;
    current().onEnter();
    dirty();
}

void App::push(std::unique_ptr<Screen> s)
{
    stack_.push_back(std::move(s));
    stack_.back()->onEnter();
    sidebarFocus_ = false;
    dirty();
}

void App::pop()
{
    if (!stack_.empty()) stack_.pop_back();
    current().onEnter();
    dirty();
}

void App::toast(const std::string &text)
{
    toast_.text = text;
    toast_.until = platform.nowMs() + 3500;
    dirty();
}

void App::modal(const std::string &title, const std::string &body, std::vector<std::string> buttons,
                std::function<void(int)> onChoice)
{
    modal_.open = true;
    modal_.title = title;
    modal_.body = body;
    modal_.buttons = buttons.empty() ? std::vector<std::string>{"OK"} : std::move(buttons);
    modal_.sel = 0;
    modal_.cb = std::move(onChoice);
    dirty();
}

void App::openKeyboard(const std::string &title, const std::string &initial, bool url,
                       std::function<void(const std::string &)> onDone)
{
    kbDone_ = std::move(onDone);
    // While the phone is in use (last 10 min), keep the app's own keyboard: the phone can fill it.
    bool phone = remote->running() && remote->lastSeenMs() > 0 && platform.nowMs() - remote->lastSeenMs() < 10 * 60 * 1000;
    if (!phone && platform.startTextInput(title, initial, url)) { systemKeyboard_ = true; dirty(); return; }
    keyboard.compact = desktop();
    keyboard.open(title, initial, url);
    dirty();
}

void App::playTracks(const std::vector<size_t> &tracks, size_t start)
{
    queue.set(tracks, start);
    size_t t = queue.current();
    if (t >= music.tracks().size()) return;
    const music::Track &tr = music.tracks()[t];
    if (tr.demo) {
        toast("\"" + tr.title + "\" e uma faixa de demonstração (sem áudio). Copie MP3 para " + platform.dataDir() + "/music");
        return;
    }
    std::string err;
    if (!startTrack(t, &err)) toast("Não foi possível tocar: " + err);
}

bool App::startTrack(size_t t, std::string *err)
{
    if (t >= music.tracks().size() || music.tracks()[t].demo) { if (err) *err = "faixa sem áudio"; return false; }
    const music::Track &tr = music.tracks()[t];
    // Dead-track guard: skip tracks that already failed permanently this session.
    const std::string &trackKey = tr.url.empty() ? tr.path : tr.url;
    if (!trackKey.empty() && deadTracks.count(trackKey)) {
        if (err) *err = "faixa indisponível (falhou anteriormente)";
        return false;
    }
    bool ok;
    if (!tr.url.empty()) {
        // public file (Internet Archive): https only, redirects to the data server stay on https
        ok = audio.openStream(tr.url, platform.http(), err, false, tr.durationMs);
    } else if (tr.remote) {
        subsonic::Client cl(platform.http(), server);
        ok = audio.openStream(cl.streamUrl(tr.path), platform.http(), err, false, tr.durationMs);
    } else if (platform.playsAllAudio() && !music::isMp3(tr.path)) {
        ok = audio.openExternal(platform.makeFileAudio(), tr.path, tr.durationMs, err);
    } else {
        ok = audio.open(tr.path, err);
    }
    if (ok) {
        audio.play();
        trackStartMs_ = now_;   // record when playback started for the premature-advance guard
        taste.notePlay(tr);
        store.save("music_taste.json", taste.save());
        errorStreak = 0;   // reset streak on success
    } else {
        // Only mark LOCAL files as permanently dead: a missing file will not come back this session.
        // Remote URLs (HTTP streams, Subsonic) may fail due to network errors or expired signed
        // URLs — those are transient and must NOT be blocked permanently.
        bool isLocal = tr.url.empty() && !tr.remote;
        if (isLocal && !trackKey.empty()) deadTracks.insert(trackKey);
    }
    return ok;
}

std::string App::loadServerMusic()
{
    music.removeRemote();
    if (!server.configured()) { serverStatus.clear(); return ""; }
    subsonic::Client cl(platform.http(), server);
    auto toTracks = [](const std::vector<subsonic::Song> &songs) {
        std::vector<music::Track> v;
        for (const auto &s : songs) {
            music::Track t;
            t.path = s.id;
            t.title = s.title;
            t.artist = s.artist.empty() ? "Artista desconhecido" : s.artist;
            t.album = s.album;
            t.durationMs = int64_t(s.durationSec) * 1000;
            v.push_back(t);
        }
        return v;
    };
    std::vector<subsonic::Playlist> pls;
    std::string e = cl.playlists(pls);
    if (!e.empty()) { serverStatus = "erro: " + e; return e; }
    int loaded = 0;
    for (const auto &p : pls) {
        if (loaded >= 30) break;   // keeps the first load short; more on demand later
        std::vector<subsonic::Song> songs;
        if (cl.playlist(p.id, songs).empty() && !songs.empty()) { music.addRemote(p.name, toTracks(songs), true); loaded++; }
    }
    std::vector<subsonic::Song> mix;
    if (cl.randomSongs(60, mix).empty() && !mix.empty()) music.addRemote("Mix aleatório (servidor)", toTracks(mix), true);
    serverStatus = "conectado: " + std::to_string(loaded) + " playlists";
    return "";
}

std::vector<size_t> App::searchServer(const std::string &q, std::string *err)
{
    if (!server.configured()) return {};
    subsonic::Client cl(platform.http(), server);
    std::vector<subsonic::Song> songs;
    std::string e = cl.search(q, songs);
    if (!e.empty()) { if (err) *err = e; return {}; }
    std::vector<music::Track> tracks;
    for (const auto &s : songs) {
        music::Track t;
        t.path = s.id;
        t.title = s.title;
        t.artist = s.artist;
        t.album = s.album;
        t.durationMs = int64_t(s.durationSec) * 1000;
        tracks.push_back(t);
    }
    return music.addRemote("", tracks, false);
}

void App::setServer(const subsonic::Config &c)
{
    server = c;
    subsonic::saveConfig(store, c);
    serverStatus.clear();
}

void App::playStation(const radio::Station &s)
{
    std::string err;
    station = s;
    if (!audio.openStream(s.url, platform.http(), &err)) { toast("Rádio: " + err); return; }
    audio.play();
    radio.countClick(s.uuid);
    toast("Conectando em " + s.name + "...");
}

void App::reportProblem(Problem p)
{
    p.when = int64_t(std::time(nullptr));
    problems.add(std::move(p));
}

void App::playVideo(const std::string &location, const PlayContext &ctx)
{
    std::unique_ptr<VideoEngine> engine = platform.makeVideoEngine();
    if (!engine) {
        std::string why = platform.videoEngineError();
        Problem p;
        p.title = ctx.title;
        p.poster = ctx.poster;
        p.source = ctx.source;
        p.where = hostForLog(location);
        p.reason = "o player de vídeo do sistema não carregou";
        p.details = why.empty() ? std::string("sem detalhes") : why;
        reportProblem(p);
        modal("Player de vídeo", std::string(VideoPlayer::unavailableReason()) + (why.empty() ? "" : "\n" + why));
        return;
    }
    engine->setRequestHeaders(ctx.requestHeaders);
    audio.stop();   // one audio source at a time
    push(makePlayer(*this, std::move(engine), location, ctx));
}

std::string App::addSourceByUser(const std::string &url)
{
    std::string low = url.substr(0, 7);
    for (auto &ch : low) ch = char(ch >= 'A' && ch <= 'Z' ? ch + 32 : ch);
    bool plain = low == "http://";
    std::string e = sources.add(url, plain, int64_t(now_));
    if (e.empty()) sourcesVersion++;
    return e;
}

void App::addSourceAsync(const std::string &url,
                         std::function<void(const std::string &)> onDone)
{
    // Run quick local validation synchronously (no I/O) so the caller gets
    // an instant error for obviously-wrong inputs without spawning a thread.
    std::string trimmed = url;
    while (!trimmed.empty() && (trimmed.back() == ' ' || trimmed.back() == '\n' || trimmed.back() == '\r')) trimmed.pop_back();
    if (trimmed.size() > 2048) { onDone("URL longa demais"); return; }
    Url uv = parseUrl(trimmed);
    if (!uv.valid) { onDone("URL invalida"); return; }
    if (uv.path.size() < 14 || uv.path.compare(uv.path.size() - 14, 14, "/manifest.json") != 0)
        { onDone("a URL precisa terminar em /manifest.json"); return; }
    // Duplicate check is fast (memory).
    for (const auto &s : sources.sources())
        if (s.manifestUrl == trimmed) { onDone("essa fonte já esta na lista"); return; }

    // Determine plain-HTTP flag on the calling thread (UI-safe, no I/O).
    std::string low = trimmed.substr(0, 7);
    for (auto &ch : low) ch = char(ch >= 'A' && ch <= 'Z' ? ch + 32 : ch);
    bool plain = low == "http://";

    // If a previous async add is still in flight, let it complete; its callback
    // runs before this one is set, so there is no race.
    auto ps = std::make_shared<PendingSource>();
    ps->cb = std::move(onDone);
    pendingSource_ = ps;

    // Run the blocking manifest fetch on a background thread.
    int64_t tsNow = int64_t(now_);
    MultiFetch::runDetached(platform, [this, ps, trimmed, plain, tsNow]() {
        // sources.add() calls fetchManifest() — blocking HTTP.
        std::string e = sources.add(trimmed, plain, tsNow);
        // Capture display name before signalling done.
        if (e.empty()) {
            // Grab title from the newly-added source (last one added).
            const auto &all = sources.sources();
            ps->name = all.empty() ? trimmed : all.back().manifest.name;
        }
        ps->error = e;
        ps->done.store(true);
    });
}

bool App::drainPendingSource(std::string *name, std::string *error)
{
    if (!pendingSource_ || !pendingSource_->done.load()) return false;
    auto ps = pendingSource_;
    pendingSource_.reset();
    if (ps->error.empty()) sourcesVersion++;
    if (name)  *name  = ps->name;
    if (error) *error = ps->error;
    if (ps->cb) ps->cb(ps->error);
    return true;
}

void App::togglePause()
{
    if (audio.live() && audio.state() == PlayState::Error) { playStation(station); return; }
    if (audio.state() == PlayState::Playing) audio.pause();
    else if (audio.state() == PlayState::Paused || audio.state() == PlayState::Ready || audio.state() == PlayState::Ended) audio.play();
    dirty();
}

void App::skip(int dir)
{
    if (queue.empty() || audio.live()) return;
    // Manual skip resets the error streak: the user chose to advance.
    errorStreak = 0;
    if (dir > 0) queue.next(true);
    else {
        if (audio.getPosition() > 4000) { audio.seek(0); return; }
        queue.previous();
    }
    // skip over demo entries when real files exist in the queue
    for (size_t n = 0; n < queue.size(); n++) {
        size_t t = queue.current();
        if (t < music.tracks().size() && !music.tracks()[t].demo) break;
        if (dir > 0) queue.next(true); else queue.previous();
    }
    size_t t = queue.current();
    if (t >= music.tracks().size() || music.tracks()[t].demo) return;
    std::string err;
    if (!startTrack(t, &err)) toast("Não foi possível tocar: " + err);
    dirty();
}

// ---------------------------------------------------------------- frame
bool App::frame()
{
    now_ = platform.nowMs();
    float dt = std::min(0.1f, float(now_ - last_) / 1000.0f);
    last_ = now_;
    animT_ += dt;

    if (systemKeyboard_) {   // the system dialog owns the controller until it closes
        std::string text;
        int r = platform.pollTextInput(&text);
        if (r != 0) {
            systemKeyboard_ = false;
            if (r == 1 && kbDone_) { auto cb = kbDone_; kbDone_ = nullptr; cb(text); }
            else kbDone_ = nullptr;
        }
        dirty();
    }
    // the on-screen keyboard repeats faster than the rest of the UI
    input_.repeatDelayMs = keyboard.active() ? 220 : 380;
    input_.repeatRateMs = keyboard.active() ? 45 : 85;
    uint32_t pressed = systemKeyboard_ ? 0 : input_.update(platform.input().read(), now_);
    if (pressed) { handleInput(pressed); dirty(); }
    if (desktop()) {
        platform.setTyping(keyboard.active());
        UiEvent ev;
        while (platform.nextEvent(&ev)) { handleEvent(ev); dirty(); platform.setTyping(keyboard.active()); }
    }
    audio.tick();
    if (remote->running()) serviceRemote();
    // Ready-made sources, one at a time, once the screen is up. Without internet they are tried again next time.
    if (!seeds_.empty() && !pendingSource_ && renderedOnce_) {
        Seed seed = seeds_.front();
        seeds_.erase(seeds_.begin());
        addSourceAsync(seed.url, [this, seed](const std::string &e) {
            if (!e.empty()) return;
            platform.fs().writeFile(seed.mark, "1");
            if (stack_.empty()) current().onEnter();
        });
    }
    // Drain any finished async source-add (addSourceAsync). The callback runs on the UI thread here.
    { std::string sName, sErr; if (drainPendingSource(&sName, &sErr)) dirty(); }
    if (!stableWritten_ && renderedLastFrame()) { writeCrumb(kStable, true); stableWritten_ = true; }
    // Update check 6 s after start, once the screen is up (so a failure there is distinguishable).
    if (!updateCheckDone_ && now_ > 6000 + startMs_) { updateCheckDone_ = true; updater->check(); }
    Updater::State us = updater->state();
    if (us.phase != lastUpdatePhase_) {
        if (us.phase == Updater::Phase::Available)
            toast("Nova versão " + us.latest + " do Moonlight! Ajustes > Atualizar o Moonlight");
        if (us.phase == Updater::Phase::Downloaded) toast("Versão " + us.latest + " baixada. Ajustes > Atualizar para instalar");
        lastUpdatePhase_ = us.phase;
        dirty();
    }
    if (us.phase == Updater::Phase::Downloading && section_ == Section::Settings) dirty();

    // music: auto-advance at end of track, redraw while the position changes
    PlayState st = audio.state();
    if (st == PlayState::Error && lastAudioState_ != PlayState::Error && audio.live())
        toast(station.name + ": " + audio.lastError());
    else if (st == PlayState::Error && lastAudioState_ == PlayState::Playing && !audio.lastError().empty())
        toast("Não foi possível tocar: " + audio.lastError());
    // Only auto-advance if the track played for at least 500 ms. This prevents a network hiccup
    // that causes an instant Ended right after play() from silently skipping the whole queue.
    if (st == PlayState::Ended && lastAudioState_ == PlayState::Playing && !audio.live()
        && (now_ - trackStartMs_) >= 500) {
        if (queue.next(false)) {
            // Error-streak guard: stop auto-advancing after kMaxAutoSkip consecutive failures
            // so a queue full of broken tracks does not loop silently for ever.
            if (errorStreak >= kMaxAutoSkip) {
                toast("Várias faixas não carregaram. Pule para a próxima para continuar.");
            } else {
                // Skip over demo entries and dead local tracks.
                // Bound to queue.size() iterations to avoid an infinite loop when every
                // track in the queue is dead/demo.
                size_t tried = 0;
                while (tried < queue.size()) {
                    size_t t = queue.current();
                    if (t >= music.tracks().size() || music.tracks()[t].demo) { queue.next(false); tried++; continue; }
                    const music::Track &tr = music.tracks()[t];
                    // Only skip locally-dead tracks (remote URLs are not in deadTracks).
                    const std::string &key = tr.url.empty() ? tr.path : tr.url;
                    if (!key.empty() && deadTracks.count(key)) { queue.next(false); tried++; continue; }
                    break;
                }
                size_t t = queue.current();
                if (tried >= queue.size() || t >= music.tracks().size() || music.tracks()[t].demo) {
                    // All remaining tracks are dead/demo — give up.
                    errorStreak = kMaxAutoSkip;
                } else {
                    std::string err;
                    if (!startTrack(t, &err)) errorStreak++;
                }
            }
        }
    }
    lastAudioState_ = st;
    int64_t pos = audio.getPosition() / 1000;
    if (pos != lastAudioPos_) { lastAudioPos_ = pos; dirty(); }

    images.trim();
    current().update(dt);
    if (current().animating()) dirty();
    // Loading without motion, and covers arriving one by one, used to redraw the whole 1920x1080
    // screen on every frame while the network threads needed the CPU. Now: at most ~5 redraws a second
    // for those, plus one when the loading ends.
    const uint64_t kSlowRedrawMs = 200;
    bool slowDue = now_ - lastDrawMs_ >= kSlowRedrawMs;
    if (images.takeUpdated()) imagesPending_ = true;
    bool busy = current().busy();
    if ((busy && slowDue) || (!busy && wasBusy_)) dirty();
    wasBusy_ = busy;
    if (imagesPending_ && (slowDue || dirty_)) { imagesPending_ = false; dirty(); }
    if (!toast_.text.empty() && now_ > toast_.until) { toast_.text.clear(); dirty(); }

    rendered_ = false;
    if (dirty_) {
        Canvas c(platform.display().backBuffer());
        draw(c);
        platform.display().present();
        dirty_ = false;
        rendered_ = renderedOnce_ = true;
        lastDrawMs_ = now_;
    }
    return true;
}

// Push current library snapshot to RemoteControl (thread-safe via its spinlock).
void App::updateSyncExport()
{
    if (remote && remote->running())
        remote->setSyncExport(library.exportJson());
}

// Commands from the phone page (remote.cpp), applied on the UI thread.
void App::serviceRemote()
{
    for (RemoteControl::Command &c : remote->take()) {
        switch (c.kind) {
        case RemoteControl::Command::Buttons:
            if (!systemKeyboard_) handleInput(c.buttons);
            break;
        case RemoteControl::Command::Text:
            if (keyboard.active() && kbDone_) {
                keyboard.close();
                auto cb = kbDone_;
                kbDone_ = nullptr;
                cb(c.text);
            } else if (systemKeyboard_) {
                toast("Feche o teclado da TV e tente de novo pelo celular");
            } else {
                toast("Texto do celular recebido, mas nenhum campo de texto esta aberto");
            }
            break;
        case RemoteControl::Command::Source: {
            std::string e = addSourceByUser(c.text);
            if (e.empty()) { toast("Fonte adicionada pelo celular: " + sources.sources().back().manifest.name); }
            else toast("Fonte do celular não entrou: " + e);
            break;
        }
        }
        dirty();
    }
    bool prompt = keyboard.active();
    std::string key = current().title() + (prompt ? "|" + keyboard.title() + "|" + keyboard.text() : "");
    if (key != remoteState_) {
        remoteState_ = key;
        remote->setState(current().title(), prompt, prompt ? keyboard.title() : "", prompt ? keyboard.text() : "", false);
    }
}

void App::hit(Canvas &c, Rect r, std::function<void()> focus, uint32_t press)
{
    if (!desktop()) return;
    Rect k = c.clip();
    int x0 = std::max(r.x, k.x), y0 = std::max(r.y, k.y), x1 = std::min(r.right(), k.right()), y1 = std::min(r.bottom(), k.bottom());
    if (x1 <= x0 || y1 <= y0) return;
    hits_.push_back({{x0, y0, x1 - x0, y1 - y0}, std::move(focus), press});
}

void App::hitHints(Canvas &c, const std::vector<HintBox> &boxes)
{
    for (const auto &b : boxes) {
        uint32_t lo = b.button & (~b.button + 1), hi = b.button & ~lo;
        if (!hi) hit(c, b.r, nullptr, b.button);
        else if ((hi & (hi - 1)) == 0) {   // a pair (previous / next): left half, right half
            hit(c, {b.r.x, b.r.y, b.r.w / 2, b.r.h}, nullptr, lo);
            hit(c, {b.r.x + b.r.w / 2, b.r.y, b.r.w / 2, b.r.h}, nullptr, hi);
        }
    }
}

void App::handleEvent(const UiEvent &e)
{
    switch (e.kind) {
    case UiEvent::Buttons: handleInput(e.buttons); break;
    case UiEvent::Type:
    case UiEvent::Paste:
        if (keyboard.active()) {
            std::string t;
            for (char ch : e.text) if (static_cast<unsigned char>(ch) >= 32) t += ch;   // no line breaks from a paste
            // a pasted address replaces the "https://" the field starts with
            if (e.kind == UiEvent::Paste && keyboard.text() == "https://" && t.compare(0, 4, "http") == 0) keyboard.open(keyboard.title(), t, true);
            else keyboard.type(t);
        }
        break;
    case UiEvent::Backspace:
        if (keyboard.active()) keyboard.handle(BtnSquare);
        break;
    case UiEvent::Tap:
        for (size_t i = hits_.size(); i-- > 0;) {
            const Rect &r = hits_[i].r;
            if (e.x < r.x || e.y < r.y || e.x >= r.right() || e.y >= r.bottom()) continue;
            Hit h = hits_[i];   // copy: the action may change the screen
            if (h.focus) h.focus();
            if (h.press) handleInput(h.press);
            break;
        }
        break;
    }
}

void App::handleInput(uint32_t p)
{
    if (keyboard.active()) {
        Keyboard::Result r = keyboard.handle(p);
        if (r == Keyboard::Result::Done && kbDone_) { auto cb = kbDone_; kbDone_ = nullptr; cb(keyboard.text()); }
        if (r == Keyboard::Result::Cancelled) kbDone_ = nullptr;
        return;
    }
    if (modal_.open) {
        int n = int(modal_.buttons.size());
        if (p & BtnLeft) modal_.sel = (modal_.sel + n - 1) % n;
        if (p & BtnRight) modal_.sel = (modal_.sel + 1) % n;
        if (p & (BtnCross | BtnCircle)) {
            int choice = (p & BtnCross) ? modal_.sel : -1;
            modal_.open = false;
            if (modal_.cb) { auto cb = modal_.cb; modal_.cb = nullptr; cb(choice); }
        }
        return;
    }
    if (sidebarFocus_) {
        if (p & BtnUp) goSection(step(Section(sidebarSel_), -1), false);
        else if (p & BtnDown) goSection(step(Section(sidebarSel_), +1), false);
        if (p & (BtnRight | BtnCross)) { sidebarFocus_ = false; current().onEnter(); }
        return;
    }
    if (current().handle(p)) return;
    if (p & BtnCircle) {
        if (!stack_.empty()) pop();
        else focusSidebar();
        return;
    }
    if ((p & BtnLeft) && stack_.empty()) { focusSidebar(); return; }
    if (p & (BtnL2 | BtnR2)) {   // global section switch
        goSection(step(section_, (p & BtnR2) ? 1 : -1), true);
    }
}

bool App::videoDemo() const
{
    if (!settings.showDemo) return false;
    for (const auto &s : sources.sources()) if (s.enabled) return false;
    return true;
}

Section App::step(Section from, int dir) const
{
    int n = int(Section::Count), s = int(from);
    do { s = (s + (dir > 0 ? 1 : n - 1)) % n; } while (!visible(Section(s)));
    return Section(s);
}

// ---------------------------------------------------------------- drawing

void App::drawSidebar(Canvas &c)
{
    const int w = theme::SidebarW, cx = w / 2;
    c.fillRect(0, 0, w, theme::H, theme::now.Deep);
    const Image &logo = theme::isLight ? logoLight_ : logo_;
    c.drawImage(logo, cx - logo.w / 2, 34);
    int y = 146;
    for (const auto &it : kNav) {
        if (it.s == Section::Settings) y = theme::H - 148;
        const bool cur = it.s == section_, foc = sidebarFocus_ && int(it.s) == sidebarSel_;
        Rect r{12, y, w - 24, 100};
        if (foc) drawFocusRing(c, {r.x + 6, r.y + 6, r.w - 12, r.h - 12}, 20);
        if (cur || foc) c.fillRoundRect(r.x, r.y, r.w, r.h, 24, theme::now.Plate);
        drawIcon(c, it.icon, float(cx), float(y + 38), 34, cur ? theme::now.Amber : theme::TextSub());
        const std::string name = it.label;
        fonts.bold->draw(c, cx - fonts.bold->measure(18, name) / 2, y + 66, 18, name, cur ? theme::now.Moon : theme::TextSub());
        Section s = it.s;
        hit(c, r, [this, s] { goSection(s, true); }, 0);
        y += 112;
    }
}

// What is playing, on the left of the bottom bar, in every section but Música (which has its own panel).
int App::drawNowPlaying(Canvas &c, int x, int y, int h)
{
    size_t t = queue.current();
    const bool on = audio.state() == PlayState::Playing || audio.state() == PlayState::Paused;
    if (!on || section_ == Section::Music || (!audio.live() && t >= music.tracks().size())) return 0;
    const std::string name = audio.live() ? station.name : music.tracks()[t].title, who = audio.live() ? "Ao vivo" : music.tracks()[t].artist;
    Rect art{x, y + 10, h - 20, h - 20};
    const Image *img = audio.live() || music.tracks()[t].art.empty() ? nullptr : images.get(music.tracks()[t].art, art.w, art.h);
    if (img) c.drawImage(*img, art.x, art.y, 10);
    else drawGeneratedArt(c, fonts, art, 10, "al:" + (audio.live() ? name : music.tracks()[t].album), "", false);
    int tx = art.right() + 16;
    drawIcon(c, audio.state() == PlayState::Paused ? Icon::Pause : Icon::Play, float(tx + 10), float(y + 27), 18, theme::now.Amber);
    fonts.bold->draw(c, tx + 28, y + 14, 21, fonts.bold->ellipsize(21, name, 300), theme::now.Moon);
    fonts.regular->draw(c, tx, y + 41, 18, fonts.regular->ellipsize(18, who, 330), theme::TextSub());
    return 420;
}

void App::drawModal(Canvas &c)
{
    hits_.clear();
    c.fillRect(0, 0, c.width(), c.height(), rgba(4, 6, 18, 170));
    int w = 900;
    auto lines = fonts.regular->wrap(26, modal_.body, w - 120, 9);
    int h = 230 + int(lines.size()) * fonts.regular->lineHeight(26);
    int x = (c.width() - w) / 2, y = (c.height() - h) / 2;
    c.fillRoundRect(x, y, w, h, 28, theme::BgSurface());
    fonts.bold->draw(c, x + 60, y + 44, 34, modal_.title, theme::Text());
    int ly = y + 108;
    for (const auto &l : lines) { fonts.regular->draw(c, x + 60, ly, 26, l, theme::TextSub()); ly += fonts.regular->lineHeight(26); }
    int bx = x + w - 60;
    for (int i = int(modal_.buttons.size()) - 1; i >= 0; i--) {
        int bw = fonts.bold->measure(24, modal_.buttons[size_t(i)]) + 64;
        bx -= bw;
        bool f = i == modal_.sel;
        hit(c, {bx, y + h - 96, bw, 56}, [this, i] { modal_.sel = i; });
        if (f) c.fillRoundRect(bx, y + h - 96, bw, 56, 28, theme::now.Amber);
        else c.fillRoundRect(bx, y + h - 96, bw, 56, 28, theme::BgHover());
        fonts.bold->draw(c, bx + 32, y + h - 96 + (56 - fonts.bold->lineHeight(24)) / 2, 24, modal_.buttons[size_t(i)], f ? theme::AccentText() : theme::Text());
        bx -= 16;
    }
}

void App::draw(Canvas &c)
{
    hits_.clear();
    const bool full = current().fullscreen();
    if (!full) c.fillRect(theme::SidebarW, 0, theme::W - theme::SidebarW, theme::H, theme::Bg());
    if (full) {   // video player: the screen owns the whole display
        current().draw(c, {0, 0, theme::W, theme::H});
        if (!toast_.text.empty()) {
            int w = std::min(1100, fonts.regular->measure(24, toast_.text) + 80);
            c.fillRoundRect(theme::W - 56 - w, 60, w, 70, 20, withAlpha(theme::BgHover(), 230));
            fonts.regular->draw(c, theme::W - 56 - w + 30, 60 + (70 - fonts.regular->lineHeight(24)) / 2, 24, toast_.text, theme::Text());
        }
        if (modal_.open) drawModal(c);
        return;
    }
    drawSidebar(c);
    Rect area{theme::SidebarW, 0, theme::W - theme::SidebarW, theme::H - 72};
    c.pushClip(area);
    current().draw(c, area);
    c.popClip();
    // hint bar
    c.fillRect(theme::SidebarW, theme::H - 72, theme::W - theme::SidebarW, 72, theme::now.Deep);
    drawNowPlaying(c, theme::SidebarW + theme::Margin, theme::H - 72, 72);
    Hints h = sidebarFocus_ ? Hints{{BtnUp | BtnDown | BtnLeft | BtnRight, "Navegar"}, {BtnCross, "Entrar"}}
                            : current().hints();
    bool usesL2R2 = false;
    for (const auto &x : h) if (x.first & (BtnL2 | BtnR2)) usesL2R2 = true;
    if (!sidebarFocus_ && stack_.empty() && !usesL2R2 && !desktop()) h.push_back({BtnL2 | BtnR2, "Outra seção"});
    std::vector<HintBox> boxes;
    drawHints(c, fonts, h, theme::W - theme::Margin, theme::H - 54, &boxes);
    hitHints(c, boxes);
    if (!toast_.text.empty()) {
        int w = std::min(1100, fonts.regular->measure(24, toast_.text) + 80);
        int x = theme::W - theme::Margin - w, y = theme::H - 170;
        c.fillRoundRect(x, y, w, 70, 20, theme::BgHover());
        fonts.regular->draw(c, x + 30, y + (70 - fonts.regular->lineHeight(24)) / 2, 24, fonts.regular->ellipsize(24, toast_.text, w - 50), theme::Text());
    }
    if (modal_.open) drawModal(c);
    keyboard.draw(c, fonts);
    if (keyboard.active()) {
        hits_.clear();
        for (const auto &k : keyboard.keys()) hit(c, k.r, [this, k] { keyboard.focusKey(k); });
    }
}

}  // namespace ml
