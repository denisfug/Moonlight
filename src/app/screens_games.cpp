// Jogos: the area exists, the content is still being made. The Desktop has the working one.
#include "app/app.hpp"
#include "ui/theme.hpp"

namespace ml {

using namespace ui;

namespace {

class GamesScreen : public Screen {
public:
    using Screen::Screen;
    std::string title() const override { return "Jogos"; }
    bool handle(uint32_t) override { return false; }

    void draw(Canvas &c, Rect area) override
    {
        drawSectionHeader(app, c, area, "Jogos", "");
        const int cx = area.x + area.w / 2, cy = 400;
        c.fillCircle(float(cx), float(cy), 170, theme::isLight ? theme::now.Plate2 : theme::Paper);
        drawIcon(c, Icon::Games, float(cx), float(cy), 170, theme::isLight ? theme::now.Moon : theme::Ink);
        auto centre = [&](Font *f, int y, int px, const std::string &t, Color col) { f->draw(c, cx - f->measure(px, t) / 2, y, px, t, col); };
        centre(app.fonts.bold, 620, 60, "Em produção", theme::Title());
        centre(app.fonts.regular, 710, 28, "Esta área ainda está sendo feita. Ela chega numa próxima versão.", theme::TextSub());
    }

    Hints hints() const override { return {}; }
};

}  // namespace

std::unique_ptr<Screen> makeGames(App &a) { return std::unique_ptr<Screen>(new GamesScreen(a)); }

}  // namespace ml
