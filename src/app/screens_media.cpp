// The page of a title (info, favorites, seasons/episodes) and the choice of link to play.
// The lists that lead here are in screens_browse.cpp.
#include <algorithm>
#include <cctype>
#include <cmath>

#include "app/app.hpp"
#include "app/multi_fetch.hpp"
#include "player/sniff.hpp"
#include "app/demo_data.hpp"
#include "ui/theme.hpp"

namespace ml {

using namespace ui;

namespace {

std::string lower(std::string s)
{
    for (auto &ch : s) ch = char(std::tolower(static_cast<unsigned char>(ch)));
    return s;
}

// ---------------------------------------------------------------- playback options
// Asks every source for links at the same time, in the background, and lists them as they arrive.
// Each source's line says whether it answered, how many links it gave and how long it took.
// Links the PS4 cannot play (P2P, MKV/AVI...) are hidden behind a count (square shows them), so the
// list only offers what has a chance; external links and YouTube are shown as a QR code for the phone.
// When nothing playable comes back, the title goes to the problem log with the reason.
class StreamPickerScreen : public Screen {
public:
    StreamPickerScreen(App &a, std::string type, std::string videoId, std::string title, std::string poster, LibraryItem item)
        : Screen(a), type_(std::move(type)), videoId_(std::move(videoId)), title_(std::move(title)), poster_(std::move(poster)), item_(std::move(item)) {}
    std::string title() const override { return "Opções de reprodução"; }

    void onEnter() override
    {
        if (started_) return;
        started_ = true;
        startedMs_ = app.now();
        std::vector<MultiFetch::Item> items;
        for (const auto &r : app.sources.resourceRequests("stream", type_, videoId_)) {
            items.push_back({r.source, r.url, r.policy, kTimeoutMs});
            Src src;
            src.label = r.source;
            srcs_.push_back(src);
        }
        if (!items.empty()) fetch_ = MultiFetch::start(app.platform, std::move(items));
    }

    void update(float) override
    {
        if (!fetch_) return;
        bool changed = false;
        for (size_t i = 0; i < srcs_.size(); i++) {
            Src &src = srcs_[i];
            if (src.state != MultiFetch::State::Pending) continue;
            Json j;
            std::string e;
            int secs = 0;
            MultiFetch::State st = fetch_->poll(i, &j, &e, &secs);
            if (st == MultiFetch::State::Pending) continue;
            src.seconds = secs;
            src.state = st;
            if (st == MultiFetch::State::Done) {
                std::vector<addon::Stream> part;
                addon::ParseResult r = addon::parseStreams(j, part);
                if (!r.ok()) { src.state = MultiFetch::State::Failed; src.error = r.error; }
                src.count = int(part.size());
                for (auto &p : part) {
                    Entry en;
                    en.id = nextId_++;
                    en.source = src.label;
                    classify(p, en);
                    if (p.name.empty()) p.name = src.label;
                    en.s = std::move(p);
                    entries_.push_back(std::move(en));
                }
            } else {
                src.error = e;
            }
            changed = true;
        }
        if (changed) {
            // what the PS4 can most likely play first (MP4); source order otherwise
            std::stable_sort(entries_.begin(), entries_.end(), [](const Entry &a, const Entry &b) { return a.rank < b.rank; });
            rebuildView();
            app.dirty();
        }
        bool pending = false;
        for (const auto &src : srcs_) pending = pending || src.state == MultiFetch::State::Pending;
        if (!pending) {
            fetch_.reset();
            if (playable() == 0 && !noted_) noteNothingPlayable();
        }
    }
    bool busy() const override { return fetch_ != nullptr; }   // elapsed seconds + polling

    bool handle(uint32_t p) override
    {
        int n = int(view_.size());
        if (p & BtnUp) { if (sel_ > 0) { sel_--; userMoved_ = true; } return true; }
        if (p & BtnDown) { if (sel_ + 1 < n) { sel_++; userMoved_ = true; } return true; }
        if (p & BtnSquare) {
            if (hiddenCount() > 0 || showHidden_) { showHidden_ = !showHidden_; rebuildView(); }
            return true;
        }
        if ((p & BtnCross) && sel_ < n) { play(entries_[size_t(view_[size_t(sel_)])]); return true; }
        return false;
    }

