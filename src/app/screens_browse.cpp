// Início, Filmes and Séries: a large featured title (its picture inside a moon) over rows of cards.
// Nothing here moves by itself or slides: a press redraws the screen once (the PS4 draws by CPU).
#include <algorithm>
#include <cctype>

#include "addons/free_cinema.hpp"
#include "app/app.hpp"
#include "app/catalog_loader.hpp"
#include "app/demo_data.hpp"
#include "app/multi_fetch.hpp"
#include "ui/theme.hpp"

namespace ml {

using namespace ui;

void drawSectionHeader(App &app, Canvas &c, Rect area, const std::string &title, const std::string &subtitle)
{
    app.fonts.bold->draw(c, area.x + theme::Margin, 50, 56, title, theme::Title());
    if (!subtitle.empty()) app.fonts.regular->draw(c, area.x + theme::Margin, 122, 24, subtitle, theme::TextSub());
}

void drawSearchBox(App &app, Canvas &c, Rect area, const std::string &text, uint32_t button)
{
    if (!app.desktop()) return;   // with a controller the hint bar already says which button searches
    Rect r{area.x + 520, 46, 420, 58};
    c.fillRoundRect(r.x, r.y, r.w, r.h, r.h / 2, theme::BgSurface());
    drawIcon(c, Icon::Search, float(r.x + 36), float(r.y + r.h / 2), 24, theme::Text());
    app.fonts.regular->draw(c, r.x + 66, r.y + (r.h - app.fonts.regular->lineHeight(22)) / 2, 22, app.fonts.regular->ellipsize(22, text, r.w - 90), theme::TextSub());
    app.hit(c, r, [&app] { app.unfocusSidebar(); }, button);
}

int drawPill(App &app, Canvas &c, int x, int y, const std::string &label, Icon icon, bool primary, bool focused)
{
    const int h = 64, px = 26;
    int w = app.fonts.bold->measure(px, label) + 104;
    Color bg = primary ? theme::now.Moon : theme::now.Plate2, fg = primary ? theme::now.Deep : theme::now.Moon;
    if (focused) drawFocusRing(c, {x, y, w, h}, h / 2);
    c.fillRoundRect(x, y, w, h, h / 2, bg);
    drawIcon(c, icon, float(x + 42), float(y + h / 2), 24, fg);
    app.fonts.bold->draw(c, x + 70, y + (h - app.fonts.bold->lineHeight(px)) / 2, px, label, fg);
    return w;
}

int drawChip(App &app, Canvas &c, int x, int y, const std::string &label, bool on, bool focused)
{
    const int h = 48, px = 23;
    int w = app.fonts.bold->measure(px, label) + 48;
    if (focused) drawFocusRing(c, {x, y, w, h}, h / 2);
    c.fillRoundRect(x, y, w, h, h / 2, on ? theme::now.Amber : theme::now.Plate);
    app.fonts.bold->draw(c, x + 24, y + (h - app.fonts.bold->lineHeight(px)) / 2, px, label, on ? theme::AccentText() : theme::TextSub());
    return w;
}

std::string genreName(const std::string &g)
{
    const char *map[][2] = {{"Action", "Ação"}, {"Adventure", "Aventura"}, {"Animation", "Animação"}, {"Biography", "Biografia"}, {"Comedy", "Comédia"},
                            {"Documentary", "Documentário"}, {"Family", "Família"}, {"Fantasy", "Fantasia"}, {"History", "História"}, {"Horror", "Terror"},
                            {"Mystery", "Mistério"}, {"Sci-Fi", "Ficção científica"}, {"Sport", "Esporte"}, {"Thriller", "Suspense"}, {"War", "Guerra"},
                            {"Western", "Faroeste"}, {"Music", "Musical"}, {"Reality-TV", "Reality show"}, {"Talk-Show", "Entrevistas"}, {"Game-Show", "Competição"}};
    for (auto &m : map) if (g == m[0]) return m[1];
    return g;
}

// Cinemeta titles (IMDb ids) have a wide picture next to the poster.
std::string backdropOf(const std::string &id)
{
    return id.compare(0, 2, "tt") == 0 ? "https://images.metahub.space/background/medium/" + id.substr(0, id.find(':')) + "/img" : "";
}

void drawPosterCard(App &app, Canvas &c, Rect r, const std::string &seed, const std::string &title,
                    const std::string &subtitle, bool focused, double progress, const std::string &posterUrl,
                    const std::string &badge)
{
    if (focused) drawFocusRing(c, r, theme::Radius);
    if (const Image *img = app.images.get(posterUrl, r.w, r.h)) c.drawImage(*img, r.x, r.y, theme::Radius);
    else drawGeneratedArt(c, app.fonts, r, theme::Radius, seed, title, true);
    if (progress >= 0) drawProgress(c, r.x + 14, r.bottom() - 20, r.w - 28, 8, progress, theme::now.Amber, rgba(255, 255, 255, 90));
    if (!badge.empty()) {
        int bw = app.fonts.bold->measure(18, badge) + 28;
        c.fillRoundRect(r.x + 12, r.y + 12, bw, 32, 16, theme::Ink);
        app.fonts.bold->draw(c, r.x + 26, r.y + 12 + (32 - app.fonts.bold->lineHeight(18)) / 2, 18, badge, theme::Paper);
    }
    app.fonts.bold->draw(c, r.x + 2, r.bottom() + 12, 22, app.fonts.bold->ellipsize(22, title, r.w - 4), focused ? theme::now.Moon : theme::Text());
    if (!subtitle.empty()) app.fonts.regular->draw(c, r.x + 2, r.bottom() + 40, 20, app.fonts.regular->ellipsize(20, subtitle, r.w - 4), theme::TextSub());
}

namespace {

std::string lower(std::string s)
{
    for (auto &ch : s) ch = char(std::tolower(static_cast<unsigned char>(ch)));
    return s;
}

class BrowseScreen : public Screen {
public:
    BrowseScreen(App &a, std::string type)
        : Screen(a), type_(std::move(type)), loader_(new CatalogLoader(a.platform, a.platform.http())) {}
    std::string title() const override { return home() ? "Início" : type_ == "movie" ? "Filmes" : "Séries"; }

