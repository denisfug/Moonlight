# Mochy Music — estudo e comparação com o sistema musical do Moonlight

Repositório estudado: https://github.com/realidkroo/Mochy-Music (GPL-3.0, clonado
em `/tmp/refs/Mochy-Music` para leitura — **não foi copiado código para o
Moonlight**, nem incluído na árvore do projeto).

> **Atualização (23/12/2026):** por decisão explícita do dono do projeto, o app
> Android passou a usar InnerTube (via NewPipeExtractor, GPL-3.0) para buscar e
> tocar YouTube Music, e a importar playlists do Spotify (por link e por OAuth
> oficial). Também entrou o fade entre faixas. As linhas abaixo que dizem "não
> implementado" sobre isso são históricas. Ver NOTICE.md para a licença.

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
| Playlists/biblioteca pessoal | Room DB completo, import de outros serviços, edição de tags, capas geradas | **Implementado nesta etapa**: playlists de usuário (Room — `PlaylistEntity`/`PlaylistItemEntity`), criar/excluir/tocar tudo, "Adicionar à playlist" em cada faixa | Sem import de outros serviços nem edição de tags (fora de escopo) |
| **Letras sincronizadas** | Múltiplos provedores (LRCLIB, LyricsPlus, Better Lyrics, SimpMusic Lyrics), tradução, auto-sync por fingerprint quando não há letra pronta | **inexistente** | **Gap real e de alto valor — implementado nesta etapa (ver abaixo)** |
| Fila/histórico | Histórico de reprodução, "recently played", import de likes do YouTube | **Implementado nesta etapa**: `MusicHistoryEntry` (Room) + seção "Reproduzidas recentemente" na tela de Música | Resolvido para o caso de uso principal (faixas locais); import de likes do YouTube fica fora de escopo |
| Integrações externas | Spotify/Apple Music/Tidal import, Last.fm/ListenBrainz scrobble, Discord Rich Presence, Android Auto, Chromecast | **Scrobble implementado nesta etapa**: Last.fm (`auth.getMobileSession` + `track.scrobble`, API oficial) e ListenBrainz (User Token pessoal, `submit-listens`), com critério oficial de elegibilidade (faixa >30s, reproduzida de fato por ≥50% ou 4min) | Import de Spotify/Apple é legalmente mais delicado (reverse-engineering de API privada) — **não implementado, ver seção de licença**. Discord Rich Presence/Android Auto/Chromecast fora de escopo por ora |
| Equalizador | DSP próprio + banco de dados AutoEq | **Implementado nesta etapa**: `EqualizerController` sobre `android.media.audiofx.Equalizer` (nativo Android), sliders por banda no player, **configurações persistidas entre reinícios (DataStore)** | Sem banco AutoEq (fora de escopo) |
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
  documentadas. **Implementado nesta etapa.** Last.fm exige API key+secret
  próprios do usuário (criados em `last.fm/api/account/create`, mesmo
  padrão já usado para a YouTube Data API v3); a senha do usuário é enviada
  uma única vez (auth.getMobileSession, fluxo oficial para apps móveis) e
  nunca é armazenada — só a session key resultante. ListenBrainz usa apenas
  o User Token pessoal do usuário (`listenbrainz.org/profile/`), sem
  registro de aplicação.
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
   na barra superior). **Configurações (ligado/desligado + nível de cada
   banda) persistidas em DataStore** (`data/EqualizerSettings.kt`) e
   reaplicadas automaticamente ao reabrir o app. Compilado e validado via
   CI (GitHub Actions) — **não testado em aparelho físico ainda**; o
   layout do slider vertical (rotacionado) é especialmente recomendável
   de revisar visualmente em aparelho antes de considerar essa parte
   visualmente concluída.
