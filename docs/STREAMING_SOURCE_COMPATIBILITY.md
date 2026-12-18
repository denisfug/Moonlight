# Compatibilidade de fontes de streaming entre plataformas

Revisão do que cada plataforma já suporta de verdade (compilado, não
hipotético), separando música (YouTube incluso, metadados apenas) de
catálogo de filmes/séries (addons Stremio).

## Música

| Fonte | Desktop/PS4 (`src/music/`) | Android (`data/Sources.kt`, `YouTubeApi.kt`) | Gap |
|---|---|---|---|
| Subsonic / Navidrome | `subsonic.hpp/.cpp` — servidor do próprio usuário | `SourceType.SUBSONIC` com teste real (`ping.view`) | nenhum |
| Internet Archive | `archive.hpp/.cpp` | `SourceType.INTERNET_ARCHIVE` com teste real | nenhum |
| Audius | `audius.hpp/.cpp` | `SourceType.AUDIUS` com teste real | nenhum |
| YouTube (Data API v3, metadata) | `youtube.hpp/.cpp` — busca/metadados oficiais, sem extração de stream | `YouTubeApi.kt` — mesmo design (`metadataRef = "youtube:$id"`), valida chave via `SourceType.YOUTUBE` | nenhum — portado nesta etapa |
| Jamendo | `jamendo.hpp/.cpp` | **ausente** | Jamendo (faixas completas CC) não foi portado para Android. Não há bloqueio técnico — é trabalho de porte ainda não feito. |
| Openverse | `openverse.hpp/.cpp` | **ausente** | mesma situação — porte pendente, sem bloqueio técnico conhecido. |
| Deezer | `deezer.hpp/.cpp` | **ausente** | Deezer tem uso mais restrito mesmo no Desktop (ver CLAUDE.md: proibição de extração de biblioteca completa Deezer) — avaliar se vale portar antes de priorizar. |
| JioSaavn | `jiosaavn.hpp/.cpp` | **ausente** | porte pendente, sem bloqueio técnico conhecido. |
| YTMusic via InnerTube (requer `ytauth::Session`) | `ytmusic.hpp/.cpp` | **deliberadamente não portado** | Já registrado na auditoria anterior como mais sensível que a Data API v3 oficial (usa protocolo não documentado do InnerTube) — decisão explícita de não portar sem uma decisão separada do dono do projeto. Continua pendente de decisão, não é um gap de engenharia. |

### Prioridade sugerida (apenas sugestão — não executado nesta etapa)
Jamendo e Openverse são as portas mais baratas (mesmo padrão de
`StreamSource`/teste de conectividade já usado por Subsonic/Archive/Audius no
Android) e não têm restrição de licença adicional. JioSaavn e Deezer têm
termos de uso mais restritivos e merecem avaliação de ToS antes do porte.

## Catálogo de filmes/séries (addons Stremio)

| Componente | Desktop/PS4 | Android | Gap |
|---|---|---|---|
| Parsing do protocolo (`manifest.json`, catálogo, meta, streams) | `src/addons/protocol.hpp/.cpp` | `StremioProtocol.kt` | nenhum — porte linha a linha confirmado na auditoria |
| Gerenciamento de fontes (`AddonSourceManager`) | `src/addons/source_manager.hpp/.cpp` | `AddonSourceManager.kt` | nenhum |
| Invariante de segurança (só `StreamKind.URL` é reproduzível; YouTube/torrent reconhecidos mas nunca tocados) | sim | sim | nenhum — confirmado nos dois lados |
| Tela de gerenciamento (adicionar por URL de manifest, habilitar/desabilitar, remover) | `screens_misc.cpp` (fontes) + telas de catálogo | `AddonsScreen.kt` + `CatalogScreen` (corrigido nesta etapa — antes era um placeholder estático) | nenhum |

**Conclusão**: catálogo de filmes/séries já está em paridade completa entre
Desktop/PS4 e Android. A única lacuna real está em três provedores de música
(Jamendo, Openverse, JioSaavn) que ainda não foram portados — trabalho de
porte simples, não bloqueio técnico, e não solicitado explicitamente ainda
pelo dono do projeto nesta etapa.