    void onEnter() override
    {
        if (!loaded_ || seenVersion_ != app.sourcesVersion) reload();
        else refreshLibraryRows();
    }

    // One tab per source: only the selected source's catalogs are listed and loaded, so a screen
    // never asks every source for everything at once. Início mixes a few rows and has no tabs.
    void reload()
    {
        loaded_ = true;
        seenVersion_ = app.sourcesVersion;
        std::string keep = tab_ < int(tabs_.size()) ? tabs_[size_t(tab_)].name : "";
        tabs_.clear();
        if (!home()) {
            if (app.videoDemo()) tabs_.push_back({"Demonstração", -1});
            for (const auto &ref : app.sources.browsableCatalogs(type_)) {
                int src = int(ref.source);
                if (std::none_of(tabs_.begin(), tabs_.end(), [&](const Tab &t) { return t.source == src; }))
                    tabs_.push_back({app.sources.sources()[ref.source].manifest.name, src});
            }
        }
        tab_ = 0;
        for (size_t i = 0; i < tabs_.size(); i++) if (tabs_[i].name == keep) tab_ = int(i);
        buildRows();
    }

    bool handle(uint32_t p) override
    {
        if (p & BtnTriangle) {
            app.openKeyboard(home() ? "Buscar filmes e séries" : type_ == "movie" ? "Buscar filmes" : "Buscar séries", query_, false,
                             [this](const std::string &q) { search(q); });
            return true;
        }
        if (searching()) {
            if (p & (BtnCircle | BtnSquare)) { search(""); return true; }
        } else if ((p & (BtnL1 | BtnR1)) && tabs_.size() > 1) {
            selectTab(tab_ + ((p & BtnR1) ? 1 : -1));
            return true;
        }
        if (focus_ == Focus::Hero) {
            if (p & BtnLeft) { if (pick_ == 0) return false; pick_--; return true; }
            if (p & BtnRight) { if (pick_ + 1 < int(picks().size())) pick_++; return true; }
            if (p & BtnDown) { focus_ = tabs_.size() > 1 ? Focus::Tabs : Focus::Rows; return true; }
            if ((p & BtnCross) && !picks().empty()) { openTitle(picks()[size_t(pick_)]); return true; }
            return p & BtnUp;
        }
        if (focus_ == Focus::Tabs) {
            if (p & BtnLeft) { if (tab_ == 0) return false; selectTab(tab_ - 1); focus_ = Focus::Tabs; return true; }
            if (p & BtnRight) { if (tab_ + 1 < int(tabs_.size())) { selectTab(tab_ + 1); focus_ = Focus::Tabs; } return true; }
            if (p & (BtnDown | BtnCross)) { focus_ = Focus::Rows; return true; }
            if (p & BtnUp) { if (!picks().empty()) focus_ = Focus::Hero; return true; }
            return false;
        }
        if (rows_.empty()) {
            if ((p & BtnUp) && tabs_.size() > 1) { focus_ = Focus::Tabs; return true; }
            if ((p & BtnCross) && app.sources.sources().empty() && !app.videoDemo()) { app.push(makeSources(app)); return true; }
            return false;
        }
        Row &r = rows_[size_t(row_)];
        int n = int(r.count());
        if (p & BtnUp) {
            if (row_ > 0) { row_--; requestNear(); }
            else if (!searching()) focus_ = tabs_.size() > 1 ? Focus::Tabs : !picks().empty() ? Focus::Hero : Focus::Rows;
            return true;
        }
        if (p & BtnDown) { if (row_ + 1 < int(rows_.size())) { row_++; requestNear(); } return true; }
        if (p & BtnLeft) { if (r.sel == 0) return false; r.sel--; return true; }
        if (p & BtnRight) { if (r.sel + 1 < n) r.sel++; return true; }
        if ((p & BtnCross) && n > 0) {
            if (r.kind == Row::Songs) { app.hub->from = r.title; app.playTracks(r.tracks, size_t(r.sel)); app.openNowPlaying(); }
            else openTitle(r.items[size_t(r.sel)]);
            return true;
        }
        if ((p & BtnCross) && r.state == Row::Failed) {   // try a failed row again
            r.state = Row::Idle;
            requestNear();
            return true;
        }
        return false;
    }