    void draw(Canvas &c, Rect area) override
    {
        std::string sub = title_;
        if (!view_.empty()) sub += "   -   " + std::to_string(view_.size()) + (view_.size() == 1 ? " opção" : " opções");
        drawSectionHeader(app, c, area, "Opções de reprodução", app.fonts.regular->ellipsize(24, sub, area.w - 2 * theme::Margin));
        int x = area.x + theme::Margin, w = area.w - 2 * theme::Margin;
        int y = 176;
        int waited = int((app.now() - startedMs_) / 1000);
        if (srcs_.empty()) {
            app.fonts.regular->draw(c, x, y, 24, "Nenhuma fonte ativa oferece links para este título. Veja suas fontes em Fontes.", theme::TextSub());
            return;
        }
        for (const auto &src : srcs_) {   // one status line per source
            std::string t = src.label + ": ";
            Color col = theme::TextSub();
            if (src.state == MultiFetch::State::Pending) {
                t += "procurando... " + std::to_string(waited) + " s (espera até " + std::to_string(kTimeoutMs / 1000) + " s)";
            } else if (src.state == MultiFetch::State::Failed) {
                t += src.error + " (" + std::to_string(src.seconds) + " s)";
                col = theme::now.Warn;
            } else if (src.count == 0) {
                t += "respondeu sem nenhum link para este título (" + std::to_string(src.seconds) + " s)";
            } else {
                t += std::to_string(src.count) + (src.count == 1 ? " link (" : " links (") + std::to_string(src.seconds) + " s)";
                col = theme::now.Good;
            }
            app.fonts.regular->draw(c, x, y, 22, app.fonts.regular->ellipsize(22, t, w), col);
            y += 32;
        }
        int hidden = hiddenCount();
        if (hidden > 0 || showHidden_) {
            std::string t = showHidden_ ? "Mostrando também os links que " + where() + " não abre (" + hiddenSummary() + ")."
                                        : std::to_string(hidden) + (hidden == 1 ? " link escondido" : " links escondidos") +
                                              " que " + where() + " não abre (" + hiddenSummary() + ").";
            app.fonts.regular->draw(c, x, y, 22, app.fonts.regular->ellipsize(22, t, w), theme::TextMute());
            y += 32;
        }
        y += 12;
        if (view_.empty()) {
            if (!fetch_)
                app.fonts.regular->draw(c, x, y + 10, 26,
                                        entries_.empty() ? "Nenhuma opção de reprodução para este título."
                                                         : "Nenhum link que abra aqui para este título. Ficou anotado em Ajustes.",
                                        theme::TextSub());
            return;
        }
        const int rowH = 88;
        int visible = std::max(1, (area.bottom() - y) / rowH);
        if (sel_ >= int(view_.size())) sel_ = int(view_.size()) - 1;
        if (sel_ < first_) first_ = sel_;
        if (sel_ >= first_ + visible) first_ = sel_ - visible + 1;
        c.pushClip({area.x, y, area.w, area.bottom() - y});
        for (int i = first_; i < int(view_.size()) && i < first_ + visible + 1; i++) {
            const Entry &en = entries_[size_t(view_[size_t(i)])];
            Rect r{x, y + (i - first_) * rowH, w, rowH - 8};
            bool f = i == sel_ && !app.sidebarFocused();
            app.hit(c, r, [this, i] { sel_ = i; userMoved_ = true; });
            c.fillRoundRect(r.x, r.y, r.w, r.h, 16, f ? theme::BgHover() : theme::BgSurface());
            if (f) c.strokeRoundRect(r.x, r.y, r.w, r.h, 16, 4, theme::now.Amber);
            const int rightW = 360;
            app.fonts.bold->draw(c, r.x + 24, r.y + 10, 24, app.fonts.bold->ellipsize(24, oneLine(en.s.name), r.w - rightW - 48), theme::Text());
            app.fonts.regular->draw(c, r.x + 24, r.y + 44, 19,
                                    app.fonts.regular->ellipsize(19, oneLine(en.s.description.empty() ? "-" : en.s.description), r.w - rightW - 48),
                                    theme::TextMute());
            Color bc = en.rank == 0 ? theme::now.Good : en.rank >= 3 ? theme::now.Warn : theme::TextSub();
            int bw = app.fonts.bold->measure(19, en.badge);
            app.fonts.bold->draw(c, r.right() - 24 - bw, r.y + 12, 19, en.badge, bc);
            std::string from = app.fonts.regular->ellipsize(18, en.source, rightW - 30);
            app.fonts.regular->draw(c, r.right() - 24 - app.fonts.regular->measure(18, from), r.y + 46, 18, from, theme::TextMute());
        }
        c.popClip();
    }

