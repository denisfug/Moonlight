// YouTube Music on the console: pages, sound (AAC), taste, lyrics, queue. Answers in fixtures/ytmusic are real ones.
#include <cmath>
#include <cstdio>

#include "app/app.hpp"
#include "app/multi_fetch.hpp"
#include "music/vibe.hpp"
#include "music/ytaudio.hpp"
#include "music/ytcatalog.hpp"
#include "player/m4a.hpp"
#include "platform/host/host_platform.hpp"
#include "test.hpp"
#include "test_servers.hpp"

using namespace ml;

namespace {
std::string file(const std::string &name) { std::string s; host::HostFileSystem("").readFile(t::fixtures + "/" + name, s, 1 << 24); return s; }
catalog::Song song(const char *t, const char *a, const char *u = "") { catalog::Song s; s.title = t; s.artist = a; s.url = u; return s; }
template <class F> bool until(host::HostPlatform &p, F f, int ms = 6000) { for (int i = 0; i < ms / 5; i++) { if (f()) return true; p.sleepMs(5); } return false; }
}  // namespace

TEST(ytcatalog_real_pages)
{
    auto a = ytcatalog::parseArtist(parseJson(file("ytmusic/artist.json")), "UCx");
    CHECK_EQ(a.title, std::string("Coldplay"));
    CHECK_EQ(a.songs[0].title, std::string("The Scientist"));
    CHECK(!a.title.empty() && !a.songs.empty() && !a.shelves.empty() && !a.art.empty());
    CHECK(a.songs[0].url.rfind("ytmusic:", 0) == 0 && !a.songs[0].title.empty() && !a.songs[0].artist.empty());
    auto al = ytcatalog::parseCollection(parseJson(file("ytmusic/album.json")), "MPREb");
    CHECK(!al.title.empty() && !al.songs.empty() && al.songs[0].durationSec > 30 && !al.songs[0].art.empty());
    auto pl = ytcatalog::parseCollection(parseJson(file("ytmusic/playlist.json")), "VLx");
    CHECK(!pl.songs.empty() && !pl.next.empty());
    auto r = ytcatalog::parseRadio(parseJson(file("ytmusic/radio.json")));
    CHECK(r.size() >= 2 && r[1].title == "Yellow" && r[1].artist == "Coldplay" && r[1].durationSec == 267);
    CHECK(!ytcatalog::parseArtists(parseJson(file("ytmusic/search_artist.json"))).empty());
    auto s = ytcatalog::parseSongs(parseJson(file("ytmusic/search_songs.json")));
    CHECK(!s.empty() && !s[0].artist.empty() && s[0].durationSec > 0);
    CHECK_EQ(ytcatalog::sized("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj", 300), std::string("https://lh3.googleusercontent.com/abc=w300-h300-l90-rj"));
    CHECK_EQ(ytcatalog::sized("https://i.ytimg.com/vi/x/hq720.jpg?a=b", 300), std::string("https://i.ytimg.com/vi/x/hq720.jpg?a=b"));
    CHECK_EQ(ytcatalog::playlistIn("https://music.youtube.com/playlist?list=PL_a-9&si=z"), std::string("PL_a-9"));
    CHECK_EQ(ytcatalog::playlistIn("tim bernardes"), std::string(""));
}

