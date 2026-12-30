#include "music/vibe.hpp"

#include <algorithm>
#include <cmath>
#include <ctime>

namespace ml::vibe {

namespace {
// Lower case letters and digits, accents removed (Latin-1 and Latin Extended-A cover the names we see).
std::string plain(const std::string &s)
{
    static const char latin[] = "aaaaaaaceeeeiiiidnooooo ouuuuypsaaaaaaaceeeeiiiidnooooo ouuuuypy";
    std::string o;
    for (size_t i = 0; i < s.size(); i++) {
        const unsigned char c = static_cast<unsigned char>(s[i]);
        if (c >= 'A' && c <= 'Z') o += char(c + 32);
        else if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) o += char(c);
        else if (c == 0xC3 && i + 1 < s.size()) { const int k = static_cast<unsigned char>(s[++i]) - 0x80; if (k >= 0 && k < 64 && latin[k] != ' ') o += latin[k]; }
        else if (c >= 0xC4) { o += char(c); }
        else if (c >= 0x80) o += char(c);
    }
    return o;
}
std::string lowerAscii(std::string s) { for (char &c : s) if (c >= 'A' && c <= 'Z') c = char(c + 32); return s; }
std::string trim(std::string s) { while (!s.empty() && s.back() == ' ') s.pop_back(); size_t i = 0; while (i < s.size() && s[i] == ' ') i++; return s.substr(i); }
bool unknown(const std::string &a) { return a.empty() || a == "Artista desconhecido" || a == "<unknown>"; }
bool ytUrl(const Song &s) { return s.url.rfind("ytmusic:", 0) == 0; }
std::string key(const Song &s) { return songKey(s.title) + "|" + who(s.artist); }
}  // namespace

std::string songKey(const std::string &title)
{
    std::string t;
    int depth = 0;
    for (char c : title) { if (c == '(' || c == '[') depth++; if (!depth) t += c; if ((c == ')' || c == ']') && depth) depth--; }
    size_t p = t.find(" - ");
    if (p != std::string::npos && p > 0) t.resize(p);
    std::string l = lowerAscii(t);
    for (const char *m : {" feat. ", " feat ", " ft. ", " ft ", " part. "}) { p = l.find(m); if (p != std::string::npos && p > 0) { t.resize(p); l.resize(p); } }
    std::string k = plain(t);
    return k.empty() ? plain(title) : k;
}

std::string mainArtist(const std::string &a)
{
    std::string l = lowerAscii(a);
    size_t cut = a.size();
    for (const char *m : {",", ";", " & ", " feat", " ft.", " ft ", " part.", " e "}) {
        size_t p = l.find(m);
        if (p == std::string::npos || p == 0) continue;
        if (std::string(m) == " e " && !(p + 3 < a.size() && ((a[p + 3] >= 'A' && a[p + 3] <= 'Z') || static_cast<unsigned char>(a[p + 3]) == 0xC3))) continue;
        cut = std::min(cut, p);
    }
    std::string r = trim(a.substr(0, cut));
    return r.empty() ? trim(a) : r;
}
std::string who(const std::string &a) { return plain(mainArtist(a)); }

double Rng::next() { if (!s) s = 88172645u; s ^= s << 13; s ^= s >> 17; s ^= s << 5; return double(s % 1000003u) / 1000003.0; }

Json songJson(const Song &s)
{
    Json o = Json::object();
    o.set("t", Json::string(s.title));
    o.set("a", Json::string(s.artist));
    if (!s.album.empty()) o.set("l", Json::string(s.album));
    o.set("u", Json::string(s.url));
    if (!s.art.empty()) o.set("c", Json::string(s.art));
    if (s.durationSec) o.set("d", Json::number(s.durationSec));
    return o;
}
Song songFrom(const Json &j)
{
    Song s;
    s.title = j["t"].asString();
    s.artist = j["a"].asString();
    s.album = j["l"].asString();
    s.url = j["u"].asString();
    s.art = j["c"].asString();
    s.durationSec = int(j["d"].asInt(0));
    return s;
}

