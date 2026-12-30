// A page of songs (artist, album, playlist, search) and the full-screen player, made to be read from the
// sofa: the cover large on the left, lyrics or the queue on the right, and nothing moving.
#include <algorithm>
#include <cmath>

#include "app/app.hpp"
#include "ui/theme.hpp"

namespace ml {

using namespace ui;

namespace {

void askPlaylist(App &app, const catalog::Song &s)
{
    std::vector<std::string> b;
    for (const auto &p : app.hub->playlists) if (b.size() < 3) b.push_back(app.fonts.bold->ellipsize(24, p.name, 190));
    const int fresh = int(b.size());
    b.push_back("Nova");
    App *a = &app;
    app.modal("Guardar em qual playlist?", s.title + ", " + s.artist, b, [a, s, fresh](int k) {
        if (k < 0) return;
        if (k < fresh) { a->hub->savePlaylist(a->hub->playlists[size_t(k)].name, {s}); return; }
        a->openKeyboard("Nome da playlist", "", false, [a, s](const std::string &n) { if (!n.empty()) a->hub->savePlaylist(n, {s}); });
    });
}

// ---------------------------------------------------------------- page

class SongPageScreen : public Screen {
public:
    SongPageScreen(App &a, SongPage p) : Screen(a), req_(std::move(p)), got_(std::make_shared<Answer>())
    {
        got_->page = req_.page;
        got_->done = req_.kind == SongPage::Here || req_.kind == SongPage::Mine;
        if (!got_->done) ask();
    }
    std::string title() const override { return page().title.empty() ? "Música" : page().title; }
    std::string describe() const override { return "pagina=" + page().title + " musicas=" + std::to_string(songs().size()) + " linhas=" + std::to_string(rows_.size()) + (got_->error.empty() ? "" : " erro=" + got_->error); }
    void onEnter() override { rows_.clear(); }
    bool busy() const override { return !got_->done; }
    void update(float) override { if (built_ != got_->version || rows_.empty()) build(); }

    bool handle(uint32_t p) override
    {
        const auto acts = actions();
        const int n = int(rows_.size());
        if (p & BtnSquare) { app.togglePause(); return true; }
        if (p & BtnR1) { app.skip(+1); return true; }
        if (p & BtnL1) { app.skip(-1); return true; }
        if (!got_->error.empty() && (p & BtnCross)) { got_->error.clear(); got_->done = false; ask(); return true; }
        if (sel_ < 0) {
            if (p & BtnLeft) { act_ = std::max(0, act_ - 1); return true; }
            if (p & BtnRight) { act_ = std::min(int(acts.size()) - 1, act_ + 1); return true; }
            if (p & BtnDown) { if (n) move(+1); return true; }
            if ((p & BtnCross) && act_ >= 0 && act_ < int(acts.size())) { act(acts[size_t(act_)]); return true; }
            return !(p & BtnCircle);
        }
        if (p & BtnUp) { move(-1); return true; }
        if (p & BtnDown) { move(+1); return true; }
        if (sel_ >= n) return false;
        const Row &r = rows_[size_t(sel_)];
        if (p & BtnCross) { open(r); return true; }
        if (r.kind == Row::Song && (p & BtnTriangle)) { askPlaylist(app, songs()[r.ref]); return true; }
        if (r.kind == Row::Song && (p & BtnOptions)) {
            if (req_.kind == SongPage::Mine) { app.hub->removeFrom(req_.playlist, r.ref); got_->version++; }
            else app.hub->queueNext(songs()[r.ref]);
            return true;
        }
        return !(p & BtnCircle);
    }

