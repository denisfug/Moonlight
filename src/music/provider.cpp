// ProviderRegistry implementation.
// PS4-safe: no static objects with constructors; init() fills the table on first access.
#include "music/provider.hpp"

#include <cstdint>
#include <cstring>

namespace ml::catalog {

// ─── Global mutable registry (plain global, no constructor) ──────────────────

static ProviderRegistry g_registry;
static bool g_initialized = false;

ProviderRegistry &mutableInstance()
{
    return g_registry;
}

const ProviderRegistry &ProviderRegistry::instance()
{
    if (!g_initialized) {
        g_initialized = true;
        mutableInstance().init();
    }
    return g_registry;
}

const ProviderInfo *ProviderRegistry::find(const char *id) const
{
    for (int i = 0; i < count_; ++i)
        if (std::strcmp(providers_[i].id, id) == 0)
            return &providers_[i];
    return nullptr;
}

// ─── Built-in provider table ─────────────────────────────────────────────────

void ProviderRegistry::init()
{
    count_ = 0;
    auto add = [this](ProviderInfo p) {
        if (count_ < kMaxProviders) providers_[count_++] = p;
    };

    // ── Audius ───────────────────────────────────────────────────────────────
    using namespace ProviderCategory;
    // Helper to build a ProviderInfo with explicit fields
    auto mk = [](const char *id, const char *name, const char *desc,
                 bool search, bool stream, bool key, bool enabled, uint8_t cats) -> ProviderInfo {
        ProviderInfo p;
        p.id = id; p.displayName = name; p.description = desc;
        p.supportsSearch = search; p.supportsStream = stream;
        p.requiresKey = key; p.enabled = enabled; p.categories = cats;
        return p;
    };

    add(mk("audius",   "Audius",
           "Música independente e DJ sets. Faixa completa, sem conta necessária.",
           true, true, false, true, Music));

    add(mk("archive",  "Internet Archive",
           "Gravações históricas e ao vivo em domínio público. Faixa completa.",
           true, true, false, true, uint8_t(Music | Archive)));

    add(mk("jamendo",  "Jamendo",
           "Música Creative Commons para streaming. Requer chave de API gratuita.",
           true, true, true, true, Music));

    add(mk("subsonic", "Subsonic / Navidrome",
           "Servidor de música pessoal (Navidrome, Airsonic, etc.).",
           true, true, false, false, Music));

    add(mk("openverse","OpenVerse",
           "Sons e músicas em domínio público do catálogo WordPress.",
           true, true, false, false, uint8_t(Music | Archive)));

    add(mk("deezer",   "Deezer (prévia)",
           "Prévia de 30 s sem conta. Apenas identificação e metadados completos.",
           true, true, false, true, Music));

    add(mk("jiosaavn", "JioSaavn",
           "Catálogo de música indiana. Faixas completas via API pública.",
           true, true, false, false, Music));

    add(mk("youtube",  "YouTube (metadados)",
           "Busca, capas e duração via Data API v3. Sem streaming (ver docs/MEDIA_ENGINE.md).",
           true, false, true, false, Music));

    add(mk("ytmusic",  "YouTube Music (metadados)",
           "Busca, álbuns, artistas e capas. Sem streaming (ver docs/MEDIA_ENGINE.md).",
           true, false, false, false, Music));

    add(mk("radio",    "Radio Browser",
           "Diretório global de rádios ao vivo. Streams MP3/AAC.",
           true, true, false, true, Radio));
}

}  // namespace ml::catalog