void History::add(const Song &s, int64_t at)
{
    if (s.title.empty()) return;
    plays_.insert(plays_.begin(), Play{s, at, 0});
    if (plays_.size() > kMax) plays_.resize(kMax);
}
void History::listened(int sec) { if (!plays_.empty()) plays_[0].listenedSec = std::max(plays_[0].listenedSec, sec); }
Json History::save() const
{
    Json a = Json::array();
    for (const auto &p : plays_) { Json o = songJson(p.song); o.set("at", Json::number(double(p.at))); o.set("s", Json::number(p.listenedSec)); a.push(std::move(o)); }
    Json j = Json::object();
    j.set("plays", std::move(a));
    return j;
}
void History::load(const Json &j)
{
    plays_.clear();
    const Json &a = j["plays"];
    for (size_t i = 0; i < a.size() && plays_.size() < kMax; i++) { Play p{songFrom(a[i]), a[i]["at"].asInt(0), int(a[i]["s"].asInt(0))}; if (!p.song.title.empty()) plays_.push_back(std::move(p)); }
}

std::vector<Loved> loved(const std::vector<Play> &plays, const std::vector<std::vector<Loved>> &others, int64_t now)
{
    std::map<std::string, Loved> sum;
    auto put = [&](const Song &s, double w) {
        if (s.title.empty()) return;
        auto it = sum.find(key(s));
        if (it == sum.end()) { sum[key(s)] = {s, w}; return; }
        Loved &l = it->second;
        l.weight += w;
        // The user's own file, then the exact song, then only a name.
        auto rank = [](const Song &x) { return x.url.empty() ? 2 : ytUrl(x) ? 1 : 0; };
        if (rank(s) < rank(l.song)) { std::string art = l.song.art; l.song = s; if (l.song.art.empty()) l.song.art = art; }
        if (l.song.art.empty()) l.song.art = s.art;
    };
    for (const auto &p : plays) {
        const double days = std::max(0.0, double(now - p.at) / 86400), w = p.listenedSec >= 30 ? 1.0 : (p.listenedSec > 0 && p.listenedSec < 15) ? -0.5 : 0.0;
        if (days < 180) put(p.song, w * std::pow(0.5, days / 45));
    }
    for (const auto &l : others) for (const auto &x : l) put(x.song, x.weight);
    std::vector<Loved> out;
    for (auto &x : sum) if (x.second.weight > 0.2) out.push_back(x.second);
    std::stable_sort(out.begin(), out.end(), [](const Loved &a, const Loved &b) { return a.weight > b.weight; });
    return out;
}

std::map<std::string, double> artists(const std::vector<Loved> &l)
{
    std::map<std::string, double> m;
    for (const auto &x : l) if (!unknown(x.song.artist)) m[who(x.song.artist)] += x.weight;
    double top = 0;
    for (auto &x : m) { x.second = std::pow(x.second, 0.6); top = std::max(top, x.second); }
    if (top > 0) for (auto &x : m) x.second /= top;
    return m;
}

std::vector<Loved> seeds(const std::vector<Loved> &l, size_t n, Rng &r)
{
    std::vector<Loved> pool(l.begin(), l.begin() + long(std::min<size_t>(l.size(), 200))), out;
    std::set<std::string> used;
    while (out.size() < n && !pool.empty()) {
        double total = 0;
        for (const auto &x : pool) total += x.weight;
        double at = r.next() * total;
        size_t i = 0;
        while (i + 1 < pool.size() && (at -= pool[i].weight) > 0) i++;
        Loved s = pool[i];
        pool.erase(pool.begin() + long(i));
        if (used.insert(who(s.song.artist)).second) out.push_back(std::move(s));
    }
    return out;
}

std::vector<Song> pick(const std::vector<Song> &all, const std::string &title, const std::set<std::string> &skipUrls, const std::set<std::string> &skipSongs, const std::map<std::string, double> &love)
{
    std::set<std::string> seen{songKey(title)};
    std::vector<std::pair<double, Song>> v;
    for (const auto &s : all) {
        const std::string k = songKey(s.title);
        if (s.title.empty() || skipUrls.count(s.url) || skipSongs.count(k) || !seen.insert(k).second) continue;
        auto it = love.find(who(s.artist));
        v.push_back({double(v.size()) - (it == love.end() ? 0 : 5 * it->second), s});
    }
    std::stable_sort(v.begin(), v.end(), [](const auto &a, const auto &b) { return a.first < b.first; });
    std::vector<Song> out;
    for (auto &x : v) out.push_back(std::move(x.second));
    return out;
}

