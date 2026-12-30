#include "music/ytaudio.hpp"

#include <cstring>

#include "app/multi_fetch.hpp"
#include "music/ytcatalog.hpp"

namespace ml::ytaudio {

namespace {
constexpr size_t kMaxBytes = 48u << 20;

std::string token(Platform &p, int n, uint32_t salt)
{
    static const char abc[] = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_";
    uint32_t s = uint32_t(p.nowMs()) * 2654435761u ^ salt;
    std::string t;
    for (int i = 0; i < n; i++) { s ^= s << 13; s ^= s >> 17; s ^= s << 5; if (!s) s = 88172645u + salt; t += abc[(s >> 7) & 63]; }
    return t;
}
}  // namespace

const char *userAgent() { return "com.google.visionos.youtube/1.04(RealityDevice17,1; U; CPU visionOS 26_6_0 like Mac OS X; BR)"; }

bool File::read(size_t pos, size_t len, std::string &out)
{
    lock();
    const bool ok = pos + len <= data_.size();
    if (ok) out.assign(data_, pos, len);
    unlock();
    return ok;
}
std::string File::error() { lock(); std::string e = error_; unlock(); return e; }
void File::append(const char *p, size_t n) { lock(); data_.append(p, n); have_.store(data_.size(), std::memory_order_release); unlock(); }
void File::fail(const std::string &e) { lock(); error_ = e; unlock(); done_ = true; }

std::string clientContext(const std::string &visitor)
{
    return std::string("\"context\":{\"client\":{\"clientName\":\"VISIONOS\",\"clientVersion\":\"1.04\",\"clientScreen\":\"WATCH\",\"platform\":\"MOBILE\",") +
           (visitor.empty() ? "" : "\"visitorData\":\"" + jsonEscape(visitor) + "\",") +
           "\"deviceMake\":\"Apple\",\"deviceModel\":\"RealityDevice17,1\",\"osName\":\"visionOS\",\"osVersion\":\"26.6.0.23O770\","
           "\"hl\":\"pt-BR\",\"gl\":\"BR\",\"utcOffsetMinutes\":0},"
           "\"request\":{\"internalExperimentFlags\":[],\"useSsl\":true},\"user\":{\"lockedSafetyMode\":false}}";
}

std::string playerBody(const std::string &videoId, const std::string &cpn, const std::string &visitor)
{
    return "{" + clientContext(visitor) + ",\"videoId\":\"" + jsonEscape(videoId) + "\",\"cpn\":\"" + cpn + "\",\"contentCheckOk\":true,\"racyCheckOk\":true}";
}

Link parsePlayer(const Json &j, const std::string &videoId)
{
    Link l;
    const std::string &st = j["playabilityStatus"]["status"].asString();
    if (st == "LOGIN_REQUIRED") { l.error = "o YouTube bloqueou esta internet por um tempo. Tente mais tarde ou use a internet do celular"; return l; }
    if (st != "OK") { const std::string &why = j["playabilityStatus"]["reason"].asString(); l.error = why.empty() ? "o YouTube Music não liberou esta música" : why; return l; }
    if (j["videoDetails"]["videoId"].asString() != videoId) { l.error = "o YouTube respondeu outra música"; return l; }
    const Json &f = j["streamingData"]["adaptiveFormats"];
    int64_t best = -1;
    for (size_t i = 0; i < f.size(); i++) {
        const std::string &mime = f[i]["mimeType"].asString();
        if (mime.compare(0, 9, "audio/mp4") != 0 || mime.find("mp4a.40") == std::string::npos || !f[i]["url"].isString()) continue;
        if (f[i].has("audioTrack") && !f[i]["audioTrack"]["audioIsDefault"].asBool(true)) continue;   // dubbed versions
        const int64_t rate = f[i]["bitrate"].asInt(0);
        if (rate <= best) continue;
        best = rate;
        l.url = f[i]["url"].asString();
        const std::string &n = f[i]["contentLength"].asString();
        l.bytes = 0;
        for (char ch : n) if (ch >= '0' && ch <= '9') l.bytes = l.bytes * 10 + (ch - '0');
    }
    if (l.url.empty()) l.error = "o YouTube Music não entregou o áudio desta faixa";
    return l;
}

// One song, on its own thread.
struct Work {
    Platform &p;
    std::shared_ptr<File> f;
    std::shared_ptr<Loader::Session> s;
    std::string www, api, music;
    std::string id{};   // the real one, when f->id is only a name

    std::string visitor(bool fresh)
    {
        while (s->lock.test_and_set(std::memory_order_acquire)) p.sleepMs(5);
        std::string v = !fresh && p.nowMs() - s->at < 3600u * 1000 ? s->visitor : std::string();
        s->lock.clear(std::memory_order_release);
        if (!v.empty()) return v;
        Json j = post(www + "/youtubei/v1/visitor_id?prettyPrint=false", "{" + clientContext("") + "}", nullptr);
        v = j["responseContext"]["visitorData"].asString();
        while (s->lock.test_and_set(std::memory_order_acquire)) p.sleepMs(5);
        s->visitor = v;
        s->at = p.nowMs();
        s->lock.clear(std::memory_order_release);
        return v;
    }