    Hints hints() const override
    {
        Hints h{{BtnCross, "Assistir"}};
        if (hiddenCount() > 0 || showHidden_) h.push_back({BtnSquare, showHidden_ ? "Esconder os que não abrem" : "Mostrar escondidos"});
        h.push_back({BtnCircle, "Voltar"});
        return h;
    }

    std::string describe() const override
    {
        int pending = 0, failed = 0;
        for (const auto &src : srcs_) {
            pending += src.state == MultiFetch::State::Pending;
            failed += src.state == MultiFetch::State::Failed;
        }
        std::string d = "links=" + std::to_string(view_.size()) + " escondidos=" + std::to_string(hiddenCount()) + " pendentes=" +
                        std::to_string(pending) + " falhas=" + std::to_string(failed);
        if (sel_ < int(view_.size())) {
            const Entry &en = entries_[size_t(view_[size_t(sel_)])];
            d += " sel=" + oneLine(en.s.name) + " fmt=" + en.fmt;
        }
        return d;
    }

private:
    static constexpr int kTimeoutMs = 40000;   // sources that look links up on demand often need more than 15 s
    struct Src {
        std::string label, error;
        MultiFetch::State state = MultiFetch::State::Pending;
        int seconds = 0, count = 0;
    };
    // rank: 0 MP4, 1 direct link of unknown format (or HLS/TS), 2 opens in the web browser,
    //       3 a format the PS4 player does not open (MKV/AVI), 4 not supported at all (P2P...)
    struct Entry {
        addon::Stream s;
        std::string source, fmt, badge, why;   // why: short word for the hidden summary ("P2P", "MKV")
        int id = 0, rank = 1;
        bool hidden() const { return rank >= 3; }
    };
    std::string type_, videoId_, title_, poster_;
    LibraryItem item_;   // what goes to "Continuar" when the player closes
    std::shared_ptr<MultiFetch> fetch_;
    std::vector<Src> srcs_;
    std::vector<Entry> entries_;
    std::vector<int> view_;   // indexes into entries_ that are listed
    bool started_ = false, userMoved_ = false, showHidden_ = false, noted_ = false;
    int sel_ = 0, first_ = 0, nextId_ = 1;
    uint64_t startedMs_ = 0;

    static std::string oneLine(const std::string &t)
    {
        std::string o;
        for (char ch : t) {
            if (ch == '\r') continue;
            if (ch == '\n') { if (!o.empty() && o.back() != ' ') o += "  -  "; continue; }
            o += ch;
        }
        return o;
    }

    std::string where() const { return app.desktop() ? "o PC" : "o PS4"; }