std::vector<Song> blend(const Song &seed, const std::vector<Song> &like, const std::vector<Loved> &l, Rng &r)
{
    std::set<std::string> around{who(seed.artist)}, there{songKey(seed.title)};
    for (const auto &s : like) { around.insert(who(s.artist)); there.insert(songKey(s.title)); }
    std::vector<Song> mine;
    for (const auto &x : l) if (mine.size() < 24 && around.count(who(x.song.artist)) && !there.count(songKey(x.song.title))) mine.push_back(x.song);
    for (size_t i = mine.size(); i > 1; i--) std::swap(mine[i - 1], mine[std::min(i - 1, size_t(r.next() * double(i)))]);
    if (mine.size() > 10) mine.resize(10);
    std::vector<Song> out{seed};
    size_t m = 0;
    for (size_t i = 0; i < like.size(); i++) { out.push_back(like[i]); if (i % 2 == 1 && m < mine.size()) out.push_back(mine[m++]); }
    return out;
}

std::vector<Mix> mixes(const std::vector<Loved> &l, const std::vector<std::pair<Song, std::vector<Song>>> &radios, Rng &r)
{
    std::vector<Mix> out;
    std::set<std::string> known;
    for (const auto &x : l) known.insert(songKey(x.song.title));
    const auto love = artists(l);
    std::map<std::string, std::pair<Song, double>> score;
    for (const auto &rd : radios)
        for (size_t i = 0; i < rd.second.size(); i++) {
            const Song &s = rd.second[i];
            const std::string k = songKey(s.title);
            if (known.count(k)) continue;
            auto a = love.find(who(s.artist));
            auto &e = score[k];
            if (e.first.title.empty()) e.first = s;
            e.second += (1 - double(i) / 60) * (1 + 0.6 * (a == love.end() ? 0 : a->second));
        }
    std::vector<std::pair<Song, double>> best;
    for (auto &x : score) best.push_back(x.second);
    std::stable_sort(best.begin(), best.end(), [](const auto &a, const auto &b) { return a.second > b.second; });
    if (best.size() >= 8) {
        Mix m{"novas", "Novas para você", "Perto do que você gosta, sem repetir o que já ouviu", {}};
        for (size_t i = 0; i < best.size() && i < 40; i++) m.songs.push_back(best[i].first);
        out.push_back(std::move(m));
    }
    for (size_t k = 0; k < radios.size() && k < 5; k++) {
        const Song &seed = radios[k].first;
        std::vector<Song> like(radios[k].second.begin(), radios[k].second.begin() + long(std::min<size_t>(40, radios[k].second.size())));
        Mix m;
        const std::string name = unknown(seed.artist) ? seed.title : mainArtist(seed.artist);
        m.id = "mix-" + who(name);
        m.title = "Mix " + name;
        std::set<std::string> names{name};
        for (const auto &s : like) { if (names.size() > 3) break; std::string n = mainArtist(s.artist); if (names.insert(n).second) m.about += (m.about.empty() ? "" : ", ") + n; }
        std::set<std::string> seen;
        for (auto &s : blend(seed, like, l, r)) if (seen.insert(songKey(s.title)).second) m.songs.push_back(std::move(s));
        if (m.songs.size() >= 8) out.push_back(std::move(m));
    }
    if (l.size() >= 8) {
        Mix m{"amadas", "Suas preferidas", "As que você mais ouve", {}};
        for (size_t i = 0; i < l.size() && i < 60; i++) m.songs.push_back(l[i].song);
        out.push_back(std::move(m));
    }
    return out;
}

std::vector<Mix> recap(const std::vector<Play> &plays, int64_t now, int off)
{
    // Civil dates from the day number (Howard Hinnant's algorithm).
    auto civil = [](int64_t days, int &y, int &m, int &d) {
        days += 719468;
        const int64_t era = (days >= 0 ? days : days - 146096) / 146097;
        const unsigned doe = unsigned(days - era * 146097), yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
        const unsigned doy = doe - (365 * yoe + yoe / 4 - yoe / 100), mp = (5 * doy + 2) / 153;
        d = int(doy - (153 * mp + 2) / 5 + 1);
        m = int(mp < 10 ? mp + 3 : mp - 9);
        y = int(int64_t(yoe) + era * 400) + (m <= 2);
    };
    int y, m, d, y2, m2, d2;
    const int64_t day = (now + off) / 86400;
    civil(day, y, m, d);
    civil(day + 2, y2, m2, d2);
    int ry = y, rm = m;
    if (m2 != m) {}
    else if (d <= 2 || (m == 1 && d <= 7)) { if (--rm == 0) { rm = 12; ry--; } }
    else return {};
    static const char *const names[] = {"janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro"};
    auto make = [&](bool year) {
        std::map<std::string, std::pair<Song, int>> n;
        int64_t sec = 0;
        std::set<std::string> who_;
        for (const auto &p : plays) {
            int py, pm, pd;
            civil((p.at + off) / 86400, py, pm, pd);
            if (py != ry || (!year && pm != rm) || p.listenedSec < 30) continue;
            auto &e = n[key(p.song)];
            if (!e.second++) e.first = p.song;
            sec += p.listenedSec;
            who_.insert(who(p.song.artist));
        }
        Mix x;
        x.id = year ? "retro-ano" : "retro-mes";
        x.title = year ? "Retrospectiva de " + std::to_string(ry) : "Retrospectiva de " + std::string(names[rm - 1]);
        x.about = std::to_string(sec / 60) + " minutos, " + std::to_string(n.size()) + " músicas, " + std::to_string(who_.size()) + " artistas";
        std::vector<std::pair<Song, int>> v;
        for (auto &e : n) v.push_back(e.second);
        std::stable_sort(v.begin(), v.end(), [](const auto &a, const auto &b) { return a.second > b.second; });
        for (size_t i = 0; i < v.size() && i < 50; i++) x.songs.push_back(v[i].first);
        return x;
    };
    std::vector<Mix> out;
    if (rm == 12) out.push_back(make(true));
    out.push_back(make(false));
    out.erase(std::remove_if(out.begin(), out.end(), [](const Mix &x) { return x.songs.empty(); }), out.end());
    return out;
}

