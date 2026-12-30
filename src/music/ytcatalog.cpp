#include "music/ytcatalog.hpp"

namespace ml::ytcatalog {

namespace {
const char kCtx[] = "\"context\":{\"client\":{\"clientName\":\"WEB_REMIX\",\"clientVersion\":\"1.20261201.01.00\",\"hl\":\"pt\",\"gl\":\"BR\"}}";

std::string text(const Json &o, const char *key)
{
    std::string s;
    const Json &runs = o[key]["runs"];
    for (size_t i = 0; i < runs.size(); i++) s += runs[i]["text"].asString();
    for (size_t p; (p = s.find("\xC2\xA0")) != std::string::npos;) s.replace(p, 2, " ");
    return s;
}

// Every object stored under `key`, at any depth.
void all(const Json &e, const std::string &key, std::vector<const Json *> &out)
{
    const auto &v = e.items();
    if (e.isObject()) for (size_t i = 0; i < v.size(); i++) { if (e.keys()[i] == key && v[i].isObject()) out.push_back(&v[i]); all(v[i], key, out); }
    else if (e.isArray()) for (const auto &x : v) all(x, key, out);
}
std::vector<const Json *> all(const Json &e, const std::string &key) { std::vector<const Json *> v; all(e, key, v); return v; }
const Json &first(const Json &e, const std::string &key) { static const Json *none = nullptr; if (!none) none = new Json(); auto v = all(e, key); return v.empty() ? *none : *v[0]; }

std::string cover(const Json &o)
{
    for (const char *k : {"thumbnail", "thumbnailRenderer"}) {
        const Json &t = first(o[k], "musicThumbnailRenderer")["thumbnail"]["thumbnails"];
        if (t.size()) return t[t.size() - 1]["url"].asString();
    }
    return "";
}
int seconds(const std::string &t)
{
    int total = 0, part = 0;
    bool any = false;
    for (char ch : t) { if (ch >= '0' && ch <= '9') { part = part * 10 + (ch - '0'); any = true; } else if (ch == ':') { total = (total + part) * 60; part = 0; } else if (ch != ' ') return 0; }
    return any ? total + part : 0;
}
std::string dots(std::string s) { for (size_t p; (p = s.find(" \xE2\x80\xA2 ")) != std::string::npos;) s.replace(p, 5, ", "); return s; }
bool starts(const std::string &s, const char *p) { return s.rfind(p, 0) == 0; }

bool card(const Json &o, Card &c)
{
    c.title = text(o, "title");
    if (c.title.empty()) return false;
    c.subtitle = dots(text(o, "subtitle"));
    c.art = cover(o);
    const Json &b = o["navigationEndpoint"]["browseEndpoint"];
    c.id = b["browseId"].asString();
    c.params = b["params"].asString();
    if (c.id.empty()) { c.id = o["navigationEndpoint"]["watchEndpoint"]["videoId"].asString(); c.kind = Card::Song; return !c.id.empty(); }
    if (starts(c.id, "UC")) c.kind = Card::Artist;
    else if (starts(c.id, "MPREb") || starts(c.id, "VL")) c.kind = Card::Collection;
    else return false;
    return true;
}

bool row(const Json &o, const std::string &who, const std::string &art, catalog::Song &s)
{
    const std::string &id = o["playlistItemData"]["videoId"].asString();
    if (id.empty()) return false;
    const Json &cols = o["flexColumns"];
    s.title = text(cols[0]["musicResponsiveListItemFlexColumnRenderer"], "text");
    if (s.title.empty()) return false;
    s.artist = text(cols[1]["musicResponsiveListItemFlexColumnRenderer"], "text");
    if (s.artist.empty()) s.artist = who;
    s.url = "ytmusic:" + id;
    s.art = cover(o);
    if (s.art.empty()) s.art = art;
    s.durationSec = seconds(text(o["fixedColumns"][0]["musicResponsiveListItemFixedColumnRenderer"], "text"));
    s.source = kName;
    return true;
}

std::vector<Shelf> shelves(const Json &root)
{
    std::vector<Shelf> out;
    for (const Json *c : all(root, "musicCarouselShelfRenderer")) {
        Shelf s;
        s.title = text((*c)["header"]["musicCarouselShelfBasicHeaderRenderer"], "title");
        const Json &items = (*c)["contents"];
        for (size_t i = 0; i < items.size(); i++) {
            Card k;
            const Json &two = items[i]["musicTwoRowItemRenderer"], &line = items[i]["musicResponsiveListItemRenderer"];
            catalog::Song song;
            if (!two.isNull()) { if (card(two, k)) s.cards.push_back(std::move(k)); }
            else if (!line.isNull() && row(line, "", "", song)) { k.kind = Card::Song; k.id = song.url.substr(8); k.title = song.title; k.subtitle = song.artist; k.art = song.art; s.cards.push_back(std::move(k)); }
        }
        if (!s.cards.empty() && !s.title.empty()) out.push_back(std::move(s));
    }
    return out;
}

std::string clean(std::string t)
{
    for (const char *mark : {"De Wikip", "From Wikip"}) { size_t p = t.find(mark); if (p != std::string::npos) { t = t.substr(0, p); while (!t.empty() && (t.back() == '\n' || t.back() == ' ')) t.pop_back(); t += "\n\nFonte: Wikip\xC3\xA9" "dia"; } }
    return t;
}

std::string token(const Json &list)
{
    auto c = all(list, "continuationItemRenderer");
    if (c.empty()) return "";
    return first(*c.back(), "continuationCommand")["token"].asString();
}
}  // namespace

std::string browseBody(const std::string &id, const std::string &params, const std::string &continuation)
{
    std::string s = std::string("{") + kCtx;
    if (!continuation.empty()) return s + ",\"continuation\":\"" + jsonEscape(continuation) + "\"}";
    s += ",\"browseId\":\"" + jsonEscape(id) + "\"";
    if (!params.empty()) s += ",\"params\":\"" + jsonEscape(params) + "\"";
    return s + "}";
}
std::string searchBody(const std::string &query, bool artists)
{
    return std::string("{") + kCtx + ",\"query\":\"" + jsonEscape(query) + "\",\"params\":\"" +
           (artists ? "Eg-KAQwIABAAGAAgASgAMABqChAEEAUQAxAKEAk%3D" : "EgWKAQIIAWoKEAoQAxAEEAkQBQ==") + "\"}";
}
std::string radioBody(const std::string &id)
{
    return std::string("{") + kCtx + ",\"videoId\":\"" + jsonEscape(id) + "\",\"playlistId\":\"RDAMVM" + jsonEscape(id) + "\"}";
}

std::vector<catalog::Song> parseSongs(const Json &root)
{
    std::vector<catalog::Song> out;
    for (const Json *o : all(root["contents"], "musicResponsiveListItemRenderer")) {
        catalog::Song s;
        if (!row(*o, "", "", s)) continue;
        // "Música • Tim Bernardes • Recomeçar • 3:56": artist first, length last.
        const Json &runs = (*o)["flexColumns"][1]["musicResponsiveListItemFlexColumnRenderer"]["text"]["runs"];
        std::string who, plain;
        for (size_t i = 0; i < runs.size(); i++) {
            const std::string &t = runs[i]["text"].asString(), &b = runs[i]["navigationEndpoint"]["browseEndpoint"]["browseId"].asString();
            if (starts(b, "UC")) who += (who.empty() ? "" : ", ") + t;
            else if (starts(b, "MPREb")) s.album = t;
            else if (int n = t.find(':') != std::string::npos ? seconds(t) : 0) s.durationSec = n;
            else if (plain.empty() && t.size() > 1 && t.find("\xE2\x80\xA2") == std::string::npos && t != "Música" && t != "Song" && t != "Vídeo") plain = t;
        }
        s.artist = who.empty() ? plain : who;
        out.push_back(std::move(s));
    }
    return out;
}

std::vector<Card> parseArtists(const Json &root)
{
    std::vector<Card> out;
    for (const Json *o : all(root["contents"], "musicResponsiveListItemRenderer")) {
        Card c;
        c.id = (*o)["navigationEndpoint"]["browseEndpoint"]["browseId"].asString();
        if (!starts(c.id, "UC")) continue;
        c.kind = Card::Artist;
        c.title = text((*o)["flexColumns"][0]["musicResponsiveListItemFlexColumnRenderer"], "text");
        c.subtitle = "Artista";
        c.art = cover(*o);
        out.push_back(std::move(c));
    }
    return out;
}

std::vector<catalog::Song> parseRadio(const Json &root)
{
    std::vector<catalog::Song> out;
    for (const Json *o : all(root["contents"], "playlistPanelVideoRenderer")) {
        const std::string &id = (*o)["videoId"].asString();
        if (id.empty()) continue;
        catalog::Song s;
        s.url = "ytmusic:" + id;
        s.title = text(*o, "title");
        s.artist = text(*o, "longBylineText");
        size_t cut = s.artist.find(" \xE2\x80\xA2 ");
        if (cut != std::string::npos) s.artist.resize(cut);
        const Json &t = (*o)["thumbnail"]["thumbnails"];
        if (t.size()) s.art = t[t.size() - 1]["url"].asString();
        s.durationSec = seconds(text(*o, "lengthText"));
        s.source = kName;
        if (!s.title.empty()) out.push_back(std::move(s));
    }
    return out;
}

Page parseArtist(const Json &root, const std::string &id)
{
    Page p;
    p.id = id;
    p.artist = true;
    const Json &a = root["header"]["musicImmersiveHeaderRenderer"], &b = root["header"]["musicVisualHeaderRenderer"], &h = a.isNull() ? b : a;
    p.title = text(h, "title");
    p.subtitle = text(h, "monthlyListenerCount");
    p.about = text(h, "description");
    if (p.about.empty()) p.about = text(first(root["contents"], "musicDescriptionShelfRenderer"), "description");
    p.about = clean(p.about);
    p.art = cover(h);
    for (const Json *o : all(first(root["contents"], "musicShelfRenderer"), "musicResponsiveListItemRenderer")) { catalog::Song s; if (row(*o, p.title, "", s)) p.songs.push_back(std::move(s)); }
    p.shelves = shelves(root["contents"]);
    return p;
}

Page parseCollection(const Json &root, const std::string &id)
{
    Page p;
    p.id = id;
    const Json &h = first(root["contents"], "musicResponsiveHeaderRenderer");
    p.title = text(h, "title");
    const std::string who = text(h, "straplineTextOne");
    p.subtitle = dots(text(h, "subtitle"));
    if (!who.empty()) p.subtitle = who + (p.subtitle.empty() ? "" : ", " + p.subtitle);
    p.about = clean(text(first(h["description"], "musicDescriptionShelfRenderer"), "description"));
    p.art = cover(h);
    const Json &second = root["contents"]["twoColumnBrowseResultsRenderer"]["secondaryContents"];
    const Json &pl = first(second, "musicPlaylistShelfRenderer"), &list = pl.isNull() ? first(second, "musicShelfRenderer") : pl;
    for (const Json *o : all(list, "musicResponsiveListItemRenderer")) { catalog::Song s; if (row(*o, who, p.art, s)) p.songs.push_back(std::move(s)); }
    p.next = token(list);
    p.shelves = shelves(second);
    return p;
}

void parseMore(const Json &root, Page &p)
{
    size_t before = p.songs.size();
    for (const Json *o : all(root, "musicResponsiveListItemRenderer")) { catalog::Song s; if (row(*o, "", p.art, s)) p.songs.push_back(std::move(s)); }
    p.next = p.songs.size() > before ? token(root) : "";
}

std::vector<Shelf> parseHome(const Json &root) { return shelves(root["contents"]); }

std::string sized(const std::string &art, int px)
{
    if (art.find("googleusercontent.com") == std::string::npos && art.find("ggpht.com") == std::string::npos) return art;
    size_t eq = art.rfind('=');
    if (eq == std::string::npos || eq < art.rfind('/')) eq = art.size();
    const std::string n = std::to_string(px);
    return art.substr(0, eq) + "=w" + n + "-h" + n + "-l90-rj";
}

std::string playlistIn(const std::string &t)
{
    if (t.find("youtu") == std::string::npos) return "";
    size_t p = t.find("list=");
    if (p == std::string::npos) return "";
    std::string id;
    for (p += 5; p < t.size(); p++) { char ch = t[p]; if (!((ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || ch == '-' || ch == '_')) break; id += ch; }
    return id;
}

}  // namespace ml::ytcatalog
