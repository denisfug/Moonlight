// Multi-provider music architecture — quality tiers, audio tracks, provider registry.
// Extends catalog::Song without breaking existing providers (archive, audius, etc.).
//
// Design goals:
//   - Providers declare quality tiers they offer; UI picks Automatic / Economy / High / Maximum.
//   - AudioTrack lists languages when a source exposes them (e.g. multi-dub tracks).
//   - ProviderRegistry keeps all built-in providers; UI queries it to show/hide sources.
//   - QualitySelector chooses the best URL among a Song's available variants.
//
// Rules:
//   - No exceptions (-fno-exceptions).
//   - No static objects with constructors (PS4 has no .init_array).
//     → Registry is built on first call via a pointer-to-static-local pattern
//       if ever needed; here we use a plain static array and a count.
//   - No network code here: provider.hpp only describes structure.
#pragma once
#include <cstdint>
#include <string>
#include <vector>

namespace ml::catalog {

// ─── Quality tiers ───────────────────────────────────────────────────────────

enum class Quality {
    Automatic = 0,  // let the selector decide (default)
    Economy,        // lowest bitrate acceptable for metered connections
    High,           // near-lossless or high-bitrate (192+ kbps)
    Maximum,        // original / lossless when available
};

inline const char *qualityName(Quality q)
{
    switch (q) {
    case Quality::Economy:  return "Economy";
    case Quality::High:     return "High";
    case Quality::Maximum:  return "Maximum";
    default:                return "Automatic";
    }
}

// ─── Audio track (language variant) ──────────────────────────────────────────

struct AudioTrack {
    std::string label;    // display label, e.g. "Português", "English", "Instrumental"
    std::string langCode; // BCP-47 or ISO 639-1, "" when unknown
    std::string url;      // stream URL for this track
    Quality quality = Quality::Automatic;
    int bitrateKbps = 0;  // 0 = unknown
};

// ─── Extended Song (backward-compatible additions) ───────────────────────────
// catalog::Song is defined in catalog.hpp; we add optional fields here by
// composition to avoid changing every caller.

struct SongMeta {
    std::string providerId;             // opaque ID from the source (track ID, archive id, etc.)
    std::string providerName;           // "Audius", "Internet Archive", …
    Quality preferredQuality = Quality::Automatic;
    std::vector<AudioTrack> audioTracks; // empty = single-stream (use Song::url directly)
    int bitrateKbps = 0;                // 0 = unknown
    bool lossless = false;
    bool explicit_ = false;
    // Diagnostic / feedback
    std::string diagInfo;               // debug string the provider can fill (never shown to user)
};

// ─── QualitySelector ─────────────────────────────────────────────────────────

class QualitySelector {
public:
    // Returns the best URL for the requested quality tier.
    // Falls back gracefully: Maximum → High → Economy → first available.
    // If audioTracks is empty, returns baseUrl unchanged.
    static std::string select(const std::string &baseUrl,
                              const std::vector<AudioTrack> &tracks,
                              Quality requested)
    {
        if (tracks.empty()) return baseUrl;

        // Find exact tier match first
        for (const auto &t : tracks)
            if (t.quality == requested && !t.url.empty())
                return t.url;

        // Fallback: walk down from Maximum
        static const Quality kFallback[] = {
            Quality::Maximum, Quality::High, Quality::Economy, Quality::Automatic
        };
        for (Quality q : kFallback)
            for (const auto &t : tracks)
                if (t.quality == q && !t.url.empty())
                    return t.url;

        return baseUrl; // last resort
    }

    // Chooses a Quality tier given network conditions.
    // metered = true → Economy; else Automatic.
    static Quality autoTier(bool metered) { return metered ? Quality::Economy : Quality::Automatic; }
};

// ─── Provider categories (bitmask) ───────────────────────────────────────────

namespace ProviderCategory {
    static constexpr uint8_t Music   = 1 << 0;
    static constexpr uint8_t Podcast = 1 << 1;
    static constexpr uint8_t Radio   = 1 << 2;
    static constexpr uint8_t Archive = 1 << 3;
}

// ─── ProviderInfo ─────────────────────────────────────────────────────────────
// Lightweight descriptor for a music provider — no virtual dispatch, no heap.

struct ProviderInfo {
    const char *id;          // machine key, e.g. "audius"
    const char *displayName; // e.g. "Audius"
    const char *description; // one line shown in the catalog UI
    bool supportsSearch;
    bool supportsStream;     // can play the song directly (has a streaming URL)
    bool requiresKey;        // needs an API key configured by the user
    bool enabled;            // default enabled state
    uint8_t categories;      // bitmask of ProviderCategory::*
};

// ─── ProviderRegistry ─────────────────────────────────────────────────────────
// Static table of all built-in providers.  No constructors — plain POD array.

class ProviderRegistry {
public:
    static constexpr int kMaxProviders = 32;

    // Returns a pointer to the global registry (constructed once, lazily).
    // PS4-safe: no static constructor; we fill the table on first access.
    static const ProviderRegistry &instance();

    int count() const { return count_; }
    const ProviderInfo &at(int i) const { return providers_[i]; }
    const ProviderInfo *find(const char *id) const;

private:
    ProviderInfo providers_[kMaxProviders];
    int count_ = 0;

    // Fills providers_[]; called once by instance().
    void init();

    friend ProviderRegistry &mutableInstance();
};

// ─── Feedback ────────────────────────────────────────────────────────────────
// Lightweight diagnostic record attached to a provider result.

struct ProviderFeedback {
    enum class Kind { None, NetworkError, ParseError, NotFound, Unauthorized, RateLimited };
    Kind kind = Kind::None;
    std::string message;
    std::string providerName;
    // Collect feedback without heap allocation when message is short.
    bool ok() const { return kind == Kind::None; }
};

}  // namespace ml::catalog
