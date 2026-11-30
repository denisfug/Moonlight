// Tests for src/music/provider — registry, quality selector, feedback.
#include "test.hpp"
#include "music/provider.hpp"

using namespace ml::catalog;

// ─── ProviderRegistry ─────────────────────────────────────────────────────────

TEST(registry_has_providers)
{
    const auto &reg = ProviderRegistry::instance();
    CHECK(reg.count() > 0);
}

TEST(registry_find_audius)
{
    const auto &reg = ProviderRegistry::instance();
    const ProviderInfo *p = reg.find("audius");
    CHECK(p != nullptr);
    CHECK(std::string(p->displayName) == "Audius");
    CHECK(p->supportsSearch);
    CHECK(p->supportsStream);
    CHECK(!p->requiresKey);
    CHECK(p->enabled);
}

TEST(registry_find_archive)
{
    const ProviderInfo *p = ProviderRegistry::instance().find("archive");
    CHECK(p != nullptr);
    CHECK(p->supportsSearch);
    CHECK(p->supportsStream);
    CHECK(!p->requiresKey);
}

TEST(registry_find_youtube_meta_only)
{
    const ProviderInfo *p = ProviderRegistry::instance().find("youtube");
    CHECK(p != nullptr);
    CHECK(p->supportsSearch);
    CHECK(!p->supportsStream);  // metadata only
    CHECK(p->requiresKey);
}

TEST(registry_find_nonexistent_returns_null)
{
    const ProviderInfo *p = ProviderRegistry::instance().find("does_not_exist_xyz");
    CHECK(p == nullptr);
}

TEST(registry_all_have_id_and_name)
{
    const auto &reg = ProviderRegistry::instance();
    for (int i = 0; i < reg.count(); ++i) {
        const auto &p = reg.at(i);
        CHECK(p.id != nullptr && p.id[0] != '\0');
        CHECK(p.displayName != nullptr && p.displayName[0] != '\0');
    }
}

TEST(registry_no_duplicate_ids)
{
    const auto &reg = ProviderRegistry::instance();
    for (int i = 0; i < reg.count(); ++i)
        for (int j = i + 1; j < reg.count(); ++j)
            CHECK(std::string(reg.at(i).id) != std::string(reg.at(j).id));
}

TEST(registry_radio_provider_exists)
{
    const ProviderInfo *p = ProviderRegistry::instance().find("radio");
    CHECK(p != nullptr);
    CHECK(p->categories & ProviderCategory::Radio);
}

// ─── QualitySelector ─────────────────────────────────────────────────────────

TEST(quality_selector_no_tracks_returns_base)
{
    std::vector<AudioTrack> empty;
    std::string result = QualitySelector::select("http://base.mp3", empty, Quality::High);
    CHECK(result == "http://base.mp3");
}

TEST(quality_selector_exact_match)
{
    std::vector<AudioTrack> tracks = {
        {"Economy", "pt", "http://eco.mp3", Quality::Economy, 96},
        {"High",    "pt", "http://hi.mp3",  Quality::High,    256},
    };
    std::string r = QualitySelector::select("", tracks, Quality::High);
    CHECK(r == "http://hi.mp3");
}

TEST(quality_selector_fallback_to_lower)
{
    // Only Economy available; asked for Maximum → should fall back to Economy
    std::vector<AudioTrack> tracks = {
        {"Economy", "pt", "http://eco.mp3", Quality::Economy, 96},
    };
    std::string r = QualitySelector::select("", tracks, Quality::Maximum);
    CHECK(r == "http://eco.mp3");
}

TEST(quality_selector_fallback_to_base_when_all_empty)
{
    std::vector<AudioTrack> tracks = {
        {"Bad", "", "", Quality::High, 0},
    };
    std::string r = QualitySelector::select("http://fallback.mp3", tracks, Quality::High);
    CHECK(r == "http://fallback.mp3");
}

TEST(quality_auto_tier_metered)
{
    CHECK(QualitySelector::autoTier(true) == Quality::Economy);
}

TEST(quality_auto_tier_unmetered)
{
    CHECK(QualitySelector::autoTier(false) == Quality::Automatic);
}

// ─── Quality names ────────────────────────────────────────────────────────────

TEST(quality_name_automatic)
{
    CHECK(std::string(qualityName(Quality::Automatic)) == "Automatic");
}

TEST(quality_name_economy)
{
    CHECK(std::string(qualityName(Quality::Economy)) == "Economy");
}

TEST(quality_name_high)
{
    CHECK(std::string(qualityName(Quality::High)) == "High");
}

TEST(quality_name_maximum)
{
    CHECK(std::string(qualityName(Quality::Maximum)) == "Maximum");
}

// ─── SongMeta ─────────────────────────────────────────────────────────────────

TEST(song_meta_default_values)
{
    SongMeta m;
    CHECK(m.providerId.empty());
    CHECK(m.preferredQuality == Quality::Automatic);
    CHECK(m.audioTracks.empty());
    CHECK(m.bitrateKbps == 0);
    CHECK(!m.lossless);
    CHECK(!m.explicit_);
}

// ─── ProviderFeedback ─────────────────────────────────────────────────────────

TEST(feedback_default_is_ok)
{
    ProviderFeedback fb;
    CHECK(fb.ok());
    CHECK(fb.kind == ProviderFeedback::Kind::None);
}

TEST(feedback_error_not_ok)
{
    ProviderFeedback fb;
    fb.kind = ProviderFeedback::Kind::NetworkError;
    fb.message = "timeout";
    fb.providerName = "Audius";
    CHECK(!fb.ok());
}

TEST(feedback_rate_limited)
{
    ProviderFeedback fb;
    fb.kind = ProviderFeedback::Kind::RateLimited;
    CHECK(!fb.ok());
}
