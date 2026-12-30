// What the person likes and what to play from it: the same accounts the phone app makes (data/Taste.kt,
// ForYou.kt, Vibe.kt, RecapSeason.kt, LrcParser.kt). No network and no platform here.
#pragma once
#include <cstdint>
#include <map>
#include <set>
#include <string>
#include <vector>

#include "core/json.hpp"
#include "music/catalog.hpp"

namespace ml::vibe {

using Song = catalog::Song;

std::string songKey(const std::string &title);    // name without "(Ao Vivo)", "feat. X", "- Remastered"
std::string who(const std::string &artist);       // the main artist, without accents or case
std::string mainArtist(const std::string &artist);

struct Play { Song song; int64_t at = 0; int listenedSec = 0; };   // at: Unix seconds
struct Loved { Song song; double weight = 0; };

// History kept on the console.
class History {
public:
    static constexpr size_t kMax = 800;
    void add(const Song &s, int64_t at);          // starts to play
    void listened(int seconds);                   // of the last one
    const std::vector<Play> &plays() const { return plays_; }   // newest first
    Json save() const;
    void load(const Json &j);
    void clear() { plays_.clear(); }

private:
    std::vector<Play> plays_;
};
Json songJson(const Song &s);
Song songFrom(const Json &j);

struct Rng { uint32_t s; double next(); };   // 0..1

std::vector<Loved> loved(const std::vector<Play> &plays, const std::vector<std::vector<Loved>> &others, int64_t now);
std::map<std::string, double> artists(const std::vector<Loved> &l);   // 0..1
std::vector<Loved> seeds(const std::vector<Loved> &l, size_t n, Rng &r);
// YouTube Music's order, without other versions, repeats and what was just played.
std::vector<Song> pick(const std::vector<Song> &all, const std::string &title, const std::set<std::string> &skipUrls, const std::set<std::string> &skipSongs, const std::map<std::string, double> &love);
std::vector<Song> blend(const Song &seed, const std::vector<Song> &like, const std::vector<Loved> &l, Rng &r);

struct Mix { std::string id, title, about; std::vector<Song> songs; };
std::vector<Mix> mixes(const std::vector<Loved> &l, const std::vector<std::pair<Song, std::vector<Song>>> &radios, Rng &r);

// The recap shows in the last two days of a month and the first two of the next; at New Year, the whole year.
std::vector<Mix> recap(const std::vector<Play> &plays, int64_t now, int utcOffsetSec = -3 * 3600);

struct Line { int64_t ms; std::string text; };   // ms < 0: lyrics without times
std::vector<Line> parseLyrics(const Json &lrclib);
int lineAt(const std::vector<Line> &l, int64_t ms);   // -1 before the first

// stats.fm: public profile, no password.
std::string statsUser(const std::string &text);
std::vector<Loved> parseStats(const Json &j, double top);   // no address yet: found by name when played

}  // namespace ml::vibe