    void classify(const addon::Stream &p, Entry &en)
    {
        if (app.desktop() && p.kind == addon::StreamKind::Url) {   // libmpv opens every container
            en.fmt = guessContainer(p.filename, p.url, p.description + "\n" + p.name);
            en.rank = 0;
            en.badge = en.fmt == "?" || en.fmt.empty() ? "Assistir" : en.fmt;
            for (auto &ch : en.badge) if (en.badge != "Assistir" && ch >= 'a' && ch <= 'z') ch = char(ch - 32);
            return;
        }
        switch (p.kind) {
        case addon::StreamKind::Url:
            en.fmt = guessContainer(p.filename, p.url, p.description + "\n" + p.name);
            if (en.fmt == "mp4") { en.rank = 0; en.badge = "MP4"; }
            else if (en.fmt == "mkv") { en.rank = 3; en.badge = "MKV: o PS4 não abre"; en.why = "MKV"; }
            else if (en.fmt == "avi") { en.rank = 3; en.badge = "AVI: o PS4 não abre"; en.why = "AVI"; }
            else if (en.fmt == "hls") { en.rank = 1; en.badge = "HLS (pode não abrir)"; }
            else if (en.fmt == "ts") { en.rank = 1; en.badge = "TS (pode não abrir)"; }
            else { en.rank = 1; en.badge = "formato: só abrindo"; }
            break;
        case addon::StreamKind::External:
            en.rank = 2;
            en.badge = app.desktop() ? "abre no navegador" : "site externo: abre no celular";
            break;
        case addon::StreamKind::YouTube:
            en.rank = 2;
            en.badge = app.desktop() ? "YouTube: abre no navegador" : "YouTube: abre no celular";
            break;
        case addon::StreamKind::Torrent:
            en.rank = 4;
            en.badge = "P2P: não suportado";
            en.why = "P2P";
            break;
        default:
            en.rank = 4;
            en.badge = "não suportado";
            en.why = "tipo desconhecido";
            break;
        }
    }

    int hiddenCount() const
    {
        int n = 0;
        for (const auto &e : entries_) n += e.hidden();
        return n;
    }
    int playable() const { return int(entries_.size()) - hiddenCount(); }

    // "3 P2P, 2 MKV"
    std::string hiddenSummary() const
    {
        std::vector<std::pair<std::string, int>> counts;
        for (const auto &e : entries_) {
            if (!e.hidden()) continue;
            auto it = std::find_if(counts.begin(), counts.end(), [&](const std::pair<std::string, int> &c) { return c.first == e.why; });
            if (it == counts.end()) counts.push_back({e.why, 1});
            else it->second++;
        }
        std::string out;
        for (const auto &c : counts) out += (out.empty() ? "" : ", ") + std::to_string(c.second) + " " + c.first;
        return out;
    }

    void rebuildView()
    {
        int keep = sel_ < int(view_.size()) ? entries_[size_t(view_[size_t(sel_)])].id : -1;
        view_.clear();
        for (size_t i = 0; i < entries_.size(); i++)
            if (showHidden_ || !entries_[i].hidden()) view_.push_back(int(i));
        if (userMoved_) {
            for (size_t i = 0; i < view_.size(); i++)
                if (entries_[size_t(view_[i])].id == keep) sel_ = int(i);
        } else {
            sel_ = 0;
        }
        if (sel_ >= int(view_.size())) sel_ = view_.empty() ? 0 : int(view_.size()) - 1;
        first_ = std::min(first_, sel_);
    }

    // Every source answered and there is nothing the PS4 can open: record it (name, poster, why).
    void noteNothingPlayable()
    {
        noted_ = true;
        Problem p;
        p.title = title_;
        p.poster = poster_;
        std::string failed;
        for (const auto &src : srcs_) {
            p.details += src.label + ": ";
            if (src.state == MultiFetch::State::Failed) {
                p.details += src.error + " (" + std::to_string(src.seconds) + " s)\n";
                failed += (failed.empty() ? "" : ", ") + src.label;
            } else {
                p.details += std::to_string(src.count) + " links (" + std::to_string(src.seconds) + " s)\n";
            }
        }
        for (const auto &e : entries_) p.details += "  [" + e.badge + "] " + oneLine(e.s.name) + " (" + e.source + ")\n";
        if (!entries_.empty()) p.reason = "nenhum link que o PS4 abra: " + hiddenSummary();
        else if (!failed.empty()) p.reason = "nenhuma fonte respondeu com links (falharam: " + failed + ")";
        else p.reason = "as fontes não tem link para este título";
        p.source = std::to_string(srcs_.size()) + (srcs_.size() == 1 ? " fonte consultada" : " fontes consultadas");
        app.reportProblem(p);
    }