    void update(float) override
    {
        for (auto &res : loader_->take())
            for (size_t i = 0; i < rows_.size(); i++) {
                Row &r = rows_[i];
                if (r.ticket != res.ticket || r.state != Row::Loading) continue;
                r.items = std::move(res.metas);
                r.error = res.error;
                r.state = res.error.empty() ? Row::Done : Row::Failed;
                if (r.state == Row::Done && r.items.empty() && int(i) != row_) {   // nothing in it: no empty shelf
                    rows_.erase(rows_.begin() + long(i));
                    if (row_ > int(i)) row_--;
                }
                requestNear();
                app.dirty();
                break;
            }
        if (searchFetch_) pollSearch();
    }
    bool busy() const override
    {
        if (searchFetch_) return true;
        for (const auto &r : rows_) if (r.state == Row::Loading) return true;
        return false;
    }

    void draw(Canvas &c, Rect area) override
    {
        const int x0 = area.x + theme::Margin;
        const bool hero = !searching() && (busy() || !picks().empty());
        int top = 176;                                   // where the rows start on the unscrolled page
        if (hero) top = tabs_.size() > 1 ? kHeroH + 96 : kHeroH + 36;
        int scroll = 0;
        if (focus_ == Focus::Rows && row_ > 0) {
            for (int i = 0; i < row_; i++) scroll += rowH(rows_[size_t(i)]);
            scroll += top - 44;
        }
        if (hero) {
            if (scroll < kHeroH) drawHero(c, area, -scroll);
        } else if (scroll < 170) {
            c.pushClip({area.x, 0, area.w, area.h});
            Rect moved = area;
            std::string sub = searching() ? (searchFetch_ ? "Procurando nas suas fontes..." : "") : "";
            app.fonts.bold->draw(c, moved.x + theme::Margin, 50 - scroll, 56, searching() ? "Busca: " + query_ : title(), theme::Title());
            app.fonts.regular->draw(c, moved.x + theme::Margin, 122 - scroll, 24, sub, theme::TextSub());
            c.popClip();
        }
        if (!searching() && tabs_.size() > 1) {
            int ty = (hero ? kHeroH + 24 : 176) - scroll;
            if (!hero) top = 250;
            if (ty > -60) drawTabs(c, area, ty);
        }
        if (rows_.empty()) {
            if (searching()) { if (!searchFetch_) app.fonts.regular->draw(c, x0, top, 28, "Nada encontrado. Aperte triângulo para tentar outro nome.", theme::TextSub()); return; }
            bool none = app.sources.sources().empty();
            app.fonts.regular->draw(c, x0, top + 10, 28, none ? "Nenhuma fonte ainda. Aperte X para adicionar uma." : "Esta fonte não tem catálogo aqui.", theme::TextSub());
            return;
        }
        int y = top - scroll;
        for (size_t i = 0; i < rows_.size(); i++) {
            const int h = rowH(rows_[i]);
            if (y >= area.bottom()) break;
            if (y + h > 0) drawRow(c, area, i, y);
            y += h;
        }
    }

