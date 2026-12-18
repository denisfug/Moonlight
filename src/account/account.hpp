// Moonlight Account — identidade local por dispositivo.
//
// Hoje isto é 100% local (sem backend): dá um accountId e deviceId estáveis
// a este dispositivo, para servirem de chave quando a sincronização real
// (Supabase, pendente de aprovação) for implementada. Não sincroniza nada
// sozinho e não depende de rede.
//
// O vínculo com Google (e-mail, tokens) já existe e continua em
// src/music/ytauth.hpp (App::ytSession) — este módulo não duplica aquilo,
// apenas adiciona a camada de identidade "Moonlight" por cima.
#pragma once
#include <cstdint>
#include <string>

#include "storage/store.hpp"

namespace ml {

struct MoonlightAccount {
    std::string accountId;     // identificador local estável (não é uma conta de servidor)
    std::string deviceId;      // identidade deste dispositivo
    std::string deviceName;    // nome amigável (ex.: hostname)
    std::string displayName;   // nome que o usuário escolhe mostrar
    int64_t createdAt = 0;
};

class AccountManager {
public:
    explicit AccountManager(JsonStore &store) : store_(store) {}

    void load();   // de account.json; accountId vazio = ainda não inicializado
    bool save();

    const MoonlightAccount &account() const { return account_; }

    // Gera accountId/deviceId na primeira execução; idempotente depois disso.
    void ensureInitialized(int64_t now, const std::string &defaultDeviceName);
    void setDisplayName(const std::string &name);

private:
    JsonStore &store_;
    MoonlightAccount account_;
};

// Exposto para teste: id hexadecimal pseudo-aleatório de 16 bytes, semeado
// com o relógio da plataforma (Platform::nowMs()) misturado a entropia do SO.
std::string generateLocalId(uint64_t seedMs);

}  // namespace ml
