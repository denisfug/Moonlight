// Música: shelves of what the person likes, playlists made from it, YouTube Music's own home and the
// files on this machine. Songs open the full-screen player; the rest opens a page (screens_song.cpp).
#include <algorithm>

#include "app/app.hpp"
#include "ui/theme.hpp"

namespace ml {

using namespace ui;

void drawCover(App &app, Canvas &c, Rect r, int radius, const std::string &art, const std::string &seed)
{
    if (const Image *img = art.empty() ? nullptr : app.images.get(ytcatalog::sized(art, r.w > 300 ? 544 : 300), r.w, r.h)) c.drawImage(*img, r.x, r.y, radius);
    else drawGeneratedArt(c, app.fonts, r, radius, seed, "", false);
}

namespace {

std::string count(size_t n) { return std::to_string(n) + (n == 1 ? " música" : " músicas"); }

class MusicScreen : public Screen {
public:
    using Screen::Screen;
    std::string title() const override { return "Música"; }
    std::string describe() const override
    {
        std::string s = "linha=" + std::to_string(row_) + " estantes=" + std::to_string(shelves_.size());
        for (const auto &x : shelves_) s += " [" + x.title + ":" + std::to_string(x.cards.size()) + "]";
        return s;
    }

    void onEnter() override
    {
        if (app.server.configured() && app.serverStatus.empty()) serverPending_ = true;
        enteredMs_ = app.now();
        asked_ = false;
        rebuild();
    }
    void update(float) override
    {
        if (serverPending_ && app.now() - enteredMs_ > 300) { serverPending_ = false; std::string e = app.loadServerMusic(); if (!e.empty()) app.toast("Servidor de música: " + e); rebuild(); app.dirty(); }
        if (!asked_ && app.now() - enteredMs_ > 400) { asked_ = true; app.hub->refresh(false); }   // passing over the menu costs nothing
        if (seen_ != app.hub->version) { rebuild(); app.dirty(); }
    }
    bool busy() const override { return app.hub->loading(); }

    bool handle(uint32_t p) override
    {
        if (p & BtnSquare) { app.togglePause(); return true; }
        if (p & BtnR1) { app.skip(+1); return true; }
        if (p & BtnL1) { app.skip(-1); return true; }
        if (p & BtnTriangle) { search(); return true; }
        if (p & BtnOptions) { app.hub->smartShuffle(); return true; }
        if (p & (BtnUp | BtnDown | BtnLeft | BtnRight)) moved_ = true;
        if (row_ < 0) {   // the round buttons
            const int n = int(pills().size());
            if (p & BtnLeft) { if (pill_ > 0) { pill_--; return true; } return false; }
            if (p & BtnRight) { if (pill_ + 1 < n) pill_++; return true; }
            if (p & BtnUp) return true;
            if (p & BtnDown) { if (!shelves_.empty()) row_ = 0; return true; }
            if (p & BtnCross) { press(pills()[size_t(std::min(pill_, n - 1))]); return true; }
            return false;
        }
        if (shelves_.empty()) { row_ = -1; return !(p & (BtnCircle | BtnL2 | BtnR2)); }
        Shelf &sh = shelves_[size_t(row_)];
        if (p & BtnUp) { row_--; return true; }
        if (p & BtnDown) { if (row_ + 1 < int(shelves_.size())) row_++; return true; }
        if (p & BtnLeft) { if (sh.col > 0) { sh.col--; return true; } return false; }
        if (p & BtnRight) { if (sh.col + 1 < int(sh.cards.size())) sh.col++; return true; }
        if (p & BtnCross) { openCard(sh, size_t(sh.col)); return true; }
        return false;
    }

