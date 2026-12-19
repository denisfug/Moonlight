# Mochy Music — estudo e comparação com o sistema musical do Moonlight

Repositório estudado: https://github.com/realidkroo/Mochy-Music (GPL-3.0, clonado
em `/tmp/refs/Mochy-Music` para leitura — **não foi copiado código para o
Moonlight**, nem incluído na árvore do projeto).

## O que é o Mochy

App de música Android (fork de ViviMusic/Metrolist), com YouTube Music via
InnerTube como fonte principal, mais um sistema de "módulos" (plugins
carregados em runtime — JS/zip/`.mochypck`) para fontes alternativas,
temas/skins completos e efeitos de áudio nativos. Tem import de
Spotify/Apple Music/Tidal (usando a própria conta do usuário dentro de um
WebView — nunca extrai credenciais), reconhecimento de música (ShazamKit),
scrobble (Last.fm/ListenBrainz), Discord Rich Presence, Android Auto/Cast,
crossfade com DSP próprio, equalizador com banco de dados AutoEq, letras
sincronizadas com múltiplos provedores e auto-sync por fingerprint de áudio.

## Comparação por área

| Área | Mochy | Moonlight hoje | Gap |
|---|---|---|---|
| Reprodução/fila | ExoPlayer (Media3) + crossfade/crossmix próprio, download offline, upgrade automático de qualidade | `MoonlightPlaybackService` — `MediaSessionService` básico (65 linhas), fila é só a lista nativa do ExoPlayer, sem crossfade, sem download, sem histórico persistido | **Real, mas Moonlight não é um app de biblioteca pessoal — fila simples já atende ao caso de uso (fontes de streaming, não "minha coleção baixada")** |
| Busca/resolução de faixas | InnerTube (YouTube Music) + múltiplos módulos de fonte, resolução por link (Kurl) | YouTube Data API v3 (metadados oficiais), Subsonic, Internet Archive, Audius — sem resolução "cole um link do Spotify e toca" | Resolução por link é feature nova, não crítica |
| Providers/fontes | Sistema de módulos plugáveis (BYOS — "bring your own sources"), com pacotes assinados (`.mochypck`) | `StreamSource`/`SourceType` enum fixo (Subsonic/Archive/Audius/YouTube) + `AddonSourceManager` (Stremio, para catálogo de vídeo) | Moonlight já tem o conceito certo (fontes plugáveis), só não tem um "catálogo" de módulos de terceiros — fora de escopo por ora |
| Playlists/biblioteca pessoal | Room DB completo, import de outros serviços, edição de tags, capas geradas | `LibraryItem` (favoritos/histórico/progresso) já existe e é compartilhado Android/Desktop/PS4 | Moonlight não tem "playlists" do usuário em si (só favoritos) — gap real, mas também third-order prioridade |
| **Letras sincronizadas** | Múltiplos provedores (LRCLIB, LyricsPlus, Better Lyrics, SimpMusic Lyrics), tradução, auto-sync por fingerprint quando não há letra pronta | **inexistente** | **Gap real e de alto valor — implementado nesta etapa (ver abaixo)** |
| Fila/histórico | Histórico de reprodução, "recently played", import de likes do YouTube | **Implementado nesta etapa**: `MusicHistoryEntry` (Room) + seção "Reproduzidas recentemente" na tela de Música | Resolvido para o caso de uso principal (faixas locais); import de likes do YouTube fica fora de escopo |
| Integrações externas | Spotify/Apple Music/Tidal import, Last.fm/ListenBrainz scrobble, Discord Rich Presence, Android Auto, Chromecast | Nenhuma. Scrobble (Last.fm/ListenBrainz) é a mais barata e segura de portar (APIs abertas, sem GPL) — ainda não implementado | Import de Spotify/Apple é legalmente mais delicado (reverse-engineering de API privada) — **não implementado, ver seção de licença** |
| Equalizador | DSP próprio + banco de dados AutoEq | **Implementado nesta etapa**: `EqualizerController` sobre `android.media.audiofx.Equalizer` (nativo Android), sliders por banda no player | Sem banco AutoEq (fora de escopo) e sem persistência entre reinícios ainda |
| Interface/player | Totalmente customizável (shaders AGSL, blur, módulos de skin, letras flutuantes) | UI fixa (Compose Material3, paleta espacial igual ao PS4/PC desde a correção anterior) | Fora de escopo — Moonlight não pretende ser um motor de skins |
| Configurações/personalização | Extremamente granular (customização de cada elemento visual) | Configurações básicas (fontes, conta, animações) | Fora de escopo por ora |