    Hints hints() const override
    {
        if (searching()) return {{BtnCross, "Abrir"}, {BtnTriangle, "Buscar de novo"}, {BtnCircle, "Fechar busca"}};
        Hints h{{BtnCross, focus_ == Focus::Rows && row_ < int(rows_.size()) && rows_[size_t(row_)].kind == Row::Songs ? "Tocar" : "Abrir"}, {BtnTriangle, "Buscar"}};
        if (focus_ == Focus::Hero && picks().size() > 1) h.push_back({BtnLeft | BtnRight, "Outro destaque"});
        if (tabs_.size() > 1) h.push_back({BtnL1 | BtnR1, "Trocar de fonte"});
        return h;
    }

    std::string describe() const override
    {
        return "aba=" + (tabs_.empty() ? std::string("-") : tabs_[size_t(tab_)].name) + " abas=" + std::to_string(tabs_.size()) +
               " linhas=" + std::to_string(rows_.size()) + (focus_ == Focus::Tabs ? " foco=abas" : focus_ == Focus::Hero ? " foco=destaque" : "");
    }

private:
    static constexpr int kHeroH = 500;
    enum class Focus { Hero, Tabs, Rows };
    struct Tab {
        std::string name;
        int source;   // index in the source list; -1 = demonstration
    };
    struct Row {
        enum State { Idle, Loading, Done, Failed } state = Idle;
        enum Kind { Titles, Continue, Favorites, Songs } kind = Titles;
        std::string title, sub, url, error, type;
        UrlPolicy policy;
        std::vector<addon::MetaPreview> items;
        std::vector<LibraryItem> seen;     // Continue: same order as items
        std::vector<size_t> tracks;        // Songs: indexes into the music library
        int ticket = 0, sel = 0;
        size_t count() const { return kind == Songs ? tracks.size() : items.size(); }
    };
    std::string type_;   // movie | series | "" = Início
    std::unique_ptr<CatalogLoader> loader_;
    std::vector<Tab> tabs_;
    std::vector<Row> rows_, saved_;        // saved_: the page behind a search
    int tab_ = 0, row_ = 0, pick_ = 0, savedRow_ = 0, seenVersion_ = -1;
    Focus focus_ = Focus::Rows;
    bool loaded_ = false;
    std::string query_;
    std::shared_ptr<MultiFetch> searchFetch_;
    std::vector<std::string> searchTypes_;   // type asked in each request of searchFetch_
    std::vector<char> searchSeen_;

    bool home() const { return type_.empty(); }
    bool searching() const { return !query_.empty(); }

    static Rect cardSize(const Row &r)
    {
        if (r.kind == Row::Continue) return {0, 0, 356, 200};
        if (r.kind == Row::Songs) return {0, 0, 212, 212};
        return {0, 0, 204, 306};
    }
    static int rowH(const Row &r) { return cardSize(r).h + 150; }

    // The titles shown big: the first list that has pictures.
    const std::vector<addon::MetaPreview> &picks() const
    {
        static const std::vector<addon::MetaPreview> *none = nullptr;
        for (const auto &r : rows_) if (r.kind == Row::Titles && r.state == Row::Done && !r.items.empty()) return r.items.size() > 6 ? cut(r.items) : r.items;
        if (!none) none = new std::vector<addon::MetaPreview>();
        return *none;
    }
    const std::vector<addon::MetaPreview> &cut(const std::vector<addon::MetaPreview> &all) const
    {
        if (cut_.empty() || cut_[0].id != all[0].id) cut_.assign(all.begin(), all.begin() + 6);
        return cut_;
    }
    mutable std::vector<addon::MetaPreview> cut_;

    void openTitle(const addon::MetaPreview &m) { app.push(makeDetail(app, m.type.empty() ? (home() ? "movie" : type_) : m.type, m.id, m.name)); }

    static addon::MetaPreview toPreview(const LibraryItem &it)
    {
        addon::MetaPreview m;
        m.id = it.id;
        m.type = it.type;
        m.name = it.name;
        m.poster = it.poster;
        return m;
    }