TEST(vibe_names_taste_and_mixes)
{
    CHECK_EQ(vibe::songKey("Recomeçar (Ao Vivo)"), std::string("recomecar"));
    CHECK_EQ(vibe::songKey("Nu - Remastered 2004"), std::string("nu"));
    CHECK_EQ(vibe::songKey("(Intro)"), std::string("intro"));
    CHECK_EQ(vibe::who("Tim Bernardes, Gal Costa"), std::string("timbernardes"));
    CHECK_EQ(vibe::mainArtist("Jorge e Mateus"), std::string("Jorge"));
    CHECK_EQ(vibe::mainArtist("Djavan & Banda"), std::string("Djavan"));
    const int64_t now = 1798650000;   // 30/12/2026
    std::vector<vibe::Play> plays;
    for (int i = 0; i < 12; i++) plays.push_back({song(("Boa " + std::to_string(i)).c_str(), ("Artista " + std::to_string(i % 4)).c_str(), ("ytmusic:b" + std::to_string(i)).c_str()), now - i * 3600, 200});
    plays.push_back({song("Pulada", "Zé", "ytmusic:p"), now, 5});
    plays.push_back({song("Boa 1 (Ao Vivo)", "Artista 1", "ytmusic:outra"), now, 200});
    auto l = vibe::loved(plays, {{{song("Boa 1", "Artista 1"), 3.0}}}, now);
    CHECK_EQ(l[0].song.artist, std::string("Artista 1"));
    CHECK(l[0].weight > 4.5 && l[0].song.url.rfind("ytmusic:", 0) == 0);
    for (const auto &x : l) CHECK(x.song.title != "Pulada");
    vibe::Rng r{7};
    auto s = vibe::seeds(l, 4, r);
    CHECK_EQ(s.size(), size_t(4));
    std::vector<vibe::Song> radio{song("Boa 1", "Artista 1", "ytmusic:x")};
    for (int i = 0; i < 20; i++) radio.push_back(song(("Nova " + std::to_string(i)).c_str(), i % 2 ? "Artista 1" : ("Outro " + std::to_string(i)).c_str(), ("ytmusic:n" + std::to_string(i)).c_str()));
    std::vector<std::pair<vibe::Song, std::vector<vibe::Song>>> rs;
    for (const auto &x : s) rs.push_back({x.song, radio});
    auto m = vibe::mixes(l, rs, r);
    CHECK_EQ(m[0].id, std::string("novas"));
    CHECK_EQ(m[0].songs.size(), size_t(20));
    CHECK_EQ(m.back().id, std::string("amadas"));
    auto p = vibe::pick(radio, "Nova 3", {"ytmusic:n5"}, {"nova7"}, {});
    CHECK_EQ(p.size(), size_t(18));
    CHECK_EQ(p[0].title, std::string("Boa 1"));
    // recap: December and the whole year now, nothing in the middle of a month
    auto rc = vibe::recap(plays, now);
    CHECK_EQ(rc.size(), size_t(2));
    CHECK_EQ(rc[0].title, std::string("Retrospectiva de 2026"));
    CHECK(vibe::recap(plays, now - 15 * 86400).empty());
    CHECK_EQ(vibe::recap(plays, now + 6 * 86400).size(), size_t(2));   // 5 January
    CHECK(vibe::recap(plays, now + 12 * 86400).empty());
    vibe::History h;
    for (int i = 0; i < 900; i++) h.add(song("x", "y"), i);
    h.listened(44);
    CHECK_EQ(h.plays().size(), vibe::History::kMax);
    vibe::History k;
    k.load(h.save());
    CHECK_EQ(k.plays()[0].listenedSec, 44);
}

