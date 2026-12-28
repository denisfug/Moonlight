#include "addons/free_cinema.hpp"

#include <algorithm>
#include <vector>

namespace ml::freecinema {

namespace {

struct Shelf { const char *id, *name, *where; };
const Shelf kShelves[] = {
    {"classicos", "Clássicos para ver agora", "collection:feature_films"},
    {"portugues", "Em português", "collection:feature_films AND (language:por OR language:Portuguese)"},
    {"terror", "Terror e ficção científica", "collection:SciFi_Horror"},
    {"comedia", "Comédias antigas", "collection:Comedy_Films"},
    {"noir", "Filmes noir", "collection:Film_Noir"},
    {"mudo", "Cinema mudo", "collection:silent_films"},
};
const char kAll[] = "(collection:feature_films OR collection:SciFi_Horror OR collection:Comedy_Films OR collection:Film_Noir OR collection:silent_films)";
// H.264 only: it is what the console's own player opens.
const char kGood[] = " AND mediatype:movies AND format:\"h.264\" AND NOT title:(sex OR nude OR naked OR striptease)";

Json s(const std::string &v) { return Json::string(v); }
Json one(Json v) { Json a = Json::array(); a.push(std::move(v)); return a; }

// The Archive gives a string, a number or a list for the same field.
std::string text(const Json &j)
{
    if (j.isArray()) return j.size() ? text(j[size_t(0)]) : "";
    if (j.isNumber()) return std::to_string(j.asInt());
    return j.asString();
}

std::string poster(const std::string &item) { return "https://archive.org/services/img/" + item; }

std::string searchUrl(const std::string &where, int rows)
{
    return "https://archive.org/advancedsearch.php?q=" + percentEncode(where + kGood) +
           "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=year&sort%5B%5D=downloads+desc&rows=" + std::to_string(rows) + "&output=json";
}

// Words only: the rest has a meaning in the Archive's query language.
std::string words(const std::string &t)
{
    std::string o;
    for (char ch : t) {
        unsigned char u = static_cast<unsigned char>(ch);
        bool keep = u >= 0x80 || (ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
        o += keep ? ch : ' ';
    }
    size_t a = o.find_first_not_of(' '), b = o.find_last_not_of(' ');
    return a == std::string::npos ? "" : o.substr(a, b - a + 1);
}

std::string plain(const std::string &t, const std::string &year)
{
    std::string o;
    int depth = 0;
    for (char ch : t) {
        if (ch == '(' || ch == '[') depth++;
        else if (ch == ')' || ch == ']') { if (depth) depth--; }
        else if (!depth) {
            if (ch >= 'A' && ch <= 'Z') ch = char(ch + 32);
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) o += ch;
            else if (!o.empty() && o.back() != ' ') o += ' ';
        }
    }
    size_t y = year.empty() ? std::string::npos : o.find(year);
    if (y != std::string::npos) o.erase(y, year.size());
    while (!o.empty() && o.back() == ' ') o.pop_back();
    return o.compare(0, 4, "the ") == 0 ? o.substr(4) : o;
}

std::string unhtml(const std::string &t)
{
    std::string o;
    bool tag = false;
    for (char ch : t) {
        if (ch == '<') { tag = true; if (!o.empty() && o.back() != ' ' && o.back() != '\n') o += ' '; }
        else if (ch == '>' && tag) tag = false;
        else if (!tag) o += ch;
    }
    const char *ent[][2] = {{"&amp;", "&"}, {"&quot;", "\""}, {"&#39;", "'"}, {"&nbsp;", " "}};
    for (auto &e : ent)
        for (size_t p = o.find(e[0]); p != std::string::npos; p = o.find(e[0], p + 1)) o.replace(p, std::string(e[0]).size(), e[1]);
    return o;
}

Json manifest()
{
    Json m = Json::object();
    m.set("id", s("moonlight.cinemalivre"));
    m.set("version", s("1.0.0"));
    m.set("name", s("Cinema livre"));
    m.set("description", s("Filmes do acervo do Internet Archive, de graça."));
    m.set("types", one(s("movie")));
    Json res = Json::array(), ids = Json::array(), st = Json::object(), cats = Json::array();
    ids.push(s("ia:"));
    m.set("idPrefixes", ids);
    st.set("name", s("stream"));
    st.set("types", one(s("movie")));
    ids.push(s("tt"));
    st.set("idPrefixes", ids);
    res.push(s("catalog"));
    res.push(s("meta"));
    res.push(st);
    m.set("resources", res);
    auto cat = [](const char *id, const char *name) {
        Json c = Json::object();
        c.set("type", s("movie"));
        c.set("id", s(id));
        c.set("name", s(name));
        return c;
    };
    for (const auto &sh : kShelves) cats.push(cat(sh.id, sh.name));
    Json q = Json::object(), find = cat("busca", "Cinema livre");
    q.set("name", s("search"));
    q.set("isRequired", Json::boolean(true));
    find.set("extra", one(q));
    cats.push(find);
    m.set("catalogs", cats);
    return m;
}

Json meta(const std::string &id, const Json &root)
{
    const Json &m = root["metadata"];
    Json o = Json::object(), out = Json::object();
    o.set("id", s(id));
    o.set("type", s("movie"));
    o.set("name", s(text(m["title"])));
    o.set("poster", s(poster(id.substr(3))));
    std::string year = text(m["year"]);
    o.set("releaseInfo", s(year.empty() ? text(m["date"]).substr(0, 4) : year));
    o.set("description", s(unhtml(text(m["description"]))));
    out.set("meta", o);
    return out;
}

}  // namespace

Json catalog(const Json &search)
{
    Json metas = Json::array(), out = Json::object();
    for (const auto &d : search["response"]["docs"].items()) {
        std::string item = text(d["identifier"]);
        if (item.empty()) continue;
        Json m = Json::object();
        m.set("id", s("ia:" + item));
        m.set("type", s("movie"));
        m.set("name", s(text(d["title"])));
        m.set("poster", s(poster(item)));
        m.set("releaseInfo", s(text(d["year"])));
        metas.push(m);
    }
    out.set("metas", metas);
    return out;
}

Json streams(const std::string &item, const Json &metadata)
{
    struct F { std::string name, format; int height; double size; bool original; };
    std::vector<F> files;
    for (const auto &f : metadata["files"].items()) {
        F x{text(f["name"]), text(f["format"]), std::atoi(text(f["height"]).c_str()), std::atof(text(f["size"]).c_str()), text(f["source"]) == "original"};
        if (x.name.size() < 5 || x.name.compare(x.name.size() - 4, 4, ".mp4") != 0) continue;
        if (x.height > 1080) continue;
        files.push_back(x);
    }
    // The Archive's own H.264 copies are regular; an uploaded original can be anything.
    std::stable_sort(files.begin(), files.end(), [](const F &a, const F &b) {
        if (a.original != b.original) return b.original;
        return a.height > b.height;
    });
    Json list = Json::array(), out = Json::object();
    for (size_t i = 0; i < files.size() && i < 4; i++) {
        const F &f = files[i];
        std::string path;
        for (char ch : f.name) path += ch == '/' ? std::string("/") : percentEncode(std::string(1, ch));
        Json o = Json::object(), hints = Json::object();
        o.set("name", s("Cinema livre" + (f.height ? " " + std::to_string(f.height) + "p" : "")));
        o.set("description", s(f.format + (f.size > 1e6 ? ", " + std::to_string(int(f.size / 1e6)) + " MB" : "")));
        o.set("url", s("https://archive.org/download/" + item + "/" + path));
        hints.set("filename", s("filme.mp4"));
        o.set("behaviorHints", hints);
        list.push(o);
    }
    out.set("streams", list);
    return out;
}

HttpResponse answer(HttpClient &http, const HttpRequest &req)
{
    HttpResponse out;
    out.contentType = "application/json";
    std::vector<std::string> p;
    std::string path = parseUrl(req.url).path, cur;
    if (path.size() > 5 && path.compare(path.size() - 5, 5, ".json") == 0) path.resize(path.size() - 5);
    for (size_t i = 1; i <= path.size(); i++) {
        if (i == path.size() || path[i] == '/') { p.push_back(percentDecode(cur)); cur.clear(); }
        else cur += path[i];
    }
    p.resize(4);
    auto ask = [&](const std::string &url, Json &j) {
        HttpRequest r = req;
        r.url = url;
        r.headers.clear();
        r.maxBytes = 8 * 1024 * 1024;
        HttpResponse a = http.get(r);
        if (!a.ok()) { out.status = a.status; out.error = a.error.empty() ? "o Internet Archive respondeu " + std::to_string(a.status) : a.error; return false; }
        j = parseJson(a.body);
        return true;
    };
    auto reply = [&](const Json &j) { out.status = 200; out.body = j.dump(); return out; };

    if (p[0] == "manifest") return reply(manifest());
    Json j;
    if (p[0] == "catalog") {
        std::string where;
        if (p[3].compare(0, 7, "search=") == 0) where = "title:(" + words(percentDecode(p[3].substr(7))) + ") AND " + kAll;
        for (const auto &sh : kShelves) if (where.empty() && p[2] == sh.id) where = sh.where;
        if (!ask(searchUrl(where.empty() ? kAll : where, 40), j)) return out;
        return reply(catalog(j));
    }
    std::string id = p[2];
    if (p[0] == "meta") {
        if (id.compare(0, 3, "ia:") != 0 || !ask("https://archive.org/metadata/" + id.substr(3), j)) return out;
        return reply(meta(id, j));
    }
    if (id.compare(0, 3, "ia:") != 0) {   // a film opened from another catalogue: same title and same year here?
        if (!ask("https://v3-cinemeta.strem.io/meta/movie/" + id + ".json", j)) return out;
        std::string name = text(j["meta"]["name"]), year = text(j["meta"]["releaseInfo"]).substr(0, 4);
        id.clear();
        if (!words(name).empty() && year.size() == 4) {
            Json r;
            if (!ask(searchUrl("title:(" + words(name) + ") AND " + kAll, 20), r)) return out;
            for (const auto &d : r["response"]["docs"].items()) {
                std::string t = text(d["title"]);
                if (id.empty() && plain(t, year) == plain(name, year) && (text(d["year"]).substr(0, 4) == year || t.find(year) != std::string::npos))
                    id = "ia:" + text(d["identifier"]);
            }
        }
        if (id.empty()) return reply(streams("", Json::object()));
    }
    if (!ask("https://archive.org/metadata/" + id.substr(3), j)) return out;
    return reply(streams(id.substr(3), j));
}

}  // namespace ml::freecinema
