// "Cinema livre": the Internet Archive's films behind the addon protocol, answered inside the app.
// Same idea and shelves as desktop/main/freecinema.js. No server of ours: only archive.org is asked.
#pragma once
#include <string>

#include "core/json.hpp"
#include "core/net.hpp"

namespace ml::freecinema {

constexpr const char *kHost = "cinema-livre.moonlight.invalid";
constexpr const char *kManifest = "https://cinema-livre.moonlight.invalid/manifest.json";

// Answers one addon request (manifest, catalog, meta, stream) as if a server had.
HttpResponse answer(HttpClient &http, const HttpRequest &req);

// Pieces exposed for the tests.
Json streams(const std::string &item, const Json &metadata);
Json catalog(const Json &search);

}  // namespace ml::freecinema
