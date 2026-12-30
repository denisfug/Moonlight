#include "player/player.hpp"

#include <algorithm>
#include <cstring>
#include <vector>

#include "player/mp3_core.h"
#include "music/dsp.hpp"
#include "player/m4a.hpp"

namespace ml {

AudioPlayer::~AudioPlayer() { stop(); }

void AudioPlayer::joinThread()
{
    quit_ = true;
    // A network stream can be blocked in a read (timeout 4 s), so wait a little longer for it.
    int tries = remote_ ? 1000 : 400;
    for (int i = 0; i < tries && threadRunning_.load(); i++) platform_.sleepMs(5);
    quit_ = false;
}

bool AudioPlayer::openStream(const std::string &url, HttpClient *http, std::string *error, bool live, int64_t durationMs)
{
    stop();
    data_.clear();
    Url u = parseUrl(url);
    // Radio streams are audio only (decoded as MP3 frames, nothing else is interpreted), and most
    // stations still serve plain http, so http is accepted here; API calls still require https.
    if (!u.valid) { if (error) *error = "endereço da rádio invalido"; state_ = PlayState::Error; return false; }
    if (!http) { if (error) *error = "rede indisponível nesta plataforma"; state_ = PlayState::Error; return false; }
    if (u.scheme == "https" && !http->supportsHttps()) { if (error) *error = "HTTPS indisponível"; state_ = PlayState::Error; return false; }
    live_ = live;
    remote_ = true;
    streamUrl_ = u.str();
    http_ = http;
    durationMs_.store(live ? 0 : durationMs);
    positionMs_ = 0;
    seekTo_ = -1;
    framesOut_ = 0;
    lastError_.clear();
    state_ = PlayState::Ready;
    return true;
}

bool AudioPlayer::open(const std::string &path, std::string *error)
{
    stop();
    data_.clear();
    live_ = false;
    remote_ = false;
    if (!platform_.fs().readFile(path, data_, kMaxFileBytes) || data_.empty()) {
        if (error) *error = "não foi possível ler o arquivo";
        state_ = PlayState::Error;
        return false;
    }
    durationMs_.store(pc_scan_duration_ms(reinterpret_cast<const uint8_t *>(data_.data()), data_.size()));
    if (durationMs_.load() <= 0) {
        if (error) *error = "arquivo não contem áudio MP3 valido";
        state_ = PlayState::Error;
        data_.clear();
        return false;
    }
    positionMs_ = 0;
    seekTo_ = -1;
    framesOut_ = 0;
    state_ = PlayState::Ready;
    return true;
}

bool AudioPlayer::openExternal(std::unique_ptr<VideoEngine> engine, const std::string &location, int64_t durationMs, std::string *error)
{
    stop();
    data_.clear();
    live_ = false;
    remote_ = false;
    lastError_.clear();
    positionMs_ = 0;
    durationMs_.store(durationMs);
    if (!engine) { if (error) *error = "sem motor de áudio online"; state_ = PlayState::Error; return false; }
    engine->setVolume(volume_.load());
    if (!engine->open(location, error)) { state_ = PlayState::Error; return false; }
    ext_ = std::move(engine);
    state_ = PlayState::Ready;
    return true;
}

bool AudioPlayer::openMemory(std::shared_ptr<ytaudio::File> file, int64_t durationMs)
{
    stop();
    data_.clear();
    live_ = false;
    remote_ = false;
    lastError_.clear();
    positionMs_ = 0;
    seekTo_ = -1;
    framesOut_ = 0;
    durationMs_.store(durationMs);
    file_ = std::move(file);
    state_ = PlayState::Ready;
    return true;
}

void AudioPlayer::emit(AudioOut &out, std::vector<float> &flt, std::vector<int16_t> &buf)
{
    const int block = out.framesPerBlock();
    dsp_.processBuffer(flt.data(), block);
    effects_.processBuffer(flt.data(), block);
    for (size_t i = 0; i < buf.size(); ++i) buf[i] = static_cast<int16_t>(std::clamp(flt[i] * 32767.0f, -32768.0f, 32767.0f));
    out.write(buf.data());
    framesOut_ += static_cast<uint64_t>(block);
}

void AudioPlayer::runMemory(AudioOut &out)
{
    const std::shared_ptr<ytaudio::File> f = file_;
    const size_t block = static_cast<size_t>(out.framesPerBlock());
    M4aIndex index;
    AacDecoder dec;
    std::vector<float> pcm, flt(block * 2);
    std::vector<int16_t> buf(block * 2);
    std::string head, frame;
    size_t next = 0, used = 0, parsed = 0;
    int64_t baseMs = 0, sent = 0;
    int bad = 0;
    float ramp = 0;   // short fade in, so a start or a jump does not click
    bool open = false;
    dsp_.reset();
    auto fail = [&](const std::string &e) { lastError_ = e; state_ = PlayState::Error; };
    // The parser needs the file from the start; it is given again only when enough has arrived.
    auto grow = [&]() -> bool {
        const size_t have = f->size();
        if (have == parsed || (!f->done() && have < parsed + std::max<size_t>(48 * 1024, parsed / 8))) return true;
        parsed = have;
        f->read(0, have, head);
        if (!index.feed(head.data(), head.size())) { fail("o YouTube Music mandou um formato que o PS4 não lê"); return false; }
        if (index.durationMs() > 0) durationMs_.store(index.durationMs());
        if (!open && index.ready()) { open = dec.open(index.config()); if (!open) { fail("não deu para abrir o áudio"); return false; } }
        return true;
    };
    while (!quit_.load()) {
        const PlayState st = state_.load();
        if (st == PlayState::Paused) { std::fill(buf.begin(), buf.end(), int16_t(0)); out.write(buf.data()); ramp = 0; continue; }
        if (st != PlayState::Playing) break;
        if (!grow()) break;
        const double ms = open ? dec.frameMs() : 0;
        const int64_t want = seekTo_.load();
        if (want >= 0 && open && ms > 0) {
            const size_t to = static_cast<size_t>(double(want) / ms);
            if (to < index.frames().size() || f->done()) {
                seekTo_.exchange(-1);
                next = std::min(to, index.frames().size());
                pcm.clear(); used = 0; sent = 0; ramp = 0;
                dec.reset();
                baseMs = want;
            }
        }
        while (open && seekTo_.load() < 0 && pcm.size() - used < block * 2 && next < index.frames().size()) {
            const M4aIndex::Frame fr = index.frames()[next];
            if (!f->read(fr.pos, fr.size, frame)) break;   // listed, not here yet
            next++;
            if (used > 48000) { pcm.erase(pcm.begin(), pcm.begin() + static_cast<long>(used)); used = 0; }
            if (dec.decode(frame.data(), frame.size(), pcm)) bad = 0;
            else if (++bad > 50) { fail("o áudio desta música veio com defeito"); break; }
        }
        if (state_.load() != PlayState::Playing && state_.load() != PlayState::Paused) break;
        const size_t left = pcm.size() - used;
        const bool all = f->done() && open && next >= index.frames().size() && seekTo_.load() < 0;
        if (left < block * 2 && !all) {
            const std::string e = f->error();
            if (!e.empty()) { fail(e); break; }
            if (f->done() && !open) { fail("o YouTube Music mandou um arquivo vazio"); break; }
            waiting_ = true;
            std::fill(buf.begin(), buf.end(), int16_t(0));
            out.write(buf.data());
            continue;
        }
        waiting_ = false;
        const float vol = float(volume_.load()) / 100.0f;
        const size_t n = std::min(left, block * 2);
        for (size_t i = 0; i < flt.size(); i++) {
            if (!(i & 1) && ramp < 1) ramp += 1.0f / 960;
            flt[i] = i < n ? pcm[used + i] * vol * std::min(1.0f, ramp) : 0.0f;
        }
        used += n;
        emit(out, flt, buf);
        sent += static_cast<int64_t>(n / 2);
        if (seekTo_.load() < 0) positionMs_ = baseMs + sent * 1000 / 48000;
        if (all && used >= pcm.size()) {
            const int64_t d = durationMs_.load();
            if (d > 0) positionMs_ = d;
            state_ = PlayState::Ended;
            break;
        }
    }
    waiting_ = false;
}

void AudioPlayer::tick()
{
    if (!ext_) return;
    PlayState s = state_.load();
    if (s != PlayState::Playing && s != PlayState::Paused) return;
    positionMs_ = ext_->positionMs();
    int64_t d = ext_->durationMs();
    if (d > 0) durationMs_.store(d);
    if (!ext_->finished()) return;
    std::string st = ext_->status();
    if (st.compare(0, 4, "erro") == 0) { lastError_ = st; state_ = PlayState::Error; }
    else state_ = PlayState::Ended;
}

void AudioPlayer::play()
{
    PlayState s = state_.load();
    if (ext_) {
        if (s == PlayState::Idle || s == PlayState::Error) return;
        if (s == PlayState::Ended) ext_->seek(0);
        ext_->resume();
        state_ = PlayState::Playing;
        return;
    }
    if (s == PlayState::Idle || s == PlayState::Error) return;
    if (s == PlayState::Ended) { seekTo_ = 0; positionMs_ = 0; }
    state_ = PlayState::Playing;
    if (!threadRunning_.load()) {
        threadRunning_ = true;
        if (!platform_.startThread(&AudioPlayer::threadMain, this, "ml_audio")) {
            threadRunning_ = false;
            state_ = PlayState::Error;
        }
    }
}

void AudioPlayer::pause()
{
    if (state_.load() == PlayState::Playing) { state_ = PlayState::Paused; if (ext_) ext_->pause(); }
}

void AudioPlayer::stop()
{
    if (ext_) { ext_->stop(); ext_.reset(); }
    joinThread();
    file_.reset();
    waiting_ = false;
    if (state_.load() != PlayState::Idle && state_.load() != PlayState::Error) state_ = PlayState::Ready;
    // Do NOT reset positionMs_ here: the UI reads it on the next frame before open() sets the new
    // value, and seeing 0 makes the progress bar flash to the start between tracks.
    // positionMs_ is reset by open() and openStream() when a new track is loaded.
    seekTo_ = -1;
}

void AudioPlayer::seek(int64_t ms)
{
    if (ext_) { ext_->seek(ms < 0 ? 0 : ms); positionMs_ = ms < 0 ? 0 : ms; return; }
    if (remote_) return;   // streams play from the start (no seeking yet)
    if (ms < 0) ms = 0;
    { int64_t dur = durationMs_.load(); if (dur > 0 && ms > dur) ms = dur; }
    seekTo_ = ms;
    positionMs_ = ms;
}

void AudioPlayer::setVolume(int p) 
{
    volume_ = p < 0 ? 0 : (p > 100 ? 100 : p);
    if (ext_) ext_->setVolume(volume_.load());
}

void AudioPlayer::threadMain(void *self) { static_cast<AudioPlayer *>(self)->run(); }

namespace {
struct MemReader {
    const std::string *data;
    size_t pos;
};
long streamRead(void *ctx, void *buf, size_t len)
{
    long n = static_cast<HttpStream *>(ctx)->read(buf, len);
    return n < 0 ? -1 : n;
}
long memRead(void *ctx, void *buf, size_t len)
{
    auto *r = static_cast<MemReader *>(ctx);
    size_t n = r->data->size() - r->pos;
    if (n > len) n = len;
    std::memcpy(buf, r->data->data() + r->pos, n);
    r->pos += n;
    return static_cast<long>(n);
}
}  // namespace

void AudioPlayer::run()
{
    std::unique_ptr<AudioOut> out = platform_.makeAudioOut();
    pc_player *dec = pc_create();
    if (!out || !out->open() || !dec) {
        state_ = PlayState::Error;
        if (dec) pc_destroy(dec);
        threadRunning_ = false;
        return;
    }
    if (file_) {
        runMemory(*out);
        out->close();
        pc_destroy(dec);
        threadRunning_ = false;
        return;
    }
    std::unique_ptr<HttpStream> stream;
    if (remote_) {
        HttpRequest req;
        req.url = streamUrl_;
        req.timeoutMs = 4000;   // per read: a station that stalls this long counts as dropped
        std::string err;
        stream = http_->openStream(req, &err);
        if (!stream) {
            lastError_ = (live_ ? "não conectou na rádio: " : "não conectou no servidor: ") + err;
            state_ = PlayState::Error;
            out->close();
            pc_destroy(dec);
            threadRunning_ = false;
            return;
        }
        // Refuse formats minimp3 cannot decode — better than silent noise.
        // Content-Type is available after the headers are received (openStream returns after headers).
        // "audio/mpeg", "audio/mp3", "audio/x-mpeg" are acceptable; anything else is rejected.
        // A missing Content-Type is accepted: the server may omit it (some radio stations do).
        {
            std::string ct = stream->contentType();
            // Strip parameters: "audio/mpeg; codecs=mp3" -> "audio/mpeg"
            auto semi = ct.find(';');
            if (semi != std::string::npos) ct = ct.substr(0, semi);
            // Lowercase comparison
            for (char &ch : ct) if (ch >= 'A' && ch <= 'Z') ch = char(ch - 'A' + 'a');
            // Trim trailing spaces
            while (!ct.empty() && ct.back() == ' ') ct.pop_back();
            bool knownBad = ct == "audio/ogg" || ct == "application/ogg" ||
                            ct == "audio/flac" || ct == "audio/x-flac" ||
                            ct == "audio/aac" || ct == "audio/x-aac" ||
                            ct == "audio/opus" || ct == "video/mp4" || ct == "video/webm";
            if (knownBad) {
                lastError_ = "formato não suportado: " + stream->contentType();
                state_ = PlayState::Error;
                out->close();
                pc_destroy(dec);
                threadRunning_ = false;
                return;
            }
        }
        pc_start(dec, streamRead, stream.get());
    }
    const int block = out->framesPerBlock();
    std::vector<int16_t> buf(static_cast<size_t>(block) * 2);
    std::vector<float>   flt(static_cast<size_t>(block) * 2);  // float buffer for DSP
    dsp_.reset();
    MemReader rd{&data_, 0};
    uint64_t framesAtBase = 0;   // output frames since the last (re)start
    int64_t baseMs = 0;
    bool started = remote_;   // streams start where the server begins sending, never seek

    while (!quit_.load()) {
        int64_t want = seekTo_.exchange(-1);
        if (want >= 0 || !started) {
            if (want < 0) want = positionMs_.load();
            // Constant-bitrate approximation: byte offset proportional to time; minimp3 resyncs on
            // the next frame header. Good for CBR files, approximate for VBR.
            size_t audioStart = 0;
            const auto *b = reinterpret_cast<const unsigned char *>(data_.data());
            if (data_.size() > 10 && b[0] == 'I' && b[1] == 'D' && b[2] == '3')
                audioStart = 10 + ((b[6] & 0x7F) << 21 | (b[7] & 0x7F) << 14 | (b[8] & 0x7F) << 7 | (b[9] & 0x7F));
            if (audioStart > data_.size()) audioStart = 0;
            int64_t dur0 = durationMs_.load();
            double ratio = dur0 > 0 ? double(want) / double(dur0) : 0;
            rd.pos = want <= 0 ? 0 : audioStart + static_cast<size_t>(ratio * double(data_.size() - audioStart));
            if (rd.pos > data_.size()) rd.pos = data_.size();
            pc_start(dec, memRead, &rd);
            baseMs = want;
            framesAtBase = 0;
            started = true;
        }
        if (state_.load() != PlayState::Playing) {
            if (state_.load() == PlayState::Paused) {
                std::memset(buf.data(), 0, buf.size() * sizeof(int16_t));
                out->write(buf.data());   // keep the port fed with silence while paused
                continue;
            }
            break;
        }
        pc_set_gain(dec, volume_.load() * 256 / 100);
        size_t got = pc_render(dec, buf.data(), static_cast<size_t>(block));
        for (size_t i = 0; i < buf.size(); ++i) flt[i] = static_cast<float>(buf[i]) / 32767.0f;
        emit(*out, flt, buf);
        framesAtBase += got;
        positionMs_ = baseMs + static_cast<int64_t>(framesAtBase * 1000 / 48000);
        if (got < static_cast<size_t>(block)) {   // end of stream
            if (live_) {
                lastError_ = pc_had_error(dec) ? "a rádio enviou dados que não são MP3" : "a transmissão da rádio caiu";
                state_ = PlayState::Error;
                break;
            }
            // Use the real decoded length, not the metadata durationMs_. When durationMs_ was
            // capped to a preview length (Deezer 30 s), the stream ends at the right time but
            // durationMs_ might still differ slightly from the actual PCM length.
            int64_t realEnd = baseMs + static_cast<int64_t>(framesAtBase * 1000 / 48000);
            { int64_t dur = durationMs_.load(); positionMs_ = dur > 0 ? dur : realEnd; }
            state_ = PlayState::Ended;
            break;
        }
    }
    out->close();
    pc_destroy(dec);
    threadRunning_ = false;
}

const char *VideoPlayer::unavailableReason()
{
    return "Este aparelho não tem player de vídeo (no PC de testes não existe; no PS4 o player do sistema "
           "não carregou). Veja docs/MEDIA_ENGINE.md.";
}

bool VideoPlayer::open(const std::string &, std::string *error)
{
    if (error) *error = unavailableReason();
    return false;
}

}  // namespace ml