    void play(const Entry &en)
    {
        const addon::Stream &st = en.s;
        if (st.kind == addon::StreamKind::External || st.kind == addon::StreamKind::YouTube) {
            // Opening the PS4 web browser from an app has no verified interface (OpenOrbis declares
            // sceSystemServiceLaunchWebBrowser without parameters), so the link goes to the phone as a QR code.
            std::string url = st.kind == addon::StreamKind::YouTube ? "https://www.youtube.com/watch?v=" + st.ytId : st.url;
            if (app.platform.openUrl(url)) { app.toast("Abrindo no navegador..."); return; }
            app.push(makeLinkQr(app, title_, oneLine(st.name) + " (" + en.source + ")", url));
            return;
        }
        if (!st.playableHere()) {
            app.modal("Não suportado",
                      st.kind == addon::StreamKind::Torrent
                          ? "Este link e P2P (torrent). O Moonlight HB não tem motor P2P. Escolha um link direto."
                          : "Esse tipo de link não abre dentro do Moonlight HB. Escolha um link direto.");
            return;
        }
        PlayContext ctx;
        ctx.title = title_ + "  -  " + oneLine(st.name);
        ctx.poster = poster_;
        ctx.item = item_;
        ctx.source = oneLine(st.name) + " (" + en.source + ")";
        // headers the source declares for this link (protocol: behaviorHints.proxyHeaders.request),
        // except the ones the client itself must control
        for (const auto &h : st.requestHeaders) {
            std::string k = lower(h.first);
            if (k == "host" || k == "range" || k == "connection" || k == "content-length" || k == "accept-encoding" || k == "transfer-encoding") continue;
            ctx.requestHeaders.push_back(h);
        }
        app.playVideo(st.url, ctx);
    }
};

// ---------------------------------------------------------------- detail
class DetailScreen : public Screen {
public:
    DetailScreen(App &a, std::string type, std::string id, std::string name)
        : Screen(a), type_(std::move(type)), id_(std::move(id)), fallbackName_(std::move(name)) {}
    std::string title() const override { return meta_.name.empty() ? fallbackName_ : meta_.name; }

    // Details come in the background (01.16 fetched them here, one source after the other, and the
    // screen froze until the last one answered or timed out). The first source that answers wins.
    void onEnter() override
    {
        if (loaded_) return;
        loaded_ = true;
        meta_.name = fallbackName_;
        if (demo::isDemo(id_)) { demo::meta(id_, meta_); applyMeta(); return; }
        std::vector<MultiFetch::Item> items;
        for (const auto &r : app.sources.resourceRequests("meta", type_, id_)) items.push_back({r.source, r.url, r.policy, 25000});
        if (items.empty()) { error_ = "Nenhuma fonte ativa fornece detalhes para este título."; return; }
        metaSeen_.assign(items.size(), 0);
        metaFetch_ = MultiFetch::start(app.platform, std::move(items));
    }

    void applyMeta()
    {
        if (meta_.name.empty()) meta_.name = fallbackName_;
        seasons_ = meta_.seasons();
        // resume where the user stopped
        if (const LibraryItem *li = app.library.progressFor(id_))
            for (size_t i = 0; i < seasons_.size(); i++) if (seasons_[i] == li->season) season_ = int(i);
    }

    void pollMeta()
    {
        bool pending = false;
        for (size_t i = 0; i < metaSeen_.size(); i++) {
            if (metaSeen_[i]) continue;
            Json j;
            std::string e;
            MultiFetch::State st = metaFetch_->poll(i, &j, &e, nullptr);
            if (st == MultiFetch::State::Pending) { pending = true; continue; }
            metaSeen_[i] = 1;
            if (st == MultiFetch::State::Done) {
                addon::MetaDetail md;
                addon::ParseResult r = addon::parseMeta(j, md);
                if (r.ok()) {
                    meta_ = std::move(md);
                    error_.clear();
                    applyMeta();
                    metaFetch_.reset();   // the other answers are not needed
                    app.dirty();
                    return;
                }
                e = r.error;
            }
            error_ = metaFetch_->label(i) + ": " + e;
            app.dirty();
        }
        if (!pending) metaFetch_.reset();
    }