    void draw(Canvas &c, Rect area) override
    {
        const auto &pg = page();
        const int x0 = area.x + theme::Margin, left = 400;
        std::string art = pg.art;
        for (const auto &s : songs()) if (art.empty()) art = s.art;
        const bool plain = req_.kind == SongPage::Search;
        int y = 60;
        if (!plain) {
            Rect cv{x0, y, left, left};
            drawCover(app, c, cv, pg.artist || req_.kind == SongPage::Artist ? left / 2 : 24, art, pg.title);
            y = cv.bottom() + 28;
        }
        if (plain) { app.fonts.regular->draw(c, x0, y, 24, "Resultados para", theme::TextSub()); y += 40; }
        for (const auto &l : app.fonts.bold->wrap(44, pg.title, left, 3)) { app.fonts.bold->draw(c, x0, y, 44, l, theme::Title()); y += 52; }
        if (!pg.subtitle.empty()) { y += 6; for (const auto &l : app.fonts.regular->wrap(23, pg.subtitle, left, 2)) { app.fonts.regular->draw(c, x0, y, 23, l, theme::Text()); y += 31; } }
        if (!pg.about.empty()) { y += 12; const int fit = std::max(0, (area.bottom() - 40 - y) / 29); for (const auto &l : app.fonts.regular->wrap(21, pg.about, left, std::min(9, fit))) { app.fonts.regular->draw(c, x0, y, 21, l, theme::TextSub()); y += 29; } }

        const int x = x0 + left + 64, w = area.right() - theme::Margin - x;
        int px = x;
        const auto acts = actions();
        for (size_t i = 0; i < acts.size(); i++) {
            const int pw = drawPill(app, c, px, 60, name(acts[i]), icon(acts[i]), i == 0, sel_ < 0 && int(i) == act_);
            app.hit(c, {px, 60, pw, 64}, [this, i] { sel_ = -1; act_ = int(i); });
            px += pw + 16;
        }
        const int top = acts.empty() ? 60 : 156;
        if (!got_->error.empty()) { app.fonts.regular->draw(c, x, top + 10, 26, app.fonts.regular->ellipsize(26, "Não abriu: " + got_->error + ". Aperte X para tentar de novo.", w), theme::Text()); return; }
        if (rows_.empty()) { app.fonts.regular->draw(c, x, top + 10, 26, got_->done ? (plain ? "Nada encontrado. Tente outro nome." : "Nenhuma música aqui.") : "Carregando...", theme::TextSub()); return; }
        c.pushClip({x - 12, top - 8, w + 24, area.bottom() - top + 8});
        // Whole rows: the list jumps, nothing slides.
        int first = 0, h = area.bottom() - top - 12, used = 0;
        for (int i = std::max(0, sel_); i >= 0; i--) { used += height(rows_[size_t(i)]); if (used > h) { first = i + 1; break; } }
        int ry = top;
        const std::string now = app.queue.empty() ? "" : app.hub->songOf(app.queue.current()).url;
        for (int i = first; i < int(rows_.size()) && ry < area.bottom(); i++) { drawRow(c, {x, ry, w, height(rows_[size_t(i)]) - 8}, i, now); ry += height(rows_[size_t(i)]); }
        c.popClip();
    }

    Hints hints() const override
    {
        Hints h{{BtnCross, "Tocar"}};
        if (sel_ >= 0 && sel_ < int(rows_.size()) && rows_[size_t(sel_)].kind == Row::Song) {
            h.push_back({BtnOptions, req_.kind == SongPage::Mine ? "Tirar" : "Tocar depois"});
            h.push_back({BtnTriangle, "Guardar"});
        } else h[0].second = "Abrir";
        h.push_back({BtnCircle, "Voltar"});
        if (!app.queue.empty()) h.push_back({BtnTouchpad, "Tocando"});
        return h;
    }

private:
    struct Row { enum Kind { Head, Song, Card } kind; size_t ref = 0, shelf = 0; std::string text; };
    struct Answer { ytcatalog::Page page; std::vector<ytcatalog::Card> people; std::string error; bool done = false; int version = 0; };
    enum Act { Play, Shuffle, Save, Delete };
    SongPage req_;
    std::shared_ptr<Answer> got_;   // shared with the request: the screen may close first
    std::vector<Row> rows_;
    int sel_ = -1, act_ = 0, built_ = -1;

    const ytcatalog::Page &page() const { return got_->page; }
    const std::vector<catalog::Song> &songs() const { return req_.kind == SongPage::Mine && req_.playlist < app.hub->playlists.size() ? app.hub->playlists[req_.playlist].songs : got_->page.songs; }
    static int height(const Row &r) { return r.kind == Row::Head ? 72 : 88; }

