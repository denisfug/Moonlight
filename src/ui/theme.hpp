// The look of Moonlight Desktop (desktop/ui/style.css), for the TV: deep night blue, moon-coloured
// titles and primary buttons, amber focus. One theme only. Constants, no static constructor (CLAUDE.md).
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

constexpr Color Night = rgba(7, 11, 30);       // page
constexpr Color Deep  = rgba(12, 18, 48);      // sidebar, bars
constexpr Color Plate = rgba(20, 28, 68);      // cards, chips
constexpr Color Plate2 = rgba(30, 42, 94);     // focused card, secondary button
constexpr Color Moon  = rgba(246, 234, 208);   // titles, primary button
constexpr Color Amber = rgba(245, 184, 61);    // focus, selection, progress

constexpr Color Red    = Amber;
constexpr Color RedDim = rgba(196, 144, 40);
constexpr Color Purple     = rgba(143, 168, 242);
constexpr Color PurpleDim  = rgba(110, 132, 200);
constexpr Color Good       = rgba(143, 221, 184);
constexpr Color Warn       = rgba(245, 184, 61);
constexpr Color Bad        = rgba(255, 154, 139);

inline Color Bg()              { return Night; }
inline Color BgCard()          { return Plate; }
inline Color BgSurface()       { return Plate; }
inline Color BgHover()         { return Plate2; }
inline Color Border()          { return rgba(38, 51, 109); }
inline Color Title()           { return Moon; }
inline Color Text()            { return rgba(230, 234, 251); }
inline Color TextSub()         { return rgba(163, 175, 220); }
inline Color TextMute()        { return rgba(126, 139, 188); }
inline Color AccentText()      { return Deep; }

// ── Component helpers ─────────────────────────────────────────────────────────
inline Color SidebarBg()       { return Deep; }

// Badge colours (notification dots, counts)
constexpr Color BadgeRed  = space::Pink;
constexpr Color BadgePurple = space::Periwinkle;

// Tagline text (configurable, default "Seu universo de entretenimento.")
// Stored here as a compile-time default; App overrides from settings.
constexpr const char* kTaglineDefault = "Seu universo de entretenimento.";

}  // namespace ml::ui::theme