    void draw(Canvas &c, Rect area) override
    {
        const int x0 = area.x + theme::Margin, top = 286;
        size_t own = 0;
        for (const auto &t : app.music.tracks()) if (!t.demo && !t.remote) own++;
        std::string sub = app.hub->loading() ? "Montando a sua página..." : own ? count(own) + " neste aparelho" : "Tudo do YouTube Music, na TV";
        drawSectionHeader(app, c, area, "Música", sub);
        int x = x0;
        const auto ps = pills();
        for (size_t i = 0; i < ps.size(); i++) {
            const int w = drawPill(app, c, x, 178, label(ps[i]), icon(ps[i]), i == 0, row_ < 0 && int(i) == pill_ && !app.sidebarFocused());
            app.hit(c, {x, 178, w, 64}, [this, i] { app.unfocusSidebar(); row_ = -1; pill_ = int(i); });
            x += w + 18;
        }
        Rect view{area.x, top - 24, area.w, area.bottom() - top + 24};
        c.pushClip(view);
        int first = std::max(0, row_), y = top;
        if (shelves_.empty()) {
            const std::string msg = app.hub->loading() ? "Um instante..." : app.hub->homeError.empty() ? "Aperte triângulo para buscar uma música, artista ou playlist." : "O YouTube Music não respondeu: " + app.hub->homeError;
            app.fonts.regular->draw(c, x0, y + 10, 26, app.fonts.regular->ellipsize(26, msg, area.w - 2 * theme::Margin), theme::TextSub());
        }
        for (int i = first; i < int(shelves_.size()) && y < area.bottom(); i++) { drawShelf(c, area, i, y); y += 60 + size(shelves_[size_t(i)]) + 100; }
        c.popClip();
    }

    Hints hints() const override
    {
        Hints h{{BtnCross, row_ < 0 ? "Abrir" : "Tocar"}, {BtnTriangle, "Buscar"}, {BtnOptions, "Aleatório"}};
        if (!app.queue.empty()) h.push_back({BtnTouchpad, "Tocando"});
        return h;
    }

private:
    struct Card { enum Kind { Song, MixOf, Page, List, Folder } kind; size_t ref = 0; catalog::Song song; ytcatalog::Card page; };
    struct Shelf { std::string title; std::vector<Card> cards; int col = 0; };
    enum Pill { Shuffle, Search, Playing, Stats };
    std::vector<Shelf> shelves_;
    int row_ = -1, pill_ = 0, seen_ = -1;
    bool moved_ = false, asked_ = false, serverPending_ = false;
    uint64_t enteredMs_ = 0;

    static int size(const Shelf &) { return 230; }

    std::vector<Pill> pills() const
    {
        std::vector<Pill> v{Shuffle, Search};
        if (!app.queue.empty()) v.push_back(Playing);
        v.push_back(Stats);
        return v;
    }
    std::string label(Pill p) const { return p == Shuffle ? "Aleatório do meu gosto" : p == Search ? "Buscar" : p == Playing ? "Tocando agora" : app.hub->statsUser.empty() ? "Ligar stats.fm" : "stats.fm ligado"; }
    static Icon icon(Pill p) { return p == Shuffle ? Icon::Shuffle : p == Search ? Icon::Search : p == Playing ? Icon::Play : Icon::Heart; }
    void press(Pill p)
    {
        if (p == Shuffle) app.hub->smartShuffle();
        else if (p == Search) search();
        else if (p == Playing) app.openNowPlaying();
        else stats();
    }

    void stats()
    {
        App *a = &app;
        auto ask = [a] {
            a->openKeyboard("Seu usuário do stats.fm", a->hub->statsUser, false, [a](const std::string &t) {
                a->toast("Lendo o seu stats.fm...");
                a->hub->linkStats(t, [a](const std::string &e) { if (e.empty()) a->toast("stats.fm ligado: " + std::to_string(a->hub->statsCount()) + " músicas lidas"); else a->modal("stats.fm", "Não deu: " + e + "."); });
            });
        };
        if (app.hub->statsUser.empty()) { ask(); return; }
        app.modal("stats.fm", "Ligado em \"" + app.hub->statsUser + "\". As mais ouvidas de lá entram nas suas recomendações.", {"Fechar", "Trocar", "Desligar"}, [a, ask](int k) { if (k == 1) ask(); if (k == 2) { a->hub->unlinkStats(); a->toast("stats.fm desligado"); } });
    }