    void ask()
    {
        const SongPage q = req_;
        auto out = got_;
        MusicHub *h = app.hub.get();
        h->run([q, out, h]() -> MusicHub::Apply {
            std::string err, id = q.id;
            ytcatalog::Page p;
            std::vector<ytcatalog::Card> people;
            if (q.kind == SongPage::Search) {
                p.title = q.page.title;
                p.songs = ytcatalog::parseSongs(h->post("search", ytcatalog::searchBody(id, false), &err));
                std::string e2;
                people = ytcatalog::parseArtists(h->post("search", ytcatalog::searchBody(id, true), &e2));
                if (people.size() > 2) people.resize(2);
            } else {
                if (q.kind == SongPage::ArtistNamed) {
                    id.clear();
                    for (const auto &a : ytcatalog::parseArtists(h->post("search", ytcatalog::searchBody(vibe::mainArtist(q.page.title), true), &err))) if (id.empty() && vibe::who(a.title) == vibe::who(q.page.title)) id = a.id;
                    if (id.empty() && err.empty()) err = "não achei a página deste artista";
                }
                if (err.empty()) {
                    Json j = h->post("browse", ytcatalog::browseBody(id, q.params), &err);
                    p = q.kind == SongPage::Collection ? ytcatalog::parseCollection(j, id) : ytcatalog::parseArtist(j, id);
                    for (int i = 0; i < 4 && !p.next.empty(); i++) ytcatalog::parseMore(h->post("browse", ytcatalog::browseBody("", "", p.next)), p);
                    if (err.empty() && p.songs.empty() && p.shelves.empty()) err = "a página veio vazia";
                }
                if (p.title.empty()) p.title = q.page.title;
                if (p.art.empty()) p.art = q.page.art;
                if (p.subtitle.empty()) p.subtitle = q.page.subtitle;
            }
            return [out, p, people, err] { out->page = p; out->people = people; out->error = err; out->done = true; out->version++; };
        });
    }

    void build()
    {
        built_ = got_->version;
        rows_.clear();
        for (size_t i = 0; i < got_->people.size(); i++) rows_.push_back({Row::Card, i, size_t(-1), ""});
        if (!got_->people.empty() && !songs().empty()) rows_.push_back({Row::Head, 0, 0, "Músicas"});
        for (size_t i = 0; i < songs().size(); i++) rows_.push_back({Row::Song, i, 0, ""});
        for (size_t s = 0; s < page().shelves.size(); s++) {
            rows_.push_back({Row::Head, 0, s, page().shelves[s].title});
            for (size_t i = 0; i < page().shelves[s].cards.size() && i < 12; i++) rows_.push_back({Row::Card, i, s, ""});
        }
        if (sel_ >= int(rows_.size())) sel_ = int(rows_.size()) - 1;
        if (req_.kind == SongPage::Search && sel_ < 0 && !rows_.empty()) sel_ = 0;
        if (actions().empty() && sel_ < 0 && !rows_.empty()) move(+1);
        app.dirty();
    }
    const ytcatalog::Card &cardOf(const Row &r) const { return r.shelf == size_t(-1) ? got_->people[r.ref] : page().shelves[r.shelf].cards[r.ref]; }

    std::vector<Act> actions() const
    {
        if (req_.kind == SongPage::Search || songs().empty()) return {};
        std::vector<Act> v{Play, Shuffle};
        if (req_.kind == SongPage::Mine) v.push_back(Delete);
        else if (!page().artist) v.push_back(Save);
        return v;
    }
    static const char *name(Act a) { return a == Play ? "Tocar" : a == Shuffle ? "Aleatório" : a == Save ? "Guardar" : "Apagar"; }
    static Icon icon(Act a) { return a == Play ? Icon::Play : a == Shuffle ? Icon::Shuffle : a == Save ? Icon::Plus : Icon::Warning; }

    void act(Act a)
    {
        App *ap = &app;
        if (a == Save) { app.hub->savePlaylist(page().title, songs()); return; }
        if (a == Delete) { const size_t i = req_.playlist; app.modal("Apagar a playlist?", "\"" + page().title + "\" sai do Moonlight. Não dá para desfazer.", {"Cancelar", "Apagar"}, [ap, i](int k) { if (k == 1) { ap->pop(); ap->hub->deletePlaylist(i); } }); return; }
        if (app.queue.shuffle()) app.queue.setShuffle(false, 0);
        const uint32_t seed = uint32_t(app.now()) | 1u;
        app.hub->play(songs(), a == Shuffle ? seed % songs().size() : 0, page().title);
        if (a == Shuffle) app.queue.setShuffle(true, seed);
        app.openNowPlaying();
    }