TEST(vibe_lyrics_and_stats)
{
    auto l = vibe::parseLyrics(parseJson(R"({"syncedLyrics":"[00:12.50] Um\n[01:10.00][00:20.25] Dois\r\n[00:30] Três\n"})"));
    CHECK_EQ(l.size(), size_t(4));
    CHECK_EQ(l[0].ms, int64_t(12500));
    CHECK_EQ(l[1].ms, int64_t(20250));
    CHECK_EQ(l[2].ms, int64_t(30000));
    CHECK_EQ(l[3].ms, int64_t(70000));
    CHECK_EQ(vibe::lineAt(l, 0), -1);
    CHECK_EQ(vibe::lineAt(l, 25000), 1);
    CHECK_EQ(vibe::parseLyrics(parseJson(R"({"syncedLyrics":null,"plainLyrics":"a\nb"})")).size(), size_t(2));
    CHECK(vibe::parseLyrics(Json()).empty());
    CHECK_EQ(vibe::statsUser("https://stats.fm/user/fulano?x=1"), std::string("fulano"));
    CHECK_EQ(vibe::statsUser(" @fulano "), std::string("fulano"));
    auto s = vibe::parseStats(parseJson(R"({"items":[{"track":{"name":"A","artists":[{"name":"X"},{"name":"Y"}],"albums":[{"image":"https://i"}],"durationMs":60000}},{"track":{"name":"B","artists":[{"name":"X"}]}}]})"), 2.0);
    CHECK_EQ(s.size(), size_t(2));
    CHECK_EQ(s[0].song.artist, std::string("X, Y"));
    CHECK(s[0].weight > s[1].weight);
}

TEST(aac_arriving_in_pieces_is_the_same_tone)
{
    const std::string d = file("tone.m4a");
    M4aIndex ix;
    for (size_t n = 0; n < d.size(); n += 7001) CHECK(ix.feed(d.data(), n));
    CHECK(ix.feed(d.data(), d.size()));
    CHECK(ix.ready());
    CHECK(ix.durationMs() > 5900 && ix.durationMs() < 6200);
    CHECK(ix.frames().size() > 250 && ix.frames().size() < 270);
    AacDecoder dec;
    CHECK(dec.open(ix.config()));
    std::vector<float> pcm;
    for (const auto &f : ix.frames()) { CHECK(f.pos + f.size <= d.size()); CHECK(dec.decode(d.data() + f.pos, f.size, pcm)); }
    const double sec = double(pcm.size()) / 2 / 48000;
    CHECK(sec > 5.9 && sec < 6.1);                       // 44.1 kHz became 48 kHz without changing the length
    int cross = 0;
    float peak = 0;
    for (size_t i = 48000 * 2; i + 2 < 48000 * 2 * 3; i += 2) { if (pcm[i] <= 0 && pcm[i + 2] > 0) cross++; peak = std::max(peak, std::fabs(pcm[i])); }
    CHECK(cross >= 878 && cross <= 882);                 // 440 Hz for two seconds
    CHECK(peak > 0.05f && peak <= 1.0f);
    M4aIndex bad;
    CHECK(!bad.feed("isto nao e um arquivo de audio", 30));
    std::string cut = d.substr(0, 3000);                 // damaged files never read outside
    for (size_t i = 100; i < cut.size(); i += 37) cut[i] = char(255);
    M4aIndex broken;
    broken.feed(cut.data(), cut.size());
}

TEST(youtube_player_answer)
{
    auto l = ytaudio::parsePlayer(parseJson(R"({"playabilityStatus":{"status":"OK"},"videoDetails":{"videoId":"abc"},"streamingData":{"adaptiveFormats":[
        {"mimeType":"audio/webm; codecs=\"opus\"","bitrate":160000,"url":"https://a/opus"},{"mimeType":"audio/mp4; codecs=\"mp4a.40.5\"","bitrate":50000,"url":"https://a/low","contentLength":"10"},
        {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":130000,"url":"https://a/ok","contentLength":"4021000"},
        {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":140000,"url":"https://a/dub","audioTrack":{"audioIsDefault":false}}]}})"), "abc");
    CHECK_EQ(l.url, std::string("https://a/ok"));
    CHECK_EQ(l.bytes, int64_t(4021000));
    CHECK(ytaudio::parsePlayer(parseJson(R"({"playabilityStatus":{"status":"LOGIN_REQUIRED"}})"), "abc").error.find("bloqueou") != std::string::npos);
    JsonError e;
    parseJson(ytaudio::playerBody("abc", "x", "v\"q"), &e);
    CHECK(e.ok());
}

// Search -> song -> sound -> similar songs, against a server on this machine.
TEST(music_end_to_end_local_server)
{
    t::PathServer srv;
    srv.files["/youtubei/v1/search?prettyPrint=false"] = file("ytmusic/search_songs.json");
    srv.files["/youtubei/v1/next?prettyPrint=false"] = file("ytmusic/radio.json");
    srv.files["/youtubei/v1/browse?prettyPrint=false"] = file("ytmusic/artist.json");
    srv.files["/youtubei/v1/visitor_id?prettyPrint=false"] = R"({"responseContext":{"visitorData":"v"}})";
    srv.files["/api/get?track_name=x"] = "{}";
    CHECK(srv.start(24100));
    std::string sb = t::scratch + "/appsb_yt";
    host::HostFileSystem(sb).makeDirs("/");
    host::HostPlatform plat(sb, "assets");
    {
        App app(plat);
        std::string err;
        CHECK(app.init(&err));
        app.hub->ytBase = app.hub->lyricsBase = app.hub->statsBase = app.hub->loader.wwwBase = app.hub->loader.musicBase = srv.url("");
        app.hub->loader.apiBase = srv.url("/nada");   // refused: the message reaches the user and the queue does not hang
        auto s = song("Tanto Faz", "Tim Bernardes", "ytmusic:abc123");
        app.hub->playOne(s);
        app.openNowPlaying();
        CHECK(until(plat, [&] { app.frame(); return app.queue.remaining() > 0; }));   // similar songs came by themselves
        CHECK(until(plat, [&] { app.frame(); return app.audio.state() == PlayState::Error; }, 20000));
        CHECK(app.audio.lastError().find("404") != std::string::npos);
        CHECK(app.currentTitle() == "Tocando");
    }
    srv.stop();
}

TEST(audio_player_memory_aac)
{
    std::string sb = t::scratch + "/appsb_aac";
    host::HostFileSystem(sb).makeDirs("/");
    host::HostPlatform plat(sb, "assets");
    t::PathServer srv;
    const std::string d = file("tone.m4a");
    CHECK(srv.start(24600));
    srv.files["/youtubei/v1/visitor_id?prettyPrint=false"] = R"({"responseContext":{"visitorData":"v"}})";
    ytaudio::Loader loader(plat);
    // The player address carries a random part: serve every path that starts like it through a small rule.
    loader.wwwBase = srv.url("");
    loader.apiBase = srv.url("");
    srv.anyPrefix["/youtubei/v1/player"] = R"({"playabilityStatus":{"status":"OK"},"videoDetails":{"videoId":"tom"},"streamingData":{"adaptiveFormats":[{"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":130000,"url":")" + srv.url("/som?x=1") + R"(","contentLength":")" + std::to_string(d.size()) + "\"}]}}";
    srv.anyPrefix["/som"] = d;
    AudioPlayer p(plat);
    CHECK(p.openMemory(loader.get("tom"), 6000));
    p.play();
    CHECK(until(plat, [&] { return p.getPosition() > 1000; }));
    p.seek(5000);
    CHECK(until(plat, [&] { return p.getPosition() >= 5000 && p.state() != PlayState::Error; }));
    CHECK(until(plat, [&] { return p.state() == PlayState::Ended; }));
    CHECK(p.getDuration() > 5900 && p.getDuration() < 6200);
    p.stop();
    srv.stop();
    CHECK(until(plat, [&] { return MultiFetch::activeThreads() == 0; }));
}
