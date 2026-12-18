# Unificação de modelos de dados — Android / Desktop / PS4

Este documento mapeia campo a campo os modelos que hoje já existem, de forma
independente, nas três plataformas. O objetivo não é reescrever nenhum deles
(ambos já funcionam e são usados por código real), mas confirmar que a forma
dos dados já é compatível o bastante para uma futura sincronização via
`exportJson()/mergeFrom()` (mecanismo já existente, ver `src/library/library.hpp`
e `android/.../data/Library.kt`) sem exigir um novo formato de transporte.

## 1. Biblioteca (favoritos / histórico / progresso)

| Campo | Desktop/PS4 (`LibraryItem`, `src/library/library.hpp`) | Android (`LibraryItem`, Room `library_item`) | Observação |
|---|---|---|---|
| id (meta) | `std::string id` | `val id: String` | igual |
| tipo | `std::string type` (movie/series/tv/channel) | `val type: String` | igual |
| nome | `std::string name` | `val name: String` | igual |
| capa | `std::string poster` | `val poster: String` | igual |
| episódio (progresso de série) | `std::string videoId` | `val videoId: String` | igual |
| temporada/episódio | `int season, episode` | `val season: Int, episode: Int` | igual |
| posição/duração | `int64_t positionMs, durationMs` | `val positionMs: Long, durationMs: Long` | igual |
| `updatedAt` | `int64_t` (epoch ms) | `val updatedAt: Long` | igual — campo usado para last-write-wins no merge |
| favorito | lista separada (`favorites()` é um vetor próprio) | `val isFavorite: Boolean` (coluna) | **diferença estrutural, não de dado**: Desktop guarda favoritos como uma segunda coleção; Android guarda como flag na mesma linha. `exportJson()`/`mergeFrom()` já normalizam isso no JSON exportado (confirmado em `library.cpp`) — nenhuma mudança necessária. |
| chave primária local | nenhuma (vetor em memória + JSON) | `rowId: Long` (autoGenerate, Room) | interno ao Android, não faz parte do JSON trocado entre plataformas |

**Conclusão**: já unificado. O formato de `exportJson()` é o contrato real entre
plataformas, e os dois modelos já produzem/consomem o mesmo JSON campo a
campo (confirmado na auditoria anterior, `docs/ACCOUNT_COMPATIBILITY_AUDIT.md`).

## 2. Conta (Moonlight Account)

| Campo | Desktop/PS4 (`MoonlightAccount`, `src/account/account.hpp`) | Android (`MoonlightAccountEntity`, antes desta etapa) | Android (depois desta etapa) |
|---|---|---|---|
| `accountId` | `std::string accountId` (splitmix64, local) | **ausente** | `val accountId: String` (UUID, gerado em `ensureInitialized()`) |
| `deviceId` | `std::string deviceId` | `val deviceId: String` (UUID) | igual |
| `deviceName` | `std::string deviceName` | `val deviceName: String` (`Build.MODEL`) | igual |
| `displayName` | `std::string displayName` | `val displayName: String` | igual |
| `createdAt` | `int64_t createdAt` | `val createdAt: Long` | igual |
| vínculo Google | **não guardado aqui** — vive em `ytauth::Session` (sessão separada, já existente) | `googleEmail: String?`, `googleLinkedAt: Long` | igual (mantido — ver "Diferença intencional" abaixo) |

**Gap encontrado e corrigido nesta etapa**: o Android não tinha um `accountId`
próprio — só existia `deviceId`. Isso seria um problema real para sincronização
futura (não haveria uma chave estável para "a conta", só para "o aparelho").
Corrigido em `android/.../data/Account.kt`: `MoonlightAccountEntity` ganhou
`accountId: String`, gerado via `UUID.randomUUID()` em `ensureInitialized()`,
no mesmo momento em que `deviceId` já era gerado. Room DB `version` 3 → 4
(`fallbackToDestructiveMigration()` já estava habilitado — aceitável em
pré-lançamento, mesmo critério já usado nas migrações anteriores do projeto).

**Diferença intencional (mantida, não é um gap)**: Desktop/PS4 usa OAuth2
Device Authorization Grant (RFC 8628) via `ytauth::Session`, Android usa Google
Sign-In nativo via `GoogleAuth.kt` — dois fluxos diferentes por serem UX
corretas para cada plataforma (TV/console sem navegador vs. celular com app
Google nativo), mas ambos convergem para um formato de sessão equivalente
(token + e-mail da conta). Unificar os dois fluxos em um só não traria
benefício e pioraria a UX em pelo menos uma das plataformas — não há ação
pendente aqui, conforme já registrado em `ACCOUNT_COMPATIBILITY_AUDIT.md`.

## 3. Fontes de streaming (addons / Stremio)

Já unificado por desenho: `src/addons/protocol.hpp/.cpp` foi portado linha a
linha para `android/.../data/addon/StremioProtocol.kt`, preservando os mesmos
tipos (`Manifest`, `CatalogDecl`, `MetaPreview`, `MetaDetail`, `Stream`) e o
mesmo invariante de segurança (`playableHere` só é verdadeiro para `StreamKind.URL`
— nunca para YouTube/torrent). Ver `docs/STREAMING_SOURCE_COMPATIBILITY.md`
para o detalhamento por tipo de fonte.

## O que falta para sincronização real (não é modelo de dados, é transporte)

Os modelos já são compatíveis o suficiente. O que falta é exclusivamente:
1. Um backend que guarde `accountId → { devices[], library, sources }` (ver
   `docs/BACKEND_COMPARISON.md` — recomendação Supabase, aguardando autorização).
2. Trocar o `accountId` local (hoje só existe no próprio aparelho) por um
   `accountId` compartilhado entre dispositivos — isso só acontece quando o
   usuário vincular os aparelhos (par por QR/código), o que depende do
   backend acima.

Nenhuma dessas duas coisas foi implementada ou simulada nesta etapa.
