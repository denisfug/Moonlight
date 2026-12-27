// Moonlight visual identity, the same as the phone app: cream paper, navy outlines, hard
// shadows and yellow/pink/periwinkle accents, in a light (default) and a dark variant.
// Fixed colours (Red, Good, Warn, Bad) are constexpr; the ones that change with the theme are
// functions that read theme::activeTheme (a plain enum: no static constructor, see CLAUDE.md).
#pragma once
#include "ui/canvas.hpp"

namespace ml::ui::theme {

constexpr int W = 1920, H = 1080;
constexpr int SidebarW = 132;
constexpr int Margin = 56;
constexpr int Radius = 12;      // default card radius
constexpr int RadiusSm = 8;     // chips, buttons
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

// Destaque (botões, seleção, progresso): amarelo com texto azul-marinho.
constexpr Color Red    = space::Yellow;
constexpr Color RedDim = space::RocketRedDim;
constexpr Color Purple     = space::Periwinkle;
constexpr Color PurpleDim  = space::LilacDim;
constexpr Color Good       = rgba(38,  150, 110);
constexpr Color Warn       = rgba(196, 122, 20);
constexpr Color Bad        = rgba(214, 60,  66);

namespace dark {
    constexpr Color Bg         = rgba(15,  29,  54);
    constexpr Color BgCard     = rgba(26,  45,  81);
    constexpr Color BgSurface  = rgba(26,  45,  81);
    constexpr Color BgHover    = rgba(42,  64,  106);
    constexpr Color Border     = space::Cream;
    constexpr Color BorderFoc  = space::Yellow;
    constexpr Color BorderAccent = space::Cream;
    constexpr Color Text       = space::Cream;
    constexpr Color TextSub    = rgba(182, 194, 220);
    constexpr Color TextMute   = rgba(140, 156, 190);
    constexpr Color Accent     = space::Yellow;
    constexpr Color AccentText = space::Navy;
    constexpr Color Highlight  = space::Yellow;
    constexpr Color BgGrad0    = Bg;
    constexpr Color BgGrad1    = Bg;
}

namespace light {
    constexpr Color Bg         = space::Cream;
    constexpr Color BgCard     = space::Card;
    constexpr Color BgSurface  = space::Card;
    constexpr Color BgHover    = rgba(250, 226, 178);
    constexpr Color Border     = space::Navy;
    constexpr Color BorderFoc  = space::Navy;
    constexpr Color BorderAccent = space::Navy;
    constexpr Color Text       = space::Navy;
    constexpr Color TextSub    = rgba(82,  97,  127);
    constexpr Color TextMute   = rgba(120, 130, 152);
    constexpr Color Accent     = space::Yellow;
    constexpr Color AccentText = space::Navy;
    constexpr Color Highlight  = space::Navy;
    constexpr Color BgGrad0    = Bg;
    constexpr Color BgGrad1    = Bg;
}

// ── Active theme ─────────────────────────────────────────────────────────────
// Read by every component; changed in Configuracoes (App::applyTheme).
enum class ThemeMode { Dark, Light };
extern ThemeMode activeTheme;   // defined in theme.cpp

inline bool isDark()           { return activeTheme == ThemeMode::Dark; }
inline Color Bg()              { return isDark() ? dark::Bg          : light::Bg; }
inline Color BgCard()          { return isDark() ? dark::BgCard      : light::BgCard; }
inline Color BgSurface()       { return isDark() ? dark::BgSurface   : light::BgSurface; }
inline Color BgHover()         { return isDark() ? dark::BgHover     : light::BgHover; }
inline Color Border()          { return isDark() ? dark::Border      : light::Border; }
inline Color BorderFoc()       { return isDark() ? dark::BorderFoc   : light::BorderFoc; }
inline Color BorderAccent()    { return isDark() ? dark::BorderAccent: light::BorderAccent; }
inline Color Text()            { return isDark() ? dark::Text        : light::Text; }
inline Color TextSub()         { return isDark() ? dark::TextSub     : light::TextSub; }
inline Color TextMute()        { return isDark() ? dark::TextMute    : light::TextMute; }
inline Color Accent()          { return isDark() ? dark::Accent      : light::Accent; }
inline Color AccentText()      { return isDark() ? dark::AccentText  : light::AccentText; }
inline Color Highlight()       { return isDark() ? dark::Highlight   : light::Highlight; }
inline Color BgGrad0()         { return isDark() ? dark::BgGrad0     : light::BgGrad0; }
inline Color BgGrad1()         { return isDark() ? dark::BgGrad1     : light::BgGrad1; }

// Aliases (backward compat)
inline Color Line()            { return Border(); }
inline Color TextDim()         { return TextSub(); }

// ── Component helpers ─────────────────────────────────────────────────────────
// Focus ring for a card or button: use this colour + 2px stroke
inline Color FocusRing()       { return BorderFoc(); }
// Sidebar gradient start/end
inline Color SidebarBg()       { return BgCard(); }
// Contorno dos cartões e sombra dura, sem desfoque, como no celular.
inline Color Ink()             { return isDark() ? space::Cream : space::Navy; }
inline Color HardShadow()      { return isDark() ? rgba(6, 13, 27) : space::Navy; }
inline Color SidebarBgSel()    { return space::Yellow; }

// Badge colours (notification dots, counts)
constexpr Color BadgeRed  = space::Pink;
constexpr Color BadgePurple = space::Periwinkle;

// Tagline text (configurable, default "Seu universo de entretenimento.")
// Stored here as a compile-time default; App overrides from settings.
constexpr const char* kTaglineDefault = "Seu universo de entretenimento.";

}  // namespace ml::ui::theme