    void move(int d)
    {
        int i = sel_;
        do i += d; while (i >= 0 && i < int(rows_.size()) && rows_[size_t(i)].kind == Row::Head);
        if (i < 0) { if (!actions().empty()) sel_ = -1; return; }
        if (i < int(rows_.size())) sel_ = i;
    }

    void open(const Row &r)
    {
        if (r.kind == Row::Song) {
            if (req_.kind == SongPage::Search) app.hub->playOne(songs()[r.ref]);   // the other results are the same song again
            else app.hub->play(songs(), r.ref, page().title);
            app.openNowPlaying();
            return;
        }
        const ytcatalog::Card &k = cardOf(r);
        if (k.kind == ytcatalog::Card::Song) { catalog::Song s; s.url = "ytmusic:" + k.id; s.title = k.title; s.artist = page().artist ? page().title : k.subtitle; s.art = k.art; app.hub->playOne(s); app.openNowPlaying(); return; }
        SongPage s;
        s.kind = k.kind == ytcatalog::Card::Artist ? SongPage::Artist : SongPage::Collection;
        s.id = k.id; s.params = k.params; s.page.title = k.title; s.page.subtitle = k.subtitle; s.page.art = k.art;
        app.push(makeSongPage(app, s));
    }

    void drawRow(Canvas &c, Rect r, int i, const std::string &now)
    {
        const Row &row = rows_[size_t(i)];
        if (row.kind == Row::Head) { app.fonts.bold->draw(c, r.x, r.y + 18, 30, row.text, theme::Title()); return; }
        const bool f = i == sel_;
        std::string name, line, art, right;
        bool round = false, playing = false;
        if (row.kind == Row::Song) { const auto &s = songs()[row.ref]; name = s.title; line = s.artist; art = s.art.empty() ? page().art : s.art; if (s.durationSec) right = formatTime(int64_t(s.durationSec) * 1000); playing = !s.url.empty() && s.url == now; }
        else { const auto &k = cardOf(row); name = k.title; line = k.subtitle; art = k.art; round = k.kind == ytcatalog::Card::Artist; }
        if (f) { drawFocusRing(c, r, 18); c.fillRoundRect(r.x, r.y, r.w, r.h, 18, theme::now.Plate2); }
        const Rect cv{r.x + 10, r.y + 8, r.h - 16, r.h - 16};
        drawCover(app, c, cv, round ? cv.w / 2 : 10, art, name);
        const int tx = cv.right() + 20, tw = r.right() - tx - 130;
        app.fonts.bold->draw(c, tx, r.y + 11, 25, app.fonts.bold->ellipsize(25, name, tw), playing ? theme::now.Amber : theme::Text());
        if (!line.empty()) app.fonts.regular->draw(c, tx, r.y + 44, 21, app.fonts.regular->ellipsize(21, line, tw), theme::TextSub());
        if (!right.empty()) app.fonts.regular->draw(c, r.right() - 24 - app.fonts.regular->measure(21, right), r.y + 28, 21, right, theme::TextSub());
        app.hit(c, r, [this, i] { sel_ = i; });
    }
};

// ---------------------------------------------------------------- player

// The cover, blurred and darkened, over the whole screen. Made once per song.
void backdrop(const Image &small, Image &out)
{
    const int w = small.w, h = small.h;
    std::vector<float> px(size_t(w * h) * 3), tmp(px.size());
    for (int i = 0; i < w * h; i++) for (int k = 0; k < 3; k++) px[size_t(i * 3 + k)] = float((small.px[size_t(i)] >> (16 - 8 * k)) & 255);
    for (int pass = 0; pass < 6; pass++) {   // box blur, one direction at a time
        const bool across = pass % 2 == 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int k = 0; k < 3; k++) {
            float s = 0;
            for (int d = -5; d <= 5; d++) { const int xx = across ? std::min(w - 1, std::max(0, x + d)) : x, yy = across ? y : std::min(h - 1, std::max(0, y + d)); s += px[size_t((yy * w + xx) * 3 + k)]; }
            tmp[size_t((y * w + x) * 3 + k)] = s / 11;
        }
        px.swap(tmp);
    }
    const Color base = rgba(9, 11, 24);
    out.w = theme::W; out.h = theme::H;
    out.px.assign(size_t(out.w) * size_t(out.h), 0);
    for (int y = 0; y < out.h; y++) {
        const float fy = float(y) * float(h - 1) / float(out.h - 1), dark = 0.50f + 0.34f * float(y) / float(out.h);
        const int y0 = int(fy), y1 = std::min(h - 1, y0 + 1);
        const float ty = fy - float(y0);
        for (int x = 0; x < out.w; x++) {
            const float fx = float(x) * float(w - 1) / float(out.w - 1);
            const int x0 = int(fx), x1 = std::min(w - 1, x0 + 1);
            const float tx = fx - float(x0);
            uint32_t v = 0xFF;
            for (int k = 0; k < 3; k++) {
                const float a = px[size_t((y0 * w + x0) * 3 + k)] * (1 - tx) + px[size_t((y0 * w + x1) * 3 + k)] * tx, b = px[size_t((y1 * w + x0) * 3 + k)] * (1 - tx) + px[size_t((y1 * w + x1) * 3 + k)] * tx;
                // One step of noise hides the bands of a smooth gradient on a TV.
                const float n = float(((x * 7 + y * 13) ^ (x * y)) & 3) * 0.25f;
                v = v << 8 | uint32_t(std::min(255.0f, (a * (1 - ty) + b * ty) * (1 - dark) + float((base >> (16 - 8 * k)) & 255) * dark + n));
            }
            out.px[size_t(y) * size_t(out.w) + size_t(x)] = v;
        }
    }
}

class NowPlayingScreen : public Screen {
public:
    using Screen::Screen;
    std::string title() const override { return "Tocando"; }
    std::string describe() const override { return "player foco=" + std::to_string(int(zone_)) + "/" + std::to_string(btn_) + " letra=" + std::to_string(app.hub->lyrics.size()) + " fila=" + std::to_string(app.queue.remaining()); }
    bool fullscreen() const override { return true; }
    bool nowPlaying() const override { return true; }
    bool busy() const override { return app.hub->lyricsState == MusicHub::Lyrics::Loading || app.hub->finding(); }
    void update(float) override { if (!app.audio.live()) app.hub->wantLyrics(); }