    std::vector<Row> libraryRows() const
    {
        std::vector<Row> out;
        Row cont, fav, songs;
        for (const auto &it : app.library.continueWatching())
            if (home() || it.type == type_) { cont.items.push_back(toPreview(it)); cont.seen.push_back(it); }
        for (const auto &it : app.library.favorites())
            if (home() ? it.type == "movie" || it.type == "series" : it.type == type_) fav.items.push_back(toPreview(it));
        cont.title = "Continuar de onde parou";
        cont.kind = Row::Continue;
        fav.title = "Favoritos";
        fav.kind = Row::Favorites;
        cont.state = fav.state = songs.state = Row::Done;
        if (!cont.items.empty()) out.push_back(std::move(cont));
        if (!home() && !fav.items.empty()) out.push_back(std::move(fav));
        if (home()) {
            songs.title = "Suas músicas";
            songs.kind = Row::Songs;
            const auto &all = app.music.tracks();
            for (size_t i = 0; i < all.size() && songs.tracks.size() < 30; i++) if (!all[i].demo && all[i].url.empty()) songs.tracks.push_back(i);
            const auto again = app.hub->recent();
            if (!again.empty()) {
                songs.title = "Tocadas há pouco";
                songs.tracks.clear();
                for (const auto &x : again) { size_t t = app.hub->trackOf(x); if (t != size_t(-1)) songs.tracks.push_back(t); }
            }
            if (!songs.tracks.empty()) out.push_back(std::move(songs));
        }
        return out;
    }

    // Music comes after the first lists of films and series.
    void placeLibraryRows()
    {
        std::vector<Row> lib = libraryRows();
        size_t top = 0;
        for (auto &r : lib) {
            size_t at = r.kind == Row::Songs ? std::min(rows_.size(), top + 2) : top++;
            rows_.insert(rows_.begin() + long(at), std::move(r));
        }
    }

    // Coming back from a title: "Continuar" and "Favoritos" may have changed, the rest stays as it was.
    void refreshLibraryRows()
    {
        if (searching()) return;
        const std::string at = row_ < int(rows_.size()) ? rows_[size_t(row_)].title : "";
        const int sel = row_ < int(rows_.size()) ? rows_[size_t(row_)].sel : 0;
        rows_.erase(std::remove_if(rows_.begin(), rows_.end(), [](const Row &r) { return r.kind != Row::Titles; }), rows_.end());
        placeLibraryRows();
        row_ = 0;
        for (size_t i = 0; i < rows_.size(); i++)
            if (rows_[i].title == at) { row_ = int(i); rows_[i].sel = std::min(sel, std::max(0, int(rows_[i].count()) - 1)); }
    }

    void addCatalogRow(const CatalogRef &ref, const std::string &title, const std::string &genre = "")
    {
        Row r;
        r.title = title;
        r.type = ref.decl->type;
        if (!genre.empty()) r.url = app.sources.catalogUrl(ref, {{"genre", genre}}, &r.policy);
        else r.url = app.sources.catalogUrl(ref, {}, &r.policy);
        if (!r.url.empty()) rows_.push_back(std::move(r));
    }

    void addDemoRows()
    {
        for (const char *t : {"movie", "series"}) {
            if (!home() && type_ != t) continue;
            std::vector<addon::MetaPreview> demo = type_ == "series" || std::string(t) == "series" ? demo::series() : demo::movies();
            Row all;
            all.title = home() ? (std::string(t) == "movie" ? "Filmes" : "Séries") : "Destaques";
            all.items = demo;
            all.state = Row::Done;
            rows_.push_back(all);
            if (home()) continue;
            for (const auto &m : demo)
                for (const auto &g : m.genres) {
                    auto it = std::find_if(rows_.begin(), rows_.end(), [&](const Row &r) { return r.title == g; });
                    if (it == rows_.end()) {
                        Row r;
                        r.title = g;
                        r.state = Row::Done;
                        rows_.push_back(r);
                        it = rows_.end() - 1;
                    }
                    it->items.push_back(m);
                }
        }
    }

