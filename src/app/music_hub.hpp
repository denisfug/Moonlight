// The music side of the app, behind the screens: YouTube Music pages, the queue that never ends (songs
// with the same feel), history, "Para você", playlists, lyrics and stats.fm. Everything that waits for
// the network runs on worker threads; results are applied on the UI thread in tick().
#pragma once
#include <atomic>
#include <functional>
#include <memory>
#include <set>
#include <string>
#include <unordered_map>
#include <vector>

#include "core/json.hpp"
#include "music/vibe.hpp"
#include "music/ytaudio.hpp"
#include "music/ytcatalog.hpp"

namespace ml {

class App;

class MusicHub {
public:
    using Song = catalog::Song;
    using Apply = std::function<void()>;

    explicit MusicHub(App &a);
    void load();     // saved data only, no network
    void tick();     // UI thread, every frame
    void run(std::function<Apply()> work);   // work: worker thread, must not touch the App but http(); Apply: UI thread

    // blocking, for workers
    Json post(const std::string &endpoint, const std::string &body, std::string *err = nullptr);
    Json get(const std::string &url, std::string *err = nullptr);
    std::vector<Song> similar(const Song &s, std::string *err = nullptr);

    // playing
    void play(const std::vector<Song> &songs, size_t start, const std::string &from);
    void playOne(const Song &s);                 // this one, then its feel
    void smartShuffle();                         // one of the user's songs, then its feel
    void followFeel();                           // what comes next = the feel of the current one
    void queueNext(const Song &s);
    bool finding() const { return finding_; }
    void started(size_t track);                  // App::startTrack
    Song songOf(size_t track) const;
    size_t trackOf(const Song &s);               // adds it to the library once
    void forget() { index_.clear(); }            // the library was rebuilt
    std::string from;                            // where the queue came from ("Mix Rubel")
    ytaudio::Loader loader;

    // home
    std::vector<vibe::Mix> mixes, recap;
    std::vector<ytcatalog::Card> ready;          // playlists of YouTube Music with the user's artists
    std::vector<ytcatalog::Shelf> home;          // YouTube Music's own home
    std::string homeError;
    bool loading() const { return building_ || homeLoading_; }
    void refresh(bool force);                    // builds "Para você" once a day; asks for the home once per run
    std::vector<Song> recent() const;            // last played, no repeats
    int version = 0;                             // bumped when something the home shows changed

    // playlists of the user
    struct Playlist { std::string name; std::vector<Song> songs; };
    std::vector<Playlist> playlists;
    void savePlaylist(const std::string &name, const std::vector<Song> &songs);   // joins with one of the same name
    void deletePlaylist(size_t i);
    void removeFrom(size_t playlist, size_t song);

    // lyrics of the current song
    enum class Lyrics { None, Loading, Ready, Missing };
    Lyrics lyricsState = Lyrics::None;
    std::vector<vibe::Line> lyrics;
    void wantLyrics();                           // asks once per song

    // stats.fm
    std::string statsUser, statsError;
    size_t statsCount() const { return stats_.size(); }
    void linkStats(const std::string &text, std::function<void(const std::string &error)> done);
    void unlinkStats();

    void clearHistory();
    std::string ytBase = "https://music.youtube.com", lyricsBase = "https://lrclib.net", statsBase = "https://api.stats.fm";   // tests

private:
    App &app_;
    vibe::History history_;
    std::vector<vibe::Loved> stats_;
    std::unordered_map<std::string, size_t> index_;
    std::atomic_flag lock_ = ATOMIC_FLAG_INIT;
    std::vector<Apply> done_;
    bool building_ = false, homeLoading_ = false, homeAsked_ = false, growing_ = false, finding_ = false, dirtyHistory_ = false;
    std::string day_, lyricsFor_, grownFor_;
    uint64_t savedAt_ = 0;
    uint32_t shuffles_ = 0;
    std::vector<std::string> lastSeeds_;

    std::vector<vibe::Loved> loved() const;
    std::set<std::string> heardSongs() const;    // last six hours
    void grow();
    void build();
    void saveHome();
    void savePlaylists();
};

}  // namespace ml