    bool handle(uint32_t p) override
    {
        if (p & BtnCircle) { app.pop(); return true; }
        if (p & BtnTouchpad) { app.pop(); return true; }
        if (p & BtnSquare) { app.togglePause(); return true; }
        if (p & BtnR1) { app.skip(+1); return true; }
        if (p & BtnL1) { app.skip(-1); return true; }
        if (p & BtnR2) { seek(+10000); return true; }
        if (p & BtnL2) { seek(-10000); return true; }
        if (p & BtnTriangle) { artist(); return true; }
        if (p & BtnOptions) { showQueue_ = !showQueue_; zone_ = showQueue_ ? List : Buttons; pick_ = 0; return true; }
        const int left = int(app.queue.remaining());
        switch (zone_) {
        case Buttons:
            if (p & BtnLeft) btn_ = std::max(0, btn_ - 1);
            if (p & BtnRight) btn_ = std::min(kButtons - 1, btn_ + 1);
            if (p & BtnUp) zone_ = Bar;
            if (p & BtnCross) press(btn_);
            break;
        case Bar:
            if (p & BtnLeft) seek(-10000);
            if (p & BtnRight) seek(+10000);
            if (p & BtnDown) zone_ = Buttons;
            if ((p & BtnUp) && queueShown() && left > 0) { zone_ = List; pick_ = 0; }
            if (p & BtnCross) app.togglePause();
            break;
        case List:
            if (p & BtnUp) pick_ = std::max(0, pick_ - 1);
            if (p & BtnDown) { if (pick_ + 1 < left) pick_++; else zone_ = Bar; }
            if (p & BtnLeft) zone_ = Buttons;
            if ((p & BtnCross) && pick_ < left && app.queue.jump(app.queue.position() + 1 + size_t(pick_))) { std::string e; if (!app.startTrack(app.queue.current(), &e)) app.toast("Não tocou: " + e); pick_ = 0; }
            break;
        }
        return true;
    }