    Json post(const std::string &url, const std::string &body, std::string *err)
    {
        HttpRequest q;
        q.url = url;
        q.timeoutMs = 15000;
        q.headers = {{"User-Agent", userAgent()}, {"X-Goog-Api-Format-Version", "2"}};
        HttpResponse r = p.http()->post(q, body);
        if (!r.ok()) { if (err) *err = r.error.empty() ? "o YouTube respondeu HTTP " + std::to_string(r.status) : r.error; return Json(); }
        return parseJson(r.body);
    }

    Link link(bool fresh, std::string *cpn)
    {
        *cpn = token(p, 16, 0x51u + uint32_t(f->id.size()) + uint32_t(static_cast<unsigned char>(f->id[0])));
        std::string net;
        Json j = post(api + "/youtubei/v1/player?prettyPrint=false&t=" + token(p, 12, 0x9Du) + "&id=" + percentEncode(id), playerBody(id, *cpn, visitor(fresh)), &net);
        if (!net.empty()) { Link l; l.error = net; return l; }
        return parsePlayer(j, id);
    }

    void run()
    {
        if (!p.http()) { f->fail("sem internet neste aparelho"); return; }
        id = f->id;
        if (id[0] == '?') {
            std::string e;
            auto v = ytcatalog::parseSongs(post(music + "/youtubei/v1/search?prettyPrint=false", ytcatalog::searchBody(f->id.substr(1), false), &e));
            if (v.empty()) { f->fail(e.empty() ? "não achei esta música no YouTube Music" : e); return; }
            id = v[0].url.substr(8);
        }
        Link l;
        std::string cpn;
        int64_t total = 0;
        // The link may be refused half-way: a new session continues from the same byte.
        for (int attempt = 0; attempt < 5 && !f->cancel_.load(); attempt++) {
            if (attempt) p.sleepMs(300u * unsigned(attempt));
            l = link(attempt > 0, &cpn);
            if (!l.error.empty()) continue;
            if (!total) total = l.bytes;
            if (total > int64_t(kMaxBytes)) { f->fail("música longa demais para a memória do PS4"); return; }
            for (int drops = 0; drops < 6 && !f->cancel_.load(); drops++) {
                const size_t from = f->size();
                HttpRequest q;
                q.url = l.url + "&cpn=" + cpn;
                q.timeoutMs = 15000;
                q.headers = {{"User-Agent", userAgent()}, {"Range", "bytes=" + std::to_string(from) + "-" + (total > 0 ? std::to_string(total - 1) : std::string())}, {"Content-Type", "application/x-www-form-urlencoded"}};
                std::string e;
                std::unique_ptr<HttpStream> st = p.http()->openStreamPost(q, std::string("x\0", 2), &e);
                if (!st) { l.error = e; if (e.find("HTTP 4") != std::string::npos) break; continue; }
                if (from > 0 && st->status() != 206) { l.error = "o servidor recomeçou a música"; break; }
                char buf[32768];
                size_t got = 0;
                for (;;) {
                    if (f->cancel_.load()) return;
                    long n = st->read(buf, sizeof buf);
                    if (n <= 0) break;
                    if (f->size() + size_t(n) > kMaxBytes) { f->fail("música longa demais para a memória do PS4"); return; }
                    f->append(buf, size_t(n));
                    got += size_t(n);
                }
                if (total > 0 ? int64_t(f->size()) >= total : got > 0) { f->done_ = true; return; }
                l.error = "a internet caiu no meio da música";
                if (got == 0) break;
            }
        }
        f->fail(l.error.empty() ? "não deu para baixar a música" : l.error);
    }
};

std::shared_ptr<File> Loader::get(const std::string &id)
{
    for (auto &f : files_) if (f && f->id == id && f->error().empty()) return f;
    auto f = std::make_shared<File>(id);
    int slot = 0;
    for (int i = 0; i < 3; i++) if (!files_[i] || !files_[i]->error().empty()) { slot = i; break; }
    if (files_[slot]) files_[slot]->cancel();
    files_[slot] = f;
    auto w = std::make_shared<Work>(Work{platform_, f, session_, wwwBase, apiBase, musicBase});
    if (!MultiFetch::runDetached(platform_, [w] { w->run(); })) f->fail("o sistema não iniciou o download");
    return f;
}

void Loader::keepOnly(const std::string &a, const std::string &b)
{
    for (auto &f : files_) if (f && f->id != a && f->id != b) { f->cancel(); f.reset(); }
}

}  // namespace ml::ytaudio