4. **Scrobble Last.fm + ListenBrainz** no Android:
   - `data/LastFmApi.kt` — assinatura oficial de chamadas (MD5 sobre
     parâmetros ordenados + secret), login via `auth.getMobileSession`
     (fluxo oficial para apps móveis, sem navegador embutido) e
     `track.scrobble`.
   - `data/ListenBrainzApi.kt` — `submit-listens` (listen_type "single")
     autenticado com o User Token do usuário via header `Authorization`.
   - `data/ScrobbleSettings.kt` — credenciais e sessões persistidas em
     DataStore; a senha do Last.fm nunca é salva, só a session key
     retornada pela API.
   - Integrado em `PlaybackViewModel`: cada faixa tocada é rastreada
     (tempo efetivamente reproduzido, não cronômetro de parede — pausas e
     buscas não contam), e o scrobble só é enviado uma vez por reprodução,
     seguindo o critério oficial (idêntico nas duas plataformas): faixa
     com mais de 30s, reproduzida por pelo menos metade de sua duração ou
     4 minutos, o que ocorrer primeiro.
   - Nova tela `ScrobbleScreen` (Configurações → Scrobble) para conectar/
     desconectar cada serviço e ligar/desligar individualmente.
   - Compilado e validado via CI (GitHub Actions) — **não testado com
     contas reais de Last.fm/ListenBrainz em aparelho físico ainda**; a
     validação completa do fluxo de login/scrobble depende de credenciais
     reais de um usuário, que só podem ser verificadas em teste manual.

5. **Playlists de usuário** no Android — `PlaylistEntity`/`PlaylistItemEntity`
   (Room, schema v5 → v6), tela "Playlists" (criar/excluir, tocar tudo),
   tela de detalhe de cada playlist, e ação "Adicionar à playlist" em cada
   faixa na tela de Música (bottom sheet). Implementação 100% local, sem
   nenhuma dependência externa ou de licença. Compilado e validado via CI
   (GitHub Actions) — **não testado em aparelho físico ainda**.

6. **Reordenar faixas dentro de uma playlist** — botões subir/descer em
   cada item de `PlaylistDetailScreen`, trocando o campo `position` com o
   vizinho (`PlaylistRepository.swapPositions`). Escolhido no lugar de
   arrastar-e-soltar por ser uma interação simples de verificar pela
   leitura do código, sem depender de teste de gesto em aparelho físico
   para ter confiança razoável de que funciona. Compilado e validado via
   CI (GitHub Actions) — **não testado em aparelho físico ainda**.

7. **Busca/filtro na tela de Música** — campo de busca client-side que
   filtra a lista local por título, artista ou álbum em tempo real; útil
   para bibliotecas grandes. Mostra mensagem quando a busca não encontra
   nada.
8. **Limpar histórico** — botão "Limpar" na seção "Reproduzidas
   recentemente", usando o `MusicHistoryDao.clear()` que já existia desde
   a implementação do histórico mas não tinha UI.

Ambos compilados e validados via CI (GitHub Actions) — **não testados em
aparelho físico ainda**.

9. **Embaralhar e repetir** no player — o ExoPlayer/MediaController já
   suportava `shuffleModeEnabled` e `repeatMode` nativamente, mas isso
   nunca estava exposto na UI. Adicionados botões no `PlayerScreen`
   (embaralhar, e repetir com três estados: desligado/todos/uma faixa),
   refletidos em `PlaybackState`. Baixo risco: usa só API nativa do
   player, sem lógica de fila customizada. Compilado e validado via CI
   (GitHub Actions) — **não testado em aparelho físico ainda**.

10. **"Tocar tudo" e "Embaralhar"** na tela de Música — botões na barra
    superior que tocam a lista filtrada atual (respeitando a busca) como
    fila, via `playQueue` já existente; "Embaralhar" ativa
    `shuffleModeEnabled` e começa por uma faixa aleatória.
11. **Renomear playlist** — completa o CRUD de playlists (só havia
    criar/excluir); diálogo reutilizável tanto na lista quanto na tela de
    detalhe de cada playlist.

Itens 10 e 11 compilados e validados via CI (GitHub Actions) — **não
testados em aparelho físico ainda**.

## Próximos passos sugeridos (não implementados, aguardando prioridade)

1. Resolução de faixa por link ("cole um link e toca").
2. Download offline / crossfade entre faixas.
