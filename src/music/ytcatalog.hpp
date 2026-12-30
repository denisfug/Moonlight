// Pages of YouTube Music (artist, album, playlist, home, similar songs), read as the phone app does.
// Only builds request bodies and reads answers: the network is in app/music_hub.
#pragma once
#include <string>
#include <vector>

#include "core/json.hpp"
#include "music/catalog.hpp"

namespace ml::ytcatalog {

constexpr const char *kName = "YouTube Music";   // songs are "ytmusic:<id>"; "ytmusic:?<words>" is found by name when played

struct Card {
    enum Kind { Artist, Collection, Song } kind = Collection;
    std::string id, params, title, subtitle, art;
};
struct Shelf { std::string title; std::vector<Card> cards; };
struct Page {   // an artist, an album or a playlist
    std::string id, title, subtitle, about, art;
    bool artist = false;
    std::vector<catalog::Song> songs;
    std::vector<Shelf> shelves;
    std::string next;   // continuation, "" at the end
};

std::string browseBody(const std::string &id, const std::string &params = "", const std::string &continuation = "");
std::string searchBody(const std::string &query, bool artists);
std::string radioBody(const std::string &videoId);

std::vector<catalog::Song> parseSongs(const Json &root);     // search, only songs
std::vector<Card> parseArtists(const Json &root);            // search, only artists
std::vector<catalog::Song> parseRadio(const Json &root);
Page parseArtist(const Json &root, const std::string &id);
Page parseCollection(const Json &root, const std::string &id);
void parseMore(const Json &root, Page &into);                // continuation
std::vector<Shelf> parseHome(const Json &root);

// The cover at a useful size (they come tiny or huge).
std::string sized(const std::string &art, int px);
// Playlist id in a pasted link, "" when there is none.
std::string playlistIn(const std::string &text);

}  // namespace ml::ytcatalog