    void buildRows()
    {
        loader_->cancelAll();
        cut_.clear();
        query_.clear();
        searchFetch_.reset();
        row_ = pick_ = 0;
        focus_ = Focus::Rows;
        rows_.clear();
        if (home()) {
            if (app.videoDemo()) { addDemoRows(); placeLibraryRows(); return; }
            // two rows per source and type: enough to choose from, little to load
            std::vector<std::string> count;
            for (const auto &ref : app.sources.browsableCatalogs()) {
                if (ref.decl->type != "movie" && ref.decl->type != "series") continue;
                std::string key = std::to_string(ref.source) + ref.decl->type;
                if (std::count(count.begin(), count.end(), key) >= 2 || rows_.size() >= 14) continue;
                count.push_back(key);
                addCatalogRow(ref, rowName(*ref.decl) + (ref.decl->type == "movie" ? " em filmes" : " em séries"));
            }
            placeLibraryRows();
            requestNear();
            return;
        }
        placeLibraryRows();
        if (tabs_.empty()) return;
        const Tab &tab = tabs_[size_t(tab_)];
        if (tab.source < 0) { addDemoRows(); return; }
        bool genreDone = false;
        std::vector<std::pair<CatalogRef, std::string>> genres;
        for (const auto &ref : app.sources.browsableCatalogs(type_)) {
            if (int(ref.source) != tab.source) continue;
            addCatalogRow(ref, rowName(*ref.decl));
            if (genreDone) continue;   // genre rows from the first catalog that offers a genre filter
            for (const auto &ex : ref.decl->extra) {
                if (ex.name != "genre" || ex.options.empty()) continue;
                genreDone = true;
                for (size_t i = 0; i < ex.options.size() && i < 24; i++) genres.push_back({ref, ex.options[i]});
                break;
            }
        }
        for (const auto &g : genres) addCatalogRow(g.first, genreName(g.second), g.second);
        requestNear();
    }

    static std::string rowName(const addon::CatalogDecl &d)
    {
        const std::string n = d.name.empty() ? d.id : d.name;
        const char *map[][2] = {{"Popular", "Em alta"}, {"New", "Lançamentos"}, {"Featured", "Destaques"}, {"Calendar videos", "Calendário"}, {"Last videos", "Últimos episódios"}};
        for (auto &m : map) if (n == m[0]) return m[1];
        return n;
    }
    void selectTab(int t)
    {
        if (tabs_.empty()) return;
        int n = int(tabs_.size());
        tab_ = ((t % n) + n) % n;
        buildRows();
    }

    void requestNear()
    {
        int from = std::max(0, row_ - 1), to = std::min(int(rows_.size()) - 1, row_ + 3);
        for (int i = from; i <= to; i++) {
            Row &r = rows_[size_t(i)];
            if (r.state != Row::Idle) continue;
            r.ticket = loader_->request(r.url, r.policy);
            r.state = r.ticket ? Row::Loading : Row::Failed;
            if (!r.ticket) r.error = "sem rede";
        }
    }

    // Asks every source that can search, in the background; results come in as they arrive.
    void search(const std::string &q)
    {
        if (!searching()) { saved_ = std::move(rows_); savedRow_ = row_; }
        searchFetch_.reset();
        query_ = q;
        row_ = 0;
        focus_ = Focus::Rows;
        rows_.clear();
        if (q.empty()) { rows_ = std::move(saved_); row_ = std::min(savedRow_, std::max(0, int(rows_.size()) - 1)); return; }
        for (const char *t : {"movie", "series"}) {
            if (!home() && type_ != t) continue;
            Row r;
            r.title = std::string(t) == "movie" ? "Filmes" : "Séries";
            r.type = t;
            r.state = Row::Done;
            for (const auto &row : saved_)   // what is already loaded
                for (const auto &m : row.items)
                    if ((m.type.empty() ? type_ : m.type) == t && lower(m.name).find(lower(q)) != std::string::npos) addUnique(r, m);
            if (!r.items.empty()) rows_.push_back(std::move(r));
        }
        std::vector<MultiFetch::Item> items;
        searchTypes_.clear();
        const auto &src = app.sources.sources();
        for (size_t s = 0; s < src.size(); s++) {
            if (!src[s].enabled) continue;
            for (const auto &cat : src[s].manifest.catalogs) {
                if ((cat.type != "movie" && cat.type != "series") || (!home() && cat.type != type_) || !cat.supportsExtra("search") || items.size() >= 8) continue;
                UrlPolicy pol;
                std::string url = app.sources.catalogUrl({s, &cat}, {{"search", q}}, &pol);
                if (url.empty()) continue;
                items.push_back({src[s].manifest.name, url, pol, 20000});
                searchTypes_.push_back(cat.type);
            }
        }
        searchSeen_.assign(items.size(), 0);
        if (!items.empty()) searchFetch_ = MultiFetch::start(app.platform, std::move(items));
    }

    static void addUnique(Row &r, const addon::MetaPreview &m)
    {
        if (std::none_of(r.items.begin(), r.items.end(), [&](const addon::MetaPreview &x) { return x.id == m.id; })) r.items.push_back(m);
    }