    void search()
    {
        App *a = &app;
        app.openKeyboard("Buscar música, artista ou colar link de playlist", "", false, [a](const std::string &q) {
            if (q.empty()) return;
            SongPage s;
            const std::string list = ytcatalog::playlistIn(q);
            s.kind = list.empty() ? SongPage::Search : SongPage::Collection;
            s.id = list.empty() ? q : "VL" + list;
            s.page.title = list.empty() ? q : "Playlist";
            a->push(makeSongPage(*a, s));
        });
    }

    void openCard(Shelf &sh, size_t i)
    {
        const Card &cd = sh.cards[i];
        SongPage s;
        switch (cd.kind) {
        case Card::Song: {
            std::vector<catalog::Song> v;
            for (const auto &x : sh.cards) v.push_back(x.song);
            app.hub->play(v, i, sh.title);
            app.openNowPlaying();
            return;
        }
        case Card::MixOf: {
            const vibe::Mix &m = cd.ref < 1000 ? app.hub->mixes[cd.ref] : app.hub->recap[cd.ref - 1000];
            s.page.title = m.title; s.page.about = m.about; s.page.songs = m.songs;
            break;
        }
        case Card::Page:
            if (cd.page.kind == ytcatalog::Card::Song) { app.hub->playOne(cd.song); app.openNowPlaying(); return; }
            s.kind = cd.page.kind == ytcatalog::Card::Artist ? SongPage::Artist : SongPage::Collection;
            s.id = cd.page.id; s.params = cd.page.params; s.page.title = cd.page.title; s.page.subtitle = cd.page.subtitle; s.page.art = cd.page.art;
            break;
        case Card::List: s.kind = SongPage::Mine; s.playlist = cd.ref; s.page.title = app.hub->playlists[cd.ref].name; break;
        case Card::Folder: {
            const auto &pl = app.music.playlists()[cd.ref];
            s.page.title = pl.name;
            for (size_t t : pl.tracks) s.page.songs.push_back(app.hub->songOf(t));
            break;
        }
        }
        app.push(makeSongPage(app, s));
    }

    void rebuild()
    {
        seen_ = app.hub->version;
        const std::string at = row_ >= 0 && row_ < int(shelves_.size()) ? shelves_[size_t(row_)].title : "";
        std::vector<Shelf> out;
        auto put = [&](Shelf s) { if (s.cards.empty()) return; for (const auto &o : shelves_) if (o.title == s.title) s.col = std::min(o.col, int(s.cards.size()) - 1); out.push_back(std::move(s)); };
        auto songs = [&](const std::string &t, const std::vector<catalog::Song> &v, size_t max) { Shelf s{t, {}, 0}; for (const auto &x : v) if (s.cards.size() < max) s.cards.push_back({Card::Song, 0, x, {}}); put(std::move(s)); };
        const MusicHub &h = *app.hub;
        Shelf mixes{"Feitas para você", {}, 0};
        for (size_t i = 0; i < h.recap.size(); i++) mixes.cards.push_back({Card::MixOf, 1000 + i, {}, {}});
        for (size_t i = 0; i < h.mixes.size(); i++) mixes.cards.push_back({Card::MixOf, i, {}, {}});
        put(std::move(mixes));
        songs("Tocadas há pouco", h.recent(), 20);
        for (const auto &m : h.mixes) if (m.id == "novas") songs("Sugestões de hoje", m.songs, 20);
        Shelf mine{"Suas playlists", {}, 0};
        for (size_t i = 0; i < h.playlists.size(); i++) mine.cards.push_back({Card::List, i, {}, {}});
        put(std::move(mine));
        Shelf folders{"Neste aparelho", {}, 0};
        for (size_t i = 0; i < app.music.playlists().size(); i++) folders.cards.push_back({Card::Folder, i, {}, {}});
        put(std::move(folders));
        auto cards = [&](const std::string &t, const std::vector<ytcatalog::Card> &v) {
            Shelf s{t, {}, 0};
            for (const auto &k : v) { Card cd{Card::Page, 0, {}, k}; if (k.kind == ytcatalog::Card::Song) { cd.song.url = "ytmusic:" + k.id; cd.song.title = k.title; cd.song.artist = k.subtitle; cd.song.art = k.art; } s.cards.push_back(std::move(cd)); }
            put(std::move(s));
        };
        cards("Com seus artistas", h.ready);
        for (const auto &s : h.home) cards(s.title, s.cards);
        shelves_ = std::move(out);
        if (!moved_) row_ = -1;
        else if (row_ >= 0) { row_ = shelves_.empty() ? -1 : std::min(row_, int(shelves_.size()) - 1); for (size_t i = 0; i < shelves_.size(); i++) if (shelves_[i].title == at) row_ = int(i); }
    }