    std::vector<const addon::Video *> episodes() const
    {
        std::vector<const addon::Video *> v;
        if (seasons_.empty()) return v;
        for (const auto &e : meta_.videos) if (e.season == seasons_[size_t(season_)]) v.push_back(&e);
        return v;
    }

    bool handle(uint32_t p) override
    {
        auto eps = episodes();
        bool isSeries = !seasons_.empty();
        if (zone_ == 0) {
            if (p & BtnLeft) { if (btn_ == 0) return false; btn_--; return true; }
            if (p & BtnRight) { if (btn_ < 1) btn_++; return true; }
            if ((p & BtnDown) && isSeries) { zone_ = 1; return true; }
            if (p & BtnCross) {
                if (btn_ == 1) {
                    LibraryItem it;
                    it.id = id_; it.type = type_; it.name = meta_.name; it.poster = meta_.poster;
                    app.library.toggleFavorite(it, int64_t(app.now()));
                    app.updateSyncExport();   // keep remote snapshot fresh
                    app.toast(app.library.isFavorite(id_) ? "Adicionado aos favoritos" : "Removido dos favoritos");
                } else if (isSeries) {
                    const LibraryItem *li = app.library.progressFor(id_);
                    playVideo(li ? li->videoId : (eps.empty() ? "" : eps[0]->id));
                } else if (metaFetch_ && type_ == "series") {
                    app.toast("Carregando os episódios...");   // which episode to play is not known yet
                } else {
                    playVideo(id_);
                }
                return true;
            }
            return false;
        }
        if (p & (BtnL1 | BtnR1)) {
            int n = int(seasons_.size());
            season_ = (season_ + ((p & BtnR1) ? 1 : n - 1)) % n;
            ep_ = 0;
            return true;
        }
        if (zone_ == 1) {   // season tabs
            if (p & BtnLeft) { if (season_ == 0) return false; season_--; ep_ = 0; return true; }
            if (p & BtnRight) { if (season_ + 1 < int(seasons_.size())) { season_++; ep_ = 0; } return true; }
            if (p & BtnUp) { zone_ = 0; return true; }
            if (p & BtnDown) { if (!eps.empty()) zone_ = 2; return true; }
            return false;
        }
        // episodes
        if (p & BtnUp) { if (ep_ == 0) zone_ = 1; else ep_--; return true; }
        if (p & BtnDown) { if (ep_ + 1 < int(eps.size())) ep_++; return true; }
        if ((p & BtnCross) && ep_ < int(eps.size())) { playVideo(eps[size_t(ep_)]->id); return true; }
        return false;
    }

    void update(float) override { if (metaFetch_) pollMeta(); }
    bool busy() const override { return metaFetch_ != nullptr; }

    // The wide picture melting into the page on the left and at the bottom: worked out once, then copied.
    const Image *backdrop()
    {
        const int w = 1240, h = 620;
        if (!faded_.empty()) return &faded_;
        std::string url = !meta_.background.empty() ? meta_.background : backdropOf(id_);
        const Image *img = app.images.get(url, w, h);
        if (!img) return nullptr;
        faded_ = *img;
        for (int y = 0; y < h; y++) {
            float down = y > h - 260 ? float(h - y) / 260 : 1.0f;
            for (int x = 0; x < w; x++) {
                float k = std::min(1.0f, x / 620.0f);
                k = k * k * (3 - 2 * k) * down;
                uint32_t &p = faded_.px[size_t(y) * w + x];
                if (k < 1) p = mix(theme::now.Night, p, k);
            }
        }
        return &faded_;
    }