std::vector<Line> parseLyrics(const Json &j)
{
    std::vector<Line> out;
    const bool timed = !j["syncedLyrics"].asString().empty();
    const std::string &t = timed ? j["syncedLyrics"].asString() : j["plainLyrics"].asString();
    for (size_t at = 0; at < t.size();) {
        size_t end = t.find('\n', at);
        if (end == std::string::npos) end = t.size();
        std::string l = t.substr(at, end - at);
        at = end + 1;
        if (!l.empty() && l.back() == '\r') l.pop_back();
        if (!timed) { out.push_back({-1, trim(l)}); continue; }
        std::vector<int64_t> times;   // "[00:12.50][01:10.00] text"
        while (l.size() > 6 && l[0] == '[' && l[1] >= '0' && l[1] <= '9') {
            size_t close = l.find(']');
            if (close == std::string::npos) break;
            int64_t min = 0, ms = 0, num = 0, unit = 0;
            for (size_t i = 1; i < close; i++) {
                char ch = l[i];
                if (ch == ':') { min = num; num = 0; }
                else if (ch == '.') { ms = num * 1000; num = 0; unit = 100; }
                else if (ch >= '0' && ch <= '9') { if (unit) { ms += (ch - '0') * unit; unit /= 10; if (!unit) break; } else num = num * 10 + (ch - '0'); }
            }
            times.push_back(min * 60000 + (ms ? ms : num * 1000));
            l.erase(0, close + 1);
        }
        for (int64_t x : times) out.push_back({x, trim(l)});
    }
    if (timed) std::stable_sort(out.begin(), out.end(), [](const Line &a, const Line &b) { return a.ms < b.ms; });
    while (!out.empty() && out.back().text.empty()) out.pop_back();
    return out;
}

int lineAt(const std::vector<Line> &l, int64_t ms)
{
    int at = -1;
    for (size_t i = 0; i < l.size() && l[i].ms >= 0 && l[i].ms <= ms; i++) at = int(i);
    return at;
}

std::string statsUser(const std::string &text)
{
    std::string t = trim(text);
    t = t.substr(0, t.find('?'));
    while (!t.empty() && t.back() == '/') t.pop_back();
    size_t p = t.find("stats.fm/");
    if (p != std::string::npos) { t = t.substr(p + 9); if (t.rfind("user/", 0) == 0) t = t.substr(5); t = t.substr(0, t.find('/')); }
    if (!t.empty() && t[0] == '@') t = t.substr(1);
    return t;
}

std::vector<Loved> parseStats(const Json &j, double top)
{
    std::vector<Loved> out;
    const Json &a = j["items"];
    for (size_t i = 0; i < a.size(); i++) {
        const Json &t = a[i]["track"];
        Song s;
        s.title = t["name"].asString();
        for (size_t k = 0; k < t["artists"].size(); k++) s.artist += (k ? ", " : "") + t["artists"][k]["name"].asString();
        s.art = t["albums"][0]["image"].asString();
        s.durationSec = int(t["durationMs"].asInt(0) / 1000);
        if (!s.title.empty()) out.push_back({s, top * (1 - 0.7 * double(i) / double(a.size()))});
    }
    return out;
}

}  // namespace ml::vibe