    void draw(Canvas &c, Rect) override
    {
        const catalog::Song s = app.hub->songOf(app.queue.current());
        const Image *small = s.art.empty() ? nullptr : app.images.get(ytcatalog::sized(s.art, 120), 64, 64);
        const std::string want = small ? s.art : "";
        if (back_.empty() || (want != backFor_ && (small || !waited(s)))) {
            Image own;
            if (!small) { own.w = own.h = 64; own.px.assign(64 * 64, 0); Canvas k(own.fb()); drawGeneratedArt(k, app.fonts, {0, 0, 64, 64}, 0, s.title, "", false); }
            backdrop(small ? *small : own, back_);
            backFor_ = want;
        }
        c.drawImage(back_, 0, 0);
        const Color ink = theme::Paper, soft = withAlpha(theme::Paper, 190), faint = withAlpha(theme::Paper, 130);

        if (!app.hub->from.empty()) app.fonts.regular->draw(c, 120, 56, 24, app.fonts.regular->ellipsize(24, app.hub->from, 900), soft);
        const Rect cv{120, 116, 520, 520};
        c.shadow(cv.x, cv.y, cv.w, cv.h, 24, 26, rgba(0, 0, 0, 120));
        drawCover(app, c, cv, 24, s.art, s.title);
        int y = cv.bottom() + 28;
        for (const auto &l : app.fonts.bold->wrap(44, s.title, 640, 2)) { app.fonts.bold->draw(c, cv.x, y, 44, l, ink); y += 52; }
        app.fonts.regular->draw(c, cv.x, y + 4, 28, app.fonts.regular->ellipsize(28, s.artist, 640), soft);

        const Rect side{800, 100, 1000, 700};
        c.pushClip(side);
        if (queueShown()) drawQueue(c, side, ink, soft); else drawLyrics(c, side, ink, soft, faint);
        c.popClip();

        // progress
        const int64_t pos = app.audio.getPosition(), dur = app.audio.getDuration();
        const int bx = 120, bw = theme::W - 240, by = 858;
        const double frac = dur > 0 ? std::min(1.0, double(pos) / double(dur)) : 0;
        const bool onBar = zone_ == Bar;
        drawProgress(c, bx, by, bw, onBar ? 12 : 8, frac, onBar ? theme::now.Amber : ink, withAlpha(ink, 60));
        c.fillCircle(float(bx) + float(double(bw) * frac), float(by + (onBar ? 6 : 4)), onBar ? 15 : 10, onBar ? theme::now.Amber : ink);
        for (int k = 0; k < 60; k++) app.hit(c, {bx + k * bw / 60, by - 20, bw / 60 + 1, 48}, [this, k, dur] { if (dur > 0) app.audio.seek(dur * k / 60); }, 0);
        app.fonts.regular->draw(c, bx, by + 24, 22, formatTime(pos), soft);
        const std::string end = formatTime(dur);
        app.fonts.regular->draw(c, bx + bw - app.fonts.regular->measure(22, end), by + 24, 22, end, soft);
        const PlayState st = app.audio.state();
        const std::string note = st == PlayState::Error ? "Não tocou: " + app.audio.lastError() : app.audio.waiting() ? "Carregando..." : app.hub->finding() ? "Procurando parecidas..." : "";
        if (!note.empty()) { const std::string t = app.fonts.regular->ellipsize(22, note, 1300); app.fonts.regular->draw(c, theme::W / 2 - app.fonts.regular->measure(22, t) / 2, by + 24, 22, t, st == PlayState::Error ? theme::now.Amber : soft); }
        drawButtons(c, ink, soft);
    }

private:
    enum Zone { Buttons, Bar, List };
    static constexpr int kButtons = 8;
    Zone zone_ = Buttons;
    int btn_ = 2, pick_ = 0;
    bool showQueue_ = false;
    Image back_;
    std::string backFor_ = "-";
    std::string waitFor_;
    uint64_t waitSince_ = 0;

    // The new cover usually arrives at once: the old background stays up to two seconds meanwhile.
    bool waited(const catalog::Song &s)
    {
        if (s.art.empty()) return false;
        if (waitFor_ != s.art) { waitFor_ = s.art; waitSince_ = app.now(); }
        return app.now() - waitSince_ < 2000;
    }
    bool queueShown() const { return showQueue_ || app.hub->lyricsState == MusicHub::Lyrics::Missing || app.audio.live(); }