    void drawShelf(Canvas &c, Rect area, int i, int y)
    {
        Shelf &sh = shelves_[size_t(i)];
        const int s = size(sh), step = s + 28, x0 = area.x + theme::Margin, fit = std::max(1, (area.w - 2 * theme::Margin + 28) / step);
        app.fonts.bold->draw(c, x0, y, 32, app.fonts.bold->ellipsize(32, sh.title, area.w - 2 * theme::Margin), theme::Title());
        const int first = std::max(0, sh.col - fit + 1);
        for (int k = first; k < int(sh.cards.size()) && x0 + (k - first) * step < area.right(); k++) {
            const Card &cd = sh.cards[size_t(k)];
            const Rect r{x0 + (k - first) * step, y + 56, s, s};
            std::string name, line, art, seed;
            bool round = false;
            if (cd.kind == Card::Song) { name = cd.song.title; line = cd.song.artist; art = cd.song.art; }
            else if (cd.kind == Card::MixOf) { const vibe::Mix &m = cd.ref < 1000 ? app.hub->mixes[cd.ref] : app.hub->recap[cd.ref - 1000]; name = m.title; line = m.about; for (const auto &x : m.songs) if (!x.art.empty()) { art = x.art; break; } }
            else if (cd.kind == Card::Page) { name = cd.page.title; line = cd.page.subtitle; art = cd.page.art; round = cd.page.kind == ytcatalog::Card::Artist; }
            else if (cd.kind == Card::List) { const auto &p = app.hub->playlists[cd.ref]; name = p.name; line = count(p.songs.size()); for (const auto &x : p.songs) if (!x.art.empty()) { art = x.art; break; } }
            else { const auto &p = app.music.playlists()[cd.ref]; name = p.name; line = count(p.tracks.size()); }
            const bool f = i == row_ && k == sh.col && !app.sidebarFocused();
            const int radius = round ? s / 2 : 16;
            if (f) drawFocusRing(c, r, radius);
            drawCover(app, c, r, radius, art, name);
            app.hit(c, r, [this, i, k] { app.unfocusSidebar(); row_ = i; shelves_[size_t(i)].col = k; });
            app.fonts.bold->draw(c, r.x + 2, r.bottom() + 12, 23, app.fonts.bold->ellipsize(23, name, s - 4), f ? theme::now.Moon : theme::Text());
            if (!line.empty()) app.fonts.regular->draw(c, r.x + 2, r.bottom() + 42, 20, app.fonts.regular->ellipsize(20, line, s - 4), theme::TextSub());
        }
    }
};

}  // namespace

std::unique_ptr<Screen> makeMusic(App &a) { return std::unique_ptr<Screen>(new MusicScreen(a)); }

}  // namespace ml
