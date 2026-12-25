#include "account/account.hpp"

#include <cstdint>
#include <cstdio>

namespace ml {

namespace {

// splitmix64 — misturador determinístico simples, sem <random> (evita depender
// de std::random_device, que não é garantido em todo libc++ embarcado/PS4).
// Não é para fins criptográficos: accountId/deviceId são identificadores
// locais, não segredos, então "praticamente sem colisão entre poucos
// dispositivos" basta.
uint64_t splitmix64(uint64_t &state)
{
    uint64_t z = (state += 0x9E3779B97F4A7C15ULL);
    z = (z ^ (z >> 30)) * 0xBF58476D1CE4E5B9ULL;
    z = (z ^ (z >> 27)) * 0x94D049BB133111EBULL;
    return z ^ (z >> 31);
}

std::string toHex16(uint64_t v)
{
    char hex[17];      // sem iostream: a libc++ do PS4 é compilada sem ela
    std::snprintf(hex, sizeof hex, "%016llx", static_cast<unsigned long long>(v));
    return hex;
}

}  // namespace

std::string generateLocalId(uint64_t seedMs)
{
    // Mistura o relógio com o endereço de uma variável local (ASLR/stack
    // layout entre execuções) para reduzir a chance de duas chamadas no
    // mesmo milissegundo gerarem o mesmo id.
    int stackMarker = 0;
    uint64_t state = seedMs ^ reinterpret_cast<uint64_t>(&stackMarker);
    uint64_t a = splitmix64(state);
    uint64_t b = splitmix64(state);
    return toHex16(a) + toHex16(b).substr(0, 8);
}

void AccountManager::load()
{
    Json j = store_.load("account.json");
    account_.accountId = j["accountId"].asString();
    account_.deviceId = j["deviceId"].asString();
    account_.deviceName = j["deviceName"].asString();
    account_.displayName = j["displayName"].asString();
    account_.createdAt = j["createdAt"].asInt();
}

bool AccountManager::save()
{
    Json j = Json::object();
    j.set("version", Json::number(1));
    j.set("accountId", Json::string(account_.accountId));
    j.set("deviceId", Json::string(account_.deviceId));
    j.set("deviceName", Json::string(account_.deviceName));
    j.set("displayName", Json::string(account_.displayName));
    j.set("createdAt", Json::number(static_cast<double>(account_.createdAt)));
    return store_.save("account.json", j);
}

void AccountManager::ensureInitialized(int64_t now, const std::string &defaultDeviceName)
{
    if (!account_.accountId.empty()) return;
    uint64_t seed = static_cast<uint64_t>(now);
    account_.accountId = generateLocalId(seed);
    account_.deviceId = generateLocalId(seed ^ 0xA5A5A5A5A5A5A5A5ULL);
    account_.deviceName = defaultDeviceName;
    account_.createdAt = now;
    save();
}

void AccountManager::setDisplayName(const std::string &name)
{
    account_.displayName = name;
    save();
}

}  // namespace ml