    void draw(Canvas &c, Rect area) override
    {
        const int x = area.x + theme::Margin;
        const int page = zone_ == 0 ? 0 : 560;   // choosing an episode: the page jumps to the list
        if (page == 0) {
            if (const Image *b = backdrop()) c.drawImage(*b, theme::W - b->w, 0);
            else if (const Image *po = app.images.get(meta_.poster, 340, 510)) c.drawImage(*po, area.right() - 340 - theme::Margin, 40, theme::Radius);
            drawAbout(c, x);
        }
        if (seasons_.empty()) return;
        const int sy = 604 - page;
        app.fonts.bold->draw(c, x, sy + 4, 34, "Episódios", theme::Title());
        int sx = x + app.fonts.bold->measure(34, "Episódios") + 36;
        size_t from = season_ > 5 ? size_t(season_ - 5) : 0;
        for (size_t i = from; i < seasons_.size() && sx < area.right() - 220; i++) {
            app.hit(c, {sx, sy, 160, 48}, [this, i] { zone_ = 1; season_ = int(i); ep_ = 0; }, 0);
            sx += drawChip(app, c, sx, sy, seasons_[i] == 0 ? "Especiais" : "Temporada " + std::to_string(seasons_[i]), int(i) == season_, int(i) == season_ && zone_ == 1) + 12;
        }
        auto eps = episodes();
        const int top = sy + 76, rh = 140, fit = std::max(1, (area.bottom() - top) / rh);
        const int first = std::max(0, ep_ - fit + 1);
        for (int i = first; i < int(eps.size()); i++) {
            Rect r{x - 14, top + (i - first) * rh, area.w - 2 * theme::Margin + 28, rh - 8};
            if (r.y >= area.bottom()) break;
            const addon::Video &e = *eps[size_t(i)];
            const bool f = zone_ == 2 && i == ep_;
            app.hit(c, r, [this, i] { zone_ = 2; ep_ = i; });
            if (f) { c.fillRoundRect(r.x, r.y, r.w, r.h, theme::Radius, theme::now.Plate); c.strokeRoundRect(r.x, r.y, r.w, r.h, theme::Radius, 4, theme::now.Amber); }
            Rect th{r.x + 14, r.y + 10, 200, 112};
            if (const Image *img = app.images.get(e.thumbnail, th.w, th.h)) c.drawImage(*img, th.x, th.y, 14);
            else drawGeneratedArt(c, app.fonts, th, 14, e.id, "", false);
            const LibraryItem *p = app.library.progressFor(id_, e.id);
            if (p && p->durationMs > 0) drawProgress(c, th.x + 10, th.bottom() - 16, th.w - 20, 7, p->progress(), theme::now.Amber, rgba(255, 255, 255, 90));
            const int tx = th.right() + 26, tw = r.right() - tx - 24;
            app.fonts.bold->draw(c, tx, r.y + 14, 25, app.fonts.bold->ellipsize(25, std::to_string(e.episode) + ". " + e.title, tw), theme::Title());
            int ty = r.y + 50;
            for (const auto &l : app.fonts.regular->wrap(20, e.overview, tw, 2)) { app.fonts.regular->draw(c, tx, ty, 20, l, theme::TextSub()); ty += 28; }
        }
    }