    void seek(int64_t d)
    {
        const int64_t dur = app.audio.getDuration(), to = std::max<int64_t>(0, app.audio.getPosition() + d);
        if (dur > 0) app.audio.seek(std::min(to, dur - 1000));
    }
    void artist()
    {
        const catalog::Song s = app.hub->songOf(app.queue.current());
        if (s.artist.empty()) return;
        SongPage p;
        p.kind = SongPage::ArtistNamed;
        p.page.title = vibe::mainArtist(s.artist);
        App &a = app;
        a.pop();   // this screen is gone after this line
        a.push(makeSongPage(a, p));
    }
    void press(int b)
    {
        switch (b) {
        case 0: app.queue.setShuffle(!app.queue.shuffle(), uint32_t(app.now())); app.toast(app.queue.shuffle() ? "Aleatório ligado" : "Aleatório desligado"); break;
        case 1: app.skip(-1); break;
        case 2: app.togglePause(); break;
        case 3: app.skip(+1); break;
        case 4: {
            const music::Repeat r = app.queue.repeat() == music::Repeat::Off ? music::Repeat::All : app.queue.repeat() == music::Repeat::All ? music::Repeat::One : music::Repeat::Off;
            app.queue.setRepeat(r);
            app.toast(r == music::Repeat::All ? "Repetir a fila" : r == music::Repeat::One ? "Repetir esta música" : "Sem repetir: segue com parecidas");
            break;
        }
        case 5: showQueue_ = !queueShown(); if (!showQueue_ && app.hub->lyricsState == MusicHub::Lyrics::Missing) app.toast("Não achei a letra desta música"); break;
        case 6: app.hub->followFeel(); break;
        case 7: askPlaylist(app, app.hub->songOf(app.queue.current())); break;
        }
    }

    void drawButtons(Canvas &c, Color ink, Color soft)
    {
        const float cy = 972;
        const Icon ic[5] = {Icon::Shuffle, Icon::Prev, app.audio.state() == PlayState::Playing ? Icon::Pause : Icon::Play, Icon::Next, Icon::Repeat};
        const int cx[5] = {160, 262, 376, 490, 592};
        for (int i = 0; i < 5; i++) {
            const int r = i == 2 ? 50 : 38;
            const bool f = zone_ == Buttons && btn_ == i, on = i == 2 || (i == 0 && app.queue.shuffle()) || (i == 4 && app.queue.repeat() != music::Repeat::Off);
            if (f) drawFocusRing(c, {cx[i] - r, int(cy) - r, 2 * r, 2 * r}, r);
            if (i == 2 || f) c.fillCircle(float(cx[i]), cy, float(r), i == 2 ? ink : withAlpha(ink, 40));
            drawIcon(c, ic[i], float(cx[i] + (i == 2 && ic[2] == Icon::Play ? 3 : 0)), cy, i == 2 ? 40 : 32, i == 2 ? theme::Ink : on ? theme::now.Amber : ink);
            if (i == 4 && app.queue.repeat() == music::Repeat::One) app.fonts.bold->draw(c, cx[4] + 18, int(cy) + 6, 20, "1", theme::now.Amber);
            app.hit(c, {cx[i] - r, int(cy) - r, 2 * r, 2 * r}, [this, i] { zone_ = Buttons; btn_ = i; });
        }
        const std::string names[3] = {queueShown() ? "Letra" : "A seguir", "Seguir nesta vibe", "Guardar"};
        const Icon pi[3] = {queueShown() ? Icon::Info : Icon::Library, Icon::Heart, Icon::Plus};
        int x = theme::W - 120;
        int w[3];
        for (int i = 0; i < 3; i++) w[i] = app.fonts.bold->measure(24, names[i]) + 92;
        x -= w[0] + w[1] + w[2] + 32;
        for (int i = 0; i < 3; i++) {
            const Rect r{x, int(cy) - 32, w[i], 64};
            const bool f = zone_ == Buttons && btn_ == 5 + i;
            if (f) drawFocusRing(c, r, 32);
            c.fillRoundRect(r.x, r.y, r.w, r.h, 32, withAlpha(ink, f ? 70 : 34));
            drawIcon(c, pi[i], float(r.x + 38), cy, 24, ink);
            app.fonts.bold->draw(c, r.x + 62, r.y + (r.h - app.fonts.bold->lineHeight(24)) / 2, 24, names[i], ink);
            app.hit(c, r, [this, i] { zone_ = Buttons; btn_ = 5 + i; });
            x += w[i] + 16;
        }
        (void)soft;
    }