    void pollSearch()
    {
        bool pending = false;
        for (size_t i = 0; i < searchSeen_.size(); i++) {
            if (searchSeen_[i]) continue;
            Json j;
            std::string e;
            MultiFetch::State st = searchFetch_->poll(i, &j, &e, nullptr);
            if (st == MultiFetch::State::Pending) { pending = true; continue; }
            searchSeen_[i] = 1;
            std::vector<addon::MetaPreview> found;
            if (st != MultiFetch::State::Done || !addon::parseCatalog(j, found).ok() || found.empty()) continue;
            auto it = std::find_if(rows_.begin(), rows_.end(), [&](const Row &r) { return r.type == searchTypes_[i]; });
            if (it == rows_.end()) {
                Row r;
                r.type = searchTypes_[i];
                r.title = r.type == "movie" ? "Filmes" : "Séries";
                r.state = Row::Done;
                rows_.push_back(std::move(r));
                it = rows_.end() - 1;
            }
            for (const auto &m : found) if (it->items.size() < 60) addUnique(*it, m);
        }
        if (!pending) searchFetch_.reset();
        app.dirty();
    }

    // ---------------------------------------------------------------- drawing
    void drawHero(Canvas &c, Rect area, int y)
    {
        const int artW = 1050, ax = theme::W - artW, x = area.x + theme::Margin, textW = ax - x + 60;
        if (picks().empty()) {
            app.fonts.bold->draw(c, x, y + 190, 56, title(), theme::Title());
            app.fonts.regular->draw(c, x, y + 270, 26, "Carregando...", theme::TextSub());
            c.fillCircle(float(ax + kHeroH / 2), float(y + kHeroH / 2), kHeroH / 2.0f, theme::now.Deep);
            c.fillRect(ax + kHeroH / 2, y, artW - kHeroH / 2, kHeroH, theme::now.Deep);
            return;
        }
        if (pick_ >= int(picks().size())) pick_ = 0;
        const addon::MetaPreview &m = picks()[size_t(pick_)];
        const Image *img = app.images.get(backdropOf(m.id), artW, kHeroH);
        c.fillCircle(float(ax + kHeroH / 2 - 10), float(y + kHeroH / 2), kHeroH / 2.0f, theme::isLight ? theme::now.Amber : theme::Paper);
        if (img) c.drawImageMoon(*img, ax, y);
        else {
            c.fillCircle(float(ax + kHeroH / 2), float(y + kHeroH / 2), kHeroH / 2.0f, theme::now.Plate);
            c.fillRect(ax + kHeroH / 2, y, artW - kHeroH / 2, kHeroH, theme::now.Plate);
            Rect p{ax + artW / 2 - 60, y + 60, 254, 380};
            if (const Image *po = app.images.get(m.poster, p.w, p.h)) c.drawImage(*po, p.x, p.y, theme::Radius);
        }
        auto name = app.fonts.bold->wrap(64, m.name, textW - 60, 2);
        std::string line;
        auto add = [&](const std::string &s) { if (!s.empty()) line += (line.empty() ? "" : "    ") + s; };
        add(m.imdbRating.empty() ? "" : "Nota " + m.imdbRating);
        add(m.releaseInfo);
        std::string gen;
        for (size_t i = 0; i < m.genres.size() && i < 3; i++) gen += (i ? ", " : "") + genreName(m.genres[i]);
        auto about = app.fonts.regular->wrap(24, m.description, textW - 110, name.size() > 1 ? 3 : 4);
        int h = int(name.size()) * 68 + 44 + (gen.empty() ? 0 : 34) + int(about.size()) * 34 + 30 + 64;
        int ty = y + std::max(36, (kHeroH - h) / 2);
        for (const auto &l : name) { app.fonts.bold->draw(c, x, ty, 64, l, theme::Title()); ty += 68; }
        ty += 6;
        app.fonts.bold->draw(c, x, ty, 24, line, theme::now.Amber);
        ty += 38;
        if (!gen.empty()) { app.fonts.regular->draw(c, x, ty, 23, gen, theme::TextSub()); ty += 38; }
        for (const auto &l : about) { app.fonts.regular->draw(c, x, ty, 24, l, theme::Text()); ty += 34; }
        ty += 22;
        bool foc = focus_ == Focus::Hero && !app.sidebarFocused();
        app.hit(c, {x, ty, 240, 64}, [this] { app.unfocusSidebar(); focus_ = Focus::Hero; });
        int w = drawPill(app, c, x, ty, "Ver agora", Icon::Play, true, foc);
        for (size_t i = 0; i < picks().size() && picks().size() > 1; i++)
            c.fillCircle(float(x + w + 48 + int(i) * 26), float(ty + 32), int(i) == pick_ ? 8.0f : 5.0f, int(i) == pick_ ? theme::now.Moon : theme::Border());
    }

