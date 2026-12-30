#include "app/music_hub.hpp"

#include <algorithm>
#include <ctime>

#include "app/app.hpp"
#include "app/multi_fetch.hpp"

namespace ml {

using vibe::Loved;

namespace {
bool isYt(const std::string &url) { return url.rfind("ytmusic:", 0) == 0; }
std::string today() { return std::to_string((int64_t(std::time(nullptr)) - 3 * 3600) / 86400); }
Json songsJson(const std::vector<catalog::Song> &v) { Json a = Json::array(); for (const auto &s : v) a.push(vibe::songJson(s)); return a; }
std::vector<catalog::Song> songsFrom(const Json &a) { std::vector<catalog::Song> v; for (size_t i = 0; i < a.size(); i++) v.push_back(vibe::songFrom(a[i])); return v; }
}  // namespace

MusicHub::MusicHub(App &a) : loader(a.platform), app_(a) {}

void MusicHub::load()
{
    history_.load(app_.store.load("musica_historico.json"));
    Json j = app_.store.load("para_voce.json");
    day_ = j["day"].asString();
    for (size_t i = 0; i < j["mixes"].size(); i++) { const Json &m = j["mixes"][i]; mixes.push_back({m["id"].asString(), m["title"].asString(), m["about"].asString(), songsFrom(m["songs"])}); }
    for (size_t i = 0; i < j["ready"].size(); i++) { const Json &c = j["ready"][i]; ready.push_back({ytcatalog::Card::Collection, c["id"].asString(), "", c["title"].asString(), c["sub"].asString(), c["art"].asString()}); }
    Json p = app_.store.load("playlists.json");
    for (size_t i = 0; i < p["lists"].size(); i++) playlists.push_back({p["lists"][i]["name"].asString(), songsFrom(p["lists"][i]["songs"])});
    Json s = app_.store.load("statsfm.json");
    statsUser = s["user"].asString();
    for (size_t i = 0; i < s["songs"].size(); i++) stats_.push_back({vibe::songFrom(s["songs"][i]), s["songs"][i]["w"].asNumber()});
    recap = vibe::recap(history_.plays(), int64_t(std::time(nullptr)));
}

void MusicHub::run(std::function<Apply()> work)
{
    auto w = std::make_shared<std::function<Apply()>>(std::move(work));
    const bool ok = MultiFetch::runDetached(app_.platform, [this, w] {
        Apply a = (*w)();
        while (lock_.test_and_set(std::memory_order_acquire)) {}
        done_.push_back(std::move(a));
        lock_.clear(std::memory_order_release);
    });
    if (!ok) { building_ = homeLoading_ = growing_ = finding_ = false; app_.toast("O sistema não iniciou a tarefa. Tente de novo."); }
}

Json MusicHub::post(const std::string &endpoint, const std::string &body, std::string *err)
{
    HttpClient *h = app_.platform.http();
    if (!h) { if (err) *err = "sem internet neste aparelho"; return Json(); }
    HttpRequest q;
    q.url = ytBase + "/youtubei/v1/" + endpoint + "?prettyPrint=false";
    q.timeoutMs = 15000;
    q.maxBytes = 8u << 20;
    q.headers = {{"User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"}, {"Origin", "https://music.youtube.com"}, {"Referer", "https://music.youtube.com/"}};
    HttpResponse r = h->post(q, body);
    if (!r.ok()) { if (err) *err = r.error.empty() ? "o YouTube Music respondeu HTTP " + std::to_string(r.status) : r.error; return Json(); }
    return parseJson(r.body);
}

Json MusicHub::get(const std::string &url, std::string *err)
{
    HttpClient *h = app_.platform.http();
    if (!h) { if (err) *err = "sem internet neste aparelho"; return Json(); }
    HttpRequest q;
    q.url = url;
    q.timeoutMs = 12000;
    HttpResponse r = h->get(q);
    if (!r.ok()) { if (err) *err = r.error.empty() ? "HTTP " + std::to_string(r.status) : r.error; return Json(); }
    return parseJson(r.body);
}

std::vector<catalog::Song> MusicHub::similar(const Song &s, std::string *err)
{
    std::string id = isYt(s.url) ? s.url.substr(8) : "?";
    if (id[0] == '?') {   // a file of the user's or only a name: the same song on YouTube Music
        id.clear();
        auto hits = ytcatalog::parseSongs(post("search", ytcatalog::searchBody(s.title + " " + vibe::mainArtist(s.artist), false), err));
        for (size_t i = 0; i < hits.size() && i < 5 && id.empty(); i++) if (vibe::songKey(hits[i].title) == vibe::songKey(s.title)) id = hits[i].url.substr(8);
        if (id.empty()) return {};
    }
    return ytcatalog::parseRadio(post("next", ytcatalog::radioBody(id), err));
}

// ---------------------------------------------------------------- library <-> songs

catalog::Song MusicHub::songOf(size_t t) const
{
    Song s;
    if (t >= app_.music.tracks().size()) return s;
    const music::Track &k = app_.music.tracks()[t];
    s.title = k.title; s.artist = k.artist; s.album = k.album; s.art = k.art;
    s.url = !k.url.empty() ? k.url : (k.remote ? "server:" : "file:") + k.path;
    s.durationSec = int(k.durationMs / 1000);
    s.source = k.source;
    return s;
}

size_t MusicHub::trackOf(const Song &s)
{
    const std::string url = s.url.empty() ? "ytmusic:?" + s.title + " " + vibe::mainArtist(s.artist) : s.url;
    auto it = index_.find(url);
    if (it != index_.end() && it->second < app_.music.tracks().size()) return it->second;
    const auto &all = app_.music.tracks();
    size_t at = size_t(-1);
    if (!isYt(url)) {
        const bool file = url.rfind("file:", 0) == 0, server = url.rfind("server:", 0) == 0;
        const std::string path = file ? url.substr(5) : server ? url.substr(7) : "";
        for (size_t i = 0; i < all.size() && at == size_t(-1); i++) if (path.empty() ? all[i].url == url : all[i].url.empty() && all[i].path == path && all[i].remote == server) at = i;
        if (at == size_t(-1) && (file || server)) return at;   // pendrive removed, server off
    }
    if (at == size_t(-1)) {
        music::Track t;
        t.url = url; t.title = s.title; t.artist = s.artist; t.album = s.album; t.art = s.art;
        t.durationMs = int64_t(s.durationSec) * 1000;
        t.source = ytcatalog::kName;
        at = app_.music.addRemote("", {t}, false)[0];
    }
    index_[url] = at;
    return at;
}

// ---------------------------------------------------------------- playing

void MusicHub::play(const std::vector<Song> &songs, size_t start, const std::string &name)
{
    std::vector<size_t> v;
    size_t at = 0;
    for (size_t i = 0; i < songs.size(); i++) {
        size_t t = trackOf(songs[i]);
        if (t == size_t(-1)) continue;
        if (i == start) at = v.size();
        v.push_back(t);
    }
    if (v.empty()) { app_.toast("Essas músicas não estão mais aqui"); return; }
    from = name;
    grownFor_.clear();
    app_.playTracks(v, at);
}

void MusicHub::playOne(const Song &s)
{
    if (app_.queue.shuffle()) app_.queue.setShuffle(false, 0);
    play({s}, 0, "Parecidas com " + s.title);
}

void MusicHub::queueNext(const Song &s)
{
    size_t t = trackOf(s);
    if (t == size_t(-1)) return;
    if (app_.queue.empty()) { playOne(s); return; }
    app_.queue.insertNext(t);
    app_.toast("\"" + s.title + "\" toca depois desta");
}

std::vector<Loved> MusicHub::loved() const
{
    std::vector<Loved> lists;
    for (const auto &p : playlists) for (const auto &s : p.songs) lists.push_back({s, 0.5});
    return vibe::loved(history_.plays(), {stats_, lists}, int64_t(std::time(nullptr)));
}

std::set<std::string> MusicHub::heardSongs() const
{
    std::set<std::string> v;
    const int64_t since = int64_t(std::time(nullptr)) - 6 * 3600;
    for (const auto &p : history_.plays()) if (p.at >= since) v.insert(vibe::songKey(p.song.title));
    return v;
}

void MusicHub::smartShuffle()
{
    if (finding_) return;
    std::vector<Loved> l = loved();
    if (l.empty()) for (size_t i = 0; i < app_.music.tracks().size(); i++) if (!app_.music.tracks()[i].demo && app_.music.tracks()[i].url.empty()) l.push_back({songOf(i), 1.0});
    if (l.empty()) for (const auto &sh : home) for (const auto &c : sh.cards) if (c.kind == ytcatalog::Card::Song) { Song s; s.url = "ytmusic:" + c.id; s.title = c.title; s.artist = c.subtitle; s.art = c.art; l.push_back({s, 1.0}); }
    if (l.empty()) { app_.toast("Ouça umas músicas primeiro, para eu conhecer o seu gosto"); return; }
    vibe::Rng r{uint32_t(app_.platform.nowMs()) * 2654435761u + ++shuffles_};
    std::vector<Loved> open;
    for (const auto &x : l) if (std::find(lastSeeds_.begin(), lastSeeds_.end(), vibe::songKey(x.song.title)) == lastSeeds_.end()) open.push_back(x);
    auto seeds = vibe::seeds(open.empty() ? l : open, 3, r);
    finding_ = true;
    app_.toast("Escolhendo pelo seu gosto...");
    run([this, seeds, l, r]() mutable -> Apply {
        std::string err;
        for (const auto &s : seeds) {
            auto like = vibe::pick(similar(s.song, &err), s.song.title, {}, {}, vibe::artists(l));
            if (like.size() < 5) continue;
            if (like.size() > 30) like.resize(30);
            auto list = vibe::blend(s.song, like, l, r);
            return [this, list] {
                finding_ = false;
                lastSeeds_.push_back(vibe::songKey(list[0].title));
                if (lastSeeds_.size() > 12) lastSeeds_.erase(lastSeeds_.begin());
                if (app_.queue.shuffle()) app_.queue.setShuffle(false, 0);
                play(list, 0, "Aleatório do seu gosto");
                if (app_.audio.state() != PlayState::Error) app_.openNowPlaying();
            };
        }
        return [this, err, l] {
            finding_ = false;
            std::vector<size_t> own;
            for (const auto &x : l) if (!isYt(x.song.url)) { size_t t = trackOf(x.song); if (t != size_t(-1)) own.push_back(t); }
            if (own.empty()) { app_.toast(err.empty() ? "Não achei parecidas agora. Tente de novo." : "Sem resposta do YouTube Music: " + err); return; }
            from = "Suas músicas";
            app_.queue.setShuffle(true, uint32_t(app_.now()));
            app_.playTracks(own, size_t(app_.now() % own.size()));
        };
    });
}

void MusicHub::followFeel()
{
    const Song s = songOf(app_.queue.current());
    if (finding_ || s.title.empty()) return;
    finding_ = true;
    const auto love = vibe::artists(loved());
    run([this, s, love]() -> Apply {
        std::string err;
        auto v = vibe::pick(similar(s, &err), s.title, {s.url}, {}, love);
        return [this, v, s, err] {
            finding_ = false;
            if (songOf(app_.queue.current()).url != s.url) return;
            if (v.empty()) { app_.toast(err.empty() ? "Não achei parecidas com esta" : "Sem resposta do YouTube Music: " + err); return; }
            std::vector<size_t> t;
            for (const auto &x : v) if (t.size() < 25) t.push_back(trackOf(x));
            app_.queue.replaceUpcoming(t);
            from = "Parecidas com " + s.title;
            app_.toast("As próximas seguem a vibe desta");
        };
    });
}

// The queue is about to end: more songs with the feel of the current one.
void MusicHub::grow()
{
    if (growing_ || app_.audio.live() || app_.queue.empty() || app_.queue.repeat() != music::Repeat::Off || app_.queue.remaining() >= 2) return;
    const Song s = songOf(app_.queue.current());
    if (s.title.empty() || s.url == grownFor_) return;
    grownFor_ = s.url;
    growing_ = true;
    std::set<std::string> urls, names = heardSongs();
    for (size_t t : app_.queue.order()) { const Song q = songOf(t); urls.insert(q.url); names.insert(vibe::songKey(q.title)); }
    const auto love = vibe::artists(loved());
    run([this, s, urls, names, love]() -> Apply {
        auto v = vibe::pick(similar(s), s.title, urls, names, love);
        return [this, v, s] {
            growing_ = false;
            if (v.empty() || songOf(app_.queue.current()).url != s.url) return;
            std::vector<size_t> t;
            for (const auto &x : v) if (t.size() < 20) t.push_back(trackOf(x));
            app_.queue.append(t);
            app_.dirty();
        };
    });
}

void MusicHub::started(size_t track)
{
    Song s = songOf(track);
    s.source.clear();
    history_.add(s, int64_t(std::time(nullptr)));
    dirtyHistory_ = true;
    savedAt_ = app_.now();
    lyricsState = Lyrics::None;
    lyrics.clear();
    lyricsFor_.clear();
    version++;
}

void MusicHub::tick()
{
    std::vector<Apply> v;
    while (lock_.test_and_set(std::memory_order_acquire)) {}
    v.swap(done_);
    lock_.clear(std::memory_order_release);
    for (auto &a : v) if (a) { a(); app_.dirty(); }

    if (app_.audio.live()) return;
    const PlayState st = app_.audio.state();
    if (st != PlayState::Playing) return;
    const int sec = int(app_.audio.getPosition() / 1000);
    if (sec > 0) history_.listened(sec);
    if (dirtyHistory_ && app_.now() - savedAt_ > 31000) { dirtyHistory_ = false; app_.store.save("musica_historico.json", history_.save()); }
    grow();
    // The next song is ready before its turn.
    const size_t cur = app_.queue.current();
    if (cur < app_.music.tracks().size() && isYt(app_.music.tracks()[cur].url) && app_.queue.remaining() > 0) {
        const std::string id = app_.music.tracks()[cur].url.substr(8);
        auto f = loader.get(id);
        const size_t nx = app_.queue.order()[app_.queue.position() + 1];
        if (f->done() && f->error().empty() && nx < app_.music.tracks().size() && isYt(app_.music.tracks()[nx].url)) {
            const std::string n = app_.music.tracks()[nx].url.substr(8);
            loader.keepOnly(id, n);
            loader.get(n);
        }
    }
}

// ---------------------------------------------------------------- home

std::vector<catalog::Song> MusicHub::recent() const
{
    std::vector<Song> v;
    std::set<std::string> seen;
    for (const auto &p : history_.plays()) if (v.size() < 20 && seen.insert(p.song.url.empty() ? p.song.title : p.song.url).second) v.push_back(p.song);
    return v;
}

void MusicHub::refresh(bool force)
{
    if (!homeAsked_ || (force && !homeError.empty())) {
        homeAsked_ = homeLoading_ = true;
        homeError.clear();
        run([this]() -> Apply {
            std::string err;
            auto h = ytcatalog::parseHome(post("browse", ytcatalog::browseBody("FEmusic_home"), &err));
            if (h.empty()) h = ytcatalog::parseHome(post("browse", ytcatalog::browseBody("FEmusic_explore"), &err));
            return [this, h, err] { homeLoading_ = false; home = h; homeError = h.empty() ? (err.empty() ? "a página veio vazia" : err) : ""; version++; };
        });
    }
    if (!building_ && (force || day_ != today() || mixes.empty())) build();
}

void MusicHub::build()
{
    const auto l = loved();
    if (l.size() < 3) return;
    building_ = true;
    vibe::Rng r{uint32_t(std::time(nullptr)) * 2654435761u | 1u};
    const auto s = vibe::seeds(l, 6, r);
    const std::string day = today(), user = statsUser;
    run([this, l, s, r, day]() mutable -> Apply {
        std::vector<std::pair<Song, std::vector<Song>>> radios;
        const auto love = vibe::artists(l);
        for (const auto &x : s) { auto v = vibe::pick(similar(x.song), x.song.title, {}, {}, love); if (!v.empty()) radios.push_back({x.song, std::move(v)}); }
        std::vector<vibe::Mix> m = vibe::mixes(l, radios, r);
        std::vector<ytcatalog::Card> cards;
        std::set<std::string> seen;
        for (size_t i = 0; i < s.size() && i < 3; i++) {
            const std::string name = vibe::mainArtist(s[i].song.artist);
            for (const auto &a : ytcatalog::parseArtists(post("search", ytcatalog::searchBody(name, true)))) {
                if (vibe::who(a.title) != vibe::who(name)) continue;
                for (const auto &sh : ytcatalog::parseArtist(post("browse", ytcatalog::browseBody(a.id)), a.id).shelves)
                    for (const auto &c : sh.cards) if (c.kind == ytcatalog::Card::Collection && c.id.rfind("VL", 0) == 0 && seen.insert(c.id).second && cards.size() < 12) cards.push_back(c);
                break;
            }
        }
        return [this, m, cards, day] {
            building_ = false;
            if (m.size() < 2 && !mixes.empty()) return;   // no internet: yesterday's stay
            mixes = m;
            if (!cards.empty()) ready = cards;
            day_ = m.size() > 1 ? day : "";
            version++;
            saveHome();
        };
    });
}

void MusicHub::saveHome()
{
    Json j = Json::object(), a = Json::array(), b = Json::array();
    for (const auto &m : mixes) { Json o = Json::object(); o.set("id", Json::string(m.id)); o.set("title", Json::string(m.title)); o.set("about", Json::string(m.about)); o.set("songs", songsJson(m.songs)); a.push(std::move(o)); }
    for (const auto &c : ready) { Json o = Json::object(); o.set("id", Json::string(c.id)); o.set("title", Json::string(c.title)); o.set("sub", Json::string(c.subtitle)); o.set("art", Json::string(c.art)); b.push(std::move(o)); }
    j.set("day", Json::string(day_)); j.set("mixes", std::move(a)); j.set("ready", std::move(b));
    app_.store.save("para_voce.json", j);
}

void MusicHub::clearHistory()
{
    history_.clear();
    app_.store.save("musica_historico.json", history_.save());
    mixes.clear(); ready.clear(); recap.clear(); day_.clear();
    saveHome();
    version++;
}

// ---------------------------------------------------------------- playlists

void MusicHub::savePlaylists()
{
    Json j = Json::object(), a = Json::array();
    for (const auto &p : playlists) { Json o = Json::object(); o.set("name", Json::string(p.name)); o.set("songs", songsJson(p.songs)); a.push(std::move(o)); }
    j.set("lists", std::move(a));
    app_.store.save("playlists.json", j);
    version++;
}

void MusicHub::savePlaylist(const std::string &name, const std::vector<Song> &songs)
{
    Playlist *p = nullptr;
    for (auto &x : playlists) if (x.name == name) p = &x;
    if (!p) { playlists.insert(playlists.begin(), Playlist{name, {}}); p = &playlists[0]; }
    size_t added = 0;
    for (const auto &s : songs) {
        bool have = false;
        for (const auto &o : p->songs) if (s.url.empty() ? o.title == s.title && o.artist == s.artist : o.url == s.url) have = true;
        if (!have) { p->songs.push_back(s); added++; }
    }
    savePlaylists();
    app_.toast(added ? std::to_string(added) + (added == 1 ? " música em \"" : " músicas em \"") + name + "\"" : "Já estava em \"" + name + "\"");
}
void MusicHub::deletePlaylist(size_t i) { if (i < playlists.size()) { playlists.erase(playlists.begin() + long(i)); savePlaylists(); } }
void MusicHub::removeFrom(size_t p, size_t s) { if (p < playlists.size() && s < playlists[p].songs.size()) { playlists[p].songs.erase(playlists[p].songs.begin() + long(s)); savePlaylists(); } }

// ---------------------------------------------------------------- lyrics, stats.fm

void MusicHub::wantLyrics()
{
    const Song s = songOf(app_.queue.current());
    if (s.title.empty() || lyricsFor_ == s.url) return;
    lyricsFor_ = s.url;
    lyricsState = Lyrics::Loading;
    std::string name = s.title;
    size_t cut = name.find(" (");
    if (cut != std::string::npos && cut > 0) name.resize(cut);
    const std::string q = lyricsBase + "/api/get?track_name=" + percentEncode(name) + "&artist_name=" + percentEncode(vibe::mainArtist(s.artist)), key = s.url;
    const int sec = s.durationSec;
    run([this, q, key, sec]() -> Apply {
        std::vector<vibe::Line> v;
        if (sec > 0) v = vibe::parseLyrics(get(q + "&duration=" + std::to_string(sec)));
        if (v.empty()) v = vibe::parseLyrics(get(q));
        return [this, v, key] { if (lyricsFor_ != key) return; lyrics = v; lyricsState = v.empty() ? Lyrics::Missing : Lyrics::Ready; };
    });
}

void MusicHub::linkStats(const std::string &text, std::function<void(const std::string &)> done)
{
    const std::string user = vibe::statsUser(text);
    if (user.size() < 2) { done("digite o seu usuário do stats.fm"); return; }
    run([this, user, done]() -> Apply {
        std::vector<Loved> all;
        std::string err;
        const std::pair<const char *, double> parts[] = {{"weeks", 2.4}, {"months", 1.8}, {"lifetime", 1.2}};
        for (const auto &p : parts) {
            std::string e;
            auto v = vibe::parseStats(get(statsBase + "/api/v1/users/" + percentEncode(user) + "/top/tracks?limit=50&range=" + p.first, &e), p.second);
            if (!e.empty()) err = e;
            all.insert(all.end(), v.begin(), v.end());
        }
        return [this, user, all, err, done] {
            if (all.empty()) { done(err == "HTTP 404" || err == "HTTP 403" ? "não achei \"" + user + "\", ou o perfil esconde as mais ouvidas. No stats.fm, deixe as listas públicas em Privacidade" : err.empty() ? "o perfil não tem músicas" : err); return; }
            statsUser = user;
            stats_ = all;
            Json j = Json::object(), a = Json::array();
            j.set("user", Json::string(user));
            for (const auto &x : all) { Json o = vibe::songJson(x.song); o.set("w", Json::number(x.weight)); a.push(std::move(o)); }
            j.set("songs", std::move(a));
            app_.store.save("statsfm.json", j);
            day_.clear();
            build();
            done("");
        };
    });
}

void MusicHub::unlinkStats() { statsUser.clear(); stats_.clear(); app_.store.save("statsfm.json", Json::object()); day_.clear(); }

}  // namespace ml