    void drawLyrics(Canvas &c, Rect r, Color ink, Color soft, Color faint)
    {
        const auto &l = app.hub->lyrics;
        if (app.hub->lyricsState != MusicHub::Lyrics::Ready || l.empty()) { app.fonts.regular->draw(c, r.x, r.y + 300, 30, "Procurando a letra...", soft); return; }
        const bool timed = l[0].ms >= 0;
        const int64_t pos = app.audio.getPosition(), dur = app.audio.getDuration();
        const int now = timed ? vibe::lineAt(l, pos + 250) : -1, centre = timed ? std::max(0, now) : dur > 0 ? int(double(pos) / double(dur) * double(l.size())) : 0;
        // From the current line to both sides; the current one a little above the middle.
        const int mid = r.y + 250;
        auto draw = [&](int i, int y, bool up) -> int {
            const bool cur = i == now;
            const int px = cur ? 44 : 34, lh = cur ? 54 : 44;
            Font *f = cur ? app.fonts.bold : app.fonts.regular;
            auto w = f->wrap(px, l[size_t(i)].text.empty() ? "\xE2\x99\xAA" : l[size_t(i)].text, r.w - 20, 2);
            const int h = int(w.size()) * lh + 18;
            if (up) y -= h;
            const Color k = cur ? ink : !timed ? soft : i < now ? faint : soft;
            for (size_t j = 0; j < w.size(); j++) f->draw(c, r.x, y + int(j) * lh, px, w[j], k);
            return h;
        };
        int y = mid;
        for (int i = centre; i < int(l.size()) && y < r.bottom(); i++) y += draw(i, y, false);
        y = mid;
        for (int i = centre - 1; i >= 0 && y > r.y; i--) y -= draw(i, y, true);
    }

    void drawQueue(Canvas &c, Rect r, Color ink, Color soft)
    {
        app.fonts.bold->draw(c, r.x, r.y + 6, 34, "A seguir", ink);
        const int left = int(app.queue.remaining()), row = 86, fit = (r.h - 70) / row;
        if (!left) { app.fonts.regular->draw(c, r.x, r.y + 80, 26, "Depois desta vêm outras parecidas.", soft); return; }
        const int first = std::max(0, pick_ - fit + 1);
        for (int k = first; k < left && k < first + fit; k++) {
            const catalog::Song s = app.hub->songOf(app.queue.order()[app.queue.position() + 1 + size_t(k)]);
            const Rect q{r.x + 6, r.y + 66 + (k - first) * row, r.w - 12, row - 8};
            const bool f = zone_ == List && k == pick_;
            if (f) { drawFocusRing(c, q, 16); c.fillRoundRect(q.x, q.y, q.w, q.h, 16, withAlpha(ink, 44)); }
            drawCover(app, c, {q.x + 8, q.y + 7, 64, 64}, 10, s.art, s.title);
            app.fonts.bold->draw(c, q.x + 92, q.y + 10, 25, app.fonts.bold->ellipsize(25, s.title, q.w - 220), ink);
            app.fonts.regular->draw(c, q.x + 92, q.y + 42, 21, app.fonts.regular->ellipsize(21, s.artist, q.w - 220), soft);
            if (s.durationSec) app.fonts.regular->draw(c, q.right() - 90, q.y + 26, 21, formatTime(int64_t(s.durationSec) * 1000), soft);
            app.hit(c, q, [this, k] { zone_ = List; pick_ = k; });
        }
    }
};

}  // namespace

std::unique_ptr<Screen> makeSongPage(App &a, SongPage p) { return std::unique_ptr<Screen>(new SongPageScreen(a, std::move(p))); }
std::unique_ptr<Screen> makeNowPlaying(App &a) { return std::unique_ptr<Screen>(new NowPlayingScreen(a)); }

}  // namespace ml