## Decisão de licença (GPL-3.0 do Mochy vs. Moonlight proprietário)

- **Nenhum código do Mochy foi copiado.** Tudo abaixo foi escrito do zero,
  usando apenas a *ideia* da funcionalidade e, quando aplicável, o contrato
  de uma API pública e aberta (não o código do Mochy que a consome).
- **Letras sincronizadas (implementado)**: usa a API pública do **LRCLIB**
  (`https://lrclib.net/api/get`) — serviço aberto, gratuito, sem autenticação,
  mantido por terceiros (não é código do Mochy; o Mochy também só *consome*
  essa mesma API pública). Zero exposição a GPL.
- **Scrobble Last.fm/ListenBrainz**: mesma situação — APIs HTTP públicas e
  documentadas. Seguro de implementar do zero. **Não implementado ainda**
  nesta etapa por tempo, fica como próximo passo natural.
- **YouTube Music via InnerTube**: decisão já tomada em etapa anterior do
  projeto (ver `docs/ACCOUNT_COMPATIBILITY_AUDIT.md`) de NÃO portar — API
  não documentada/não oficial, mais sensível que a Data API v3 oficial.
  Mochy usa isso como fonte principal; Moonlight deliberadamente não.
  **Mantido: não revisitar sem decisão explícita sua.**
- **Import de Spotify/Apple Music/Tidal**: depende de automação de login via
  WebView + raspagem de APIs privadas dessas plataformas — risco de ToS
  real e trabalho grande. **Não implementado.** Se você quiser isso, preciso
  de uma decisão explícita separada (ToS de cada serviço é diferente).
- **Reconhecimento de música (Shazam-like)**: Mochy usa ShazamKit (licença da
  Apple, requer app ID registrado) — fora de escopo sem essa conta/decisão.
  **Não implementado.**
- **Equalizador**: Android já expõe `android.media.audiofx.Equalizer` nativo
  (API do sistema, não GPL). **Implementado nesta etapa** (sem o banco de
  dados AutoEq do Mochy, que fica fora de escopo por ora).

## O que foi implementado nesta etapa

1. **Letras sincronizadas (LRCLIB)** no Android — busca por artista+título,
   exibição linha a linha sincronizada com a posição de reprodução.
   Compilado e validado via CI (GitHub Actions) — **não testado em
   aparelho físico ainda**.
2. **Histórico de reprodução musical** no Android — `MusicHistoryEntry`
   (Room, nova tabela, schema v4 → v5), gravado a cada reprodução local
   (não-rádio) e exibido como "Reproduzidas recentemente" no topo da tela
   de Música, deduplicado por faixa. Compilado e validado via CI
   (GitHub Actions) — **não testado em aparelho físico ainda**.
3. **Equalizador nativo** no Android — `EqualizerController` sobre
   `android.media.audiofx.Equalizer`, anexado ao `audioSessionId` do
   ExoPlayer; sliders por banda de frequência na tela do player (ícone
   na barra superior). Sem persistência entre reinícios do app ainda
   (próximo passo menor). Compilado e validado via CI (GitHub Actions) —
   **não testado em aparelho físico ainda**; o layout do slider vertical
   (rotacionado) é especialmente recomendável de revisar visualmente em
   aparelho antes de considerar essa parte concluída.

## Próximos passos sugeridos (não implementados, aguardando prioridade)

1. Scrobble Last.fm/ListenBrainz (API aberta, baixo risco).
2. Persistência das configurações do equalizador entre reinícios.
3. Playlists de usuário (além de favoritos).