    void drawTabs(Canvas &c, Rect area, int y)
    {
        int x = area.x + theme::Margin;
        const int right = area.right() - theme::Margin;
        // keep the selected one visible: start later when the names do not fit
        size_t from = 0;
        for (;; from++) {
            int w = 0;
            for (size_t i = from; i <= size_t(tab_); i++) w += app.fonts.bold->measure(23, name(i)) + 62;
            if (x + w <= right || from >= size_t(tab_)) break;
        }
        for (size_t i = from; i < tabs_.size(); i++) {
            if (x + app.fonts.bold->measure(23, name(i)) + 48 > right) break;
            app.hit(c, {x, y, app.fonts.bold->measure(23, name(i)) + 48, 48}, [this, i] { app.unfocusSidebar(); selectTab(int(i)); }, 0);
            x += drawChip(app, c, x, y, name(i), int(i) == tab_, int(i) == tab_ && focus_ == Focus::Tabs && !app.sidebarFocused()) + 14;
        }
    }
    std::string name(size_t i) { return app.fonts.bold->ellipsize(23, tabs_[i].name, 360); }

    void drawRow(Canvas &c, Rect area, size_t i, int y)
    {
        const Row &r = rows_[i];
        const bool focusRow = int(i) == row_ && focus_ == Focus::Rows && !app.sidebarFocused();
        const int x0 = area.x + theme::Margin;
        const Rect cs = cardSize(r);
        app.fonts.bold->draw(c, x0, y, 34, r.title, theme::Title());
        const int cy = y + 54;
        if (r.state == Row::Loading || r.state == Row::Idle) {
            for (int k = 0; x0 + k * (cs.w + 24) < area.right(); k++) c.fillRoundRect(x0 + k * (cs.w + 24), cy, cs.w, cs.h, theme::Radius, theme::now.Deep);
            return;
        }
        if (!r.count()) {
            std::string msg = r.state == Row::Failed ? "Não carregou: " + r.error + (focusRow ? ". Aperte X para tentar de novo." : "") : "Lista vazia";
            app.fonts.regular->draw(c, x0, cy + 20, 24, app.fonts.regular->ellipsize(24, msg, area.w - 2 * theme::Margin), focusRow ? theme::Text() : theme::TextSub());
            return;
        }
        const int step = cs.w + 24, fit = std::max(1, (area.w - theme::Margin) / step);
        const int first = std::max(0, r.sel - fit + 1);   // whole cards: the row jumps, nothing slides
        for (int k = first; k < int(r.count()); k++) {
            int cx = x0 + (k - first) * step;
            if (cx >= area.right()) break;
            app.hit(c, {cx, cy, cs.w, cs.h + 60}, [this, i, k] { app.unfocusSidebar(); focus_ = Focus::Rows; row_ = int(i); rows_[i].sel = k; requestNear(); });
            const bool f = focusRow && k == r.sel;
            Rect card{cx, cy, cs.w, cs.h};
            if (r.kind == Row::Songs) {
                const music::Track &t = app.music.tracks()[r.tracks[size_t(k)]];
                drawPosterCard(app, c, card, "al:" + t.album, t.title, t.artist, f, -1, ytcatalog::sized(t.art, 300));
            } else if (r.kind == Row::Continue) {
                const LibraryItem &it = r.seen[size_t(k)];
                std::string left = it.durationMs > it.positionMs ? "Faltam " + std::to_string((it.durationMs - it.positionMs) / 60000 + 1) + " min" : "";
                std::string wide = backdropOf(it.id);
                drawPosterCard(app, c, card, it.id, it.name, it.season ? "T" + std::to_string(it.season) + " E" + std::to_string(it.episode) : left, f,
                               it.progress(), wide.empty() ? it.poster : wide, it.season ? left : "");
            } else {
                const auto &m = r.items[size_t(k)];
                drawPosterCard(app, c, card, m.id, m.name, m.releaseInfo + (m.imdbRating.empty() ? "" : "   nota " + m.imdbRating), f, -1, m.poster);
            }
        }
    }
};

}  // namespace

std::unique_ptr<Screen> makeHome(App &a) { return std::unique_ptr<Screen>(new BrowseScreen(a, "")); }
std::unique_ptr<Screen> makeCatalog(App &a, const std::string &type) { return std::unique_ptr<Screen>(new BrowseScreen(a, type)); }

}  // namespace ml
