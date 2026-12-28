// The look of Moonlight Desktop (desktop/ui/style.css), for the TV: deep night blue, moon-coloured
// titles and primary buttons, amber focus. A light look can be chosen in Ajustes.
#pragma once
#include "ui/canvas.hpp"

namespace ml::ui::theme {

constexpr int W = 1920, H = 1080;
constexpr int SidebarW = 124;
constexpr int Margin = 56;
constexpr int Radius = 18;      // default card radius
constexpr int RadiusSm = 24;     // chips, buttons
constexpr int RadiusLg = 20;    // large cards, banners
constexpr int RadiusXl = 32;    // hero banners, overlays

// ── Spacing scale ─────────────────────────────────────────────────────────────
constexpr int Sp1  = 4;    // micro gap
constexpr int Sp2  = 8;    // inner padding
constexpr int Sp3  = 12;   // tight rows
constexpr int Sp4  = 16;   // standard gap
constexpr int Sp5  = 24;   // section gap
constexpr int Sp6  = 32;   // block gap
constexpr int Sp7  = 48;   // section separator
constexpr int Sp8  = 64;   // hero margin
constexpr int CardH   = 180;  // standard card height
constexpr int PosterW = 140;  // poster width
constexpr int PosterH = 210;  // poster height (3:2)
constexpr int BannerH = 320;  // wide banner height
constexpr int HeroH   = 480;  // hero banner height

// ── A mesma paleta do app de celular (ui/theme no Android) ────────────────────
namespace space {
    constexpr Color Navy        = rgba(20,  40,  75);    // #14284B contorno e texto
    constexpr Color Cream       = rgba(253, 240, 213);   // #FDF0D5 papel
    constexpr Color Card        = rgba(255, 251, 241);   // #FFFBF1
    constexpr Color Yellow      = rgba(249, 192, 78);    // #F9C04E
    constexpr Color Periwinkle  = rgba(180, 198, 245);   // #B4C6F5
    constexpr Color Pink        = rgba(249, 175, 195);   // #F9AFC3
    constexpr Color Mint        = rgba(158, 216, 198);   // #9ED8C6
    // nomes antigos, ainda usados por algumas telas
    constexpr Color SpaceBlack  = rgba(15,  29,  54);
    constexpr Color DeepPurple  = rgba(26,  45,  81);
    constexpr Color MidPurple   = rgba(42,  64,  106);
    constexpr Color LilacDim    = rgba(120, 145, 205);
    constexpr Color Lilac       = Periwinkle;
    constexpr Color LilacBright = rgba(205, 217, 250);
    constexpr Color RocketRed   = Yellow;
    constexpr Color RocketRedDim= rgba(226, 166, 52);
    constexpr Color LunarWhite  = Cream;
    constexpr Color StarDust    = rgba(182, 194, 220);
    constexpr Color Nebula      = rgba(130, 146, 180);
}

// The colours that change between the dark (default, as on the Desktop) and the light look (cream paper,
// as on the phone). Plain numbers with a constant start value: no static constructor.
struct Palette {
    Color Night, Deep, Plate, Plate2;      // page; sidebar and bars; cards; focused card
    Color Moon, Amber;                     // titles and primary button; focus, selection, progress
    Color Good, Warn, Bad, Border, Text, TextSub, TextMute;
};
constexpr Palette kDark{rgba(7, 11, 30), rgba(12, 18, 48), rgba(20, 28, 68), rgba(30, 42, 94), rgba(246, 234, 208), rgba(245, 184, 61),
                        rgba(143, 221, 184), rgba(245, 184, 61), rgba(255, 154, 139), rgba(38, 51, 109), rgba(230, 234, 251), rgba(163, 175, 220), rgba(126, 139, 188)};
constexpr Palette kLight{rgba(253, 240, 213), rgba(255, 251, 241), rgba(248, 226, 184), rgba(240, 208, 148), rgba(20, 40, 75), rgba(204, 106, 0),
                         rgba(18, 112, 80), rgba(166, 84, 0), rgba(180, 40, 48), rgba(214, 186, 134), rgba(28, 46, 82), rgba(82, 97, 127), rgba(104, 114, 138)};
extern Palette now;                        // theme.cpp
extern bool isLight;
void use(bool light);

inline Color Bg()              { return now.Night; }
inline Color BgCard()          { return now.Plate; }
inline Color BgSurface()       { return now.Plate; }
inline Color BgHover()         { return now.Plate2; }
inline Color Border()          { return now.Border; }
inline Color Title()           { return now.Moon; }
inline Color Text()            { return now.Text; }
inline Color TextSub()         { return now.TextSub; }
inline Color TextMute()        { return now.TextMute; }
inline Color SidebarBg()       { return now.Deep; }
constexpr Color Ink = rgba(12, 18, 48);          // text on amber
constexpr Color Paper = rgba(246, 234, 208);     // the moon in drawings and the text over pictures
inline Color AccentText()      { return isLight ? rgba(255, 251, 241) : Ink; }

// Badge colours (notification dots, counts)
constexpr Color BadgeRed  = space::Pink;
constexpr Color BadgePurple = space::Periwinkle;

// Tagline text (configurable, default "Seu universo de entretenimento.")
// Stored here as a compile-time default; App overrides from settings.
constexpr const char* kTaglineDefault = "Seu universo de entretenimento.";

}  // namespace ml::ui::theme