    void drawAbout(Canvas &c, int x)
    {
        const int tw = 860;
        auto name = app.fonts.bold->wrap(72, meta_.name, tw, 2);
        std::string line, gen;
        auto add = [&](const std::string &s) { if (!s.empty()) line += (line.empty() ? "" : "    ") + s; };
        if (!meta_.imdbRating.empty()) add("Nota " + meta_.imdbRating);
        add(meta_.releaseInfo);
        add(meta_.runtime);
        if (!seasons_.empty()) add(std::to_string(seasons_.size()) + (seasons_.size() == 1 ? " temporada" : " temporadas"));
        for (size_t i = 0; i < meta_.genres.size() && i < 3; i++) gen += (i ? ", " : "") + genreName(meta_.genres[i]);
        std::string text = !meta_.description.empty() ? meta_.description : metaFetch_ ? std::string("Carregando detalhes...") : error_;
        auto about = app.fonts.regular->wrap(25, text, tw - 60, name.size() > 1 ? 4 : 6);
        int y = 64;
        for (const auto &l : name) { app.fonts.bold->draw(c, x, y, 72, l, theme::Title()); y += 78; }
        y += 8;
        app.fonts.bold->draw(c, x, y, 25, line, theme::now.Amber);
        y += 40;
        if (!gen.empty()) { app.fonts.regular->draw(c, x, y, 23, gen, theme::TextSub()); y += 40; }
        for (const auto &l : about) { app.fonts.regular->draw(c, x, y, 25, l, theme::Text()); y += 36; }
        auto people = [&](const char *label, const std::vector<std::string> &who) {
            if (who.empty() || y > 440) return;
            std::string t = label;
            for (size_t i = 0; i < who.size() && i < 4; i++) t += (i ? ", " : "") + who[i];
            app.fonts.regular->draw(c, x, y + 8, 22, app.fonts.regular->ellipsize(22, t, tw), theme::TextSub());
            y += 34;
        };
        people("Elenco: ", meta_.cast);
        people("Direção: ", meta_.directors);
        const LibraryItem *li = app.library.progressFor(id_);
        std::string play = li && li->positionMs > 0 ? (seasons_.empty() ? "Continuar" : "Continuar T" + std::to_string(li->season) + " E" + std::to_string(li->episode)) : "Assistir";
        const bool fav = app.library.isFavorite(id_);
        const int by = std::max(y + 26, 440);
        app.hit(c, {x, by, 260, 64}, [this] { zone_ = 0; btn_ = 0; });
        int w = drawPill(app, c, x, by, play, Icon::Play, true, zone_ == 0 && btn_ == 0);
        app.hit(c, {x + w + 24, by, 260, 64}, [this] { zone_ = 0; btn_ = 1; });
        drawPill(app, c, x + w + 24, by, fav ? "Nos favoritos" : "Favoritar", fav ? Icon::HeartFilled : Icon::Heart, false, zone_ == 0 && btn_ == 1);
    }

    Hints hints() const override
    {
        Hints h{{BtnCross, "Selecionar"}, {BtnCircle, "Voltar"}};
        if (!seasons_.empty()) h.insert(h.begin() + 1, {BtnL1 | BtnR1, "Temporada"});
        return h;
    }

private:
    std::string type_, id_, fallbackName_, error_;
    std::shared_ptr<MultiFetch> metaFetch_;
    std::vector<char> metaSeen_;
    addon::MetaDetail meta_;
    std::vector<int> seasons_;
    Image faded_;
    bool loaded_ = false;
    int zone_ = 0, btn_ = 0, season_ = 0, ep_ = 0;

    void playVideo(const std::string &videoId)
    {
        if (videoId.empty()) return;
        if (demo::isDemo(id_)) {
            app.modal("Conteúdo de demonstração",
                      "Este título faz parte do catálogo de demonstração e não tem vídeo. Adicione uma fonte autorizada em "
                      "Fontes para ver opções de reprodução reais.");
            return;
        }
        std::string what = meta_.name;
        for (const auto &e : meta_.videos)
            if (e.id == videoId && (e.season > 0 || e.episode > 0))
                what += "  T" + std::to_string(e.season) + "E" + std::to_string(e.episode) + (e.title.empty() ? "" : " " + e.title);
        LibraryItem item;
        item.id = id_;
        item.type = type_;
        item.name = meta_.name;
        item.poster = meta_.poster;
        item.videoId = videoId;
        for (const auto &e : meta_.videos) if (e.id == videoId) { item.season = e.season; item.episode = e.episode; }
        app.push(std::unique_ptr<Screen>(new StreamPickerScreen(app, type_, videoId, what, meta_.poster, item)));
    }
};

}  // namespace

std::unique_ptr<Screen> makeDetail(App &a, const std::string &type, const std::string &id, const std::string &name)
{
    return std::unique_ptr<Screen>(new DetailScreen(a, type, id, name));
}

}  // namespace ml
