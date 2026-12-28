// Cinema livre: the Internet Archive answered as an addon (src/addons/free_cinema).
#include "addons/free_cinema.hpp"
#include "addons/protocol.hpp"
#include "test.hpp"

using namespace ml;

namespace {
struct FakeArchive : HttpClient {
    std::vector<std::string> asked;
    HttpResponse get(const HttpRequest &r) override
    {
        asked.push_back(r.url);
        HttpResponse o;
        o.status = 200;
        if (r.url.find("cinemeta") != std::string::npos) o.body = R"J({"meta":{"name":"Night of the Living Dead","releaseInfo":"1968"}})J";
        else if (r.url.find("advancedsearch") != std::string::npos)
            o.body = R"J({"response":{"docs":[{"identifier":"outro","title":"Night of the Living Dead","year":"1990"},{"identifier":"night_ld","title":"The Night of the Living Dead (1968)","year":1968}]}})J";
        else o.body = R"J({"metadata":{"title":"Night","description":"<p>Um &amp; dois</p>","year":"1968"},"files":[
            {"name":"a b.mp4","format":"h.264","height":"480","size":"300000000","source":"derivative"},
            {"name":"orig.mp4","format":"MPEG4","height":"720","size":"900000000","source":"original"},
            {"name":"grande.mp4","format":"h.264","height":"2160","source":"derivative"},{"name":"x.ogv","format":"Ogg"}]})J";
        return o;
    }
    bool supportsHttps() const override { return true; }
    std::string name() const override { return "fake"; }
};
Json ask(FakeArchive &a, const std::string &path)
{
    HttpRequest r;
    r.url = std::string("https://") + freecinema::kHost + path;
    HttpResponse o = freecinema::answer(a, r);
    CHECK(o.ok());
    return parseJson(o.body);
}
}  // namespace

TEST(free_cinema_as_addon)
{
    FakeArchive a;
    addon::Manifest m;
    CHECK(addon::parseManifest(ask(a, "/manifest.json"), m).ok());
    CHECK_EQ(m.catalogs.size(), size_t(7));
    CHECK(m.supports("stream", "movie", "tt0063350"));
    CHECK(!m.supports("meta", "movie", "tt0063350"));
    CHECK(m.supports("meta", "movie", "ia:night_ld"));
    std::vector<addon::MetaPreview> list;
    CHECK(addon::parseCatalog(ask(a, "/catalog/movie/noir.json"), list).ok());
    CHECK_EQ(list.size(), size_t(2));
    CHECK_EQ(list[1].id, std::string("ia:night_ld"));
    CHECK_EQ(list[1].releaseInfo, std::string("1968"));
    CHECK(a.asked.back().find("Film_Noir") != std::string::npos);
    addon::MetaDetail d;
    CHECK(addon::parseMeta(ask(a, "/meta/movie/ia%3Anight_ld.json"), d).ok());
    CHECK(d.description.find("Um & dois") != std::string::npos);
    std::vector<addon::Stream> st;
    CHECK(addon::parseStreams(ask(a, "/stream/movie/tt0063350.json"), st).ok());   // same film, same year
    CHECK_EQ(st.size(), size_t(2));   // 4K and Ogg are out
    if (st.size() == 2) {
        CHECK_EQ(st[0].url, std::string("https://archive.org/download/night_ld/a%20b.mp4"));
        CHECK_EQ(st[0].filename, std::string("filme.mp4"));
    }
}
