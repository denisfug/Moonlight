# Moonlight — Reconstrução do Produto (Android + Desktop)

Documento vivo desta etapa de reestruturação completa do Moonlight (pedido do
usuário em 2026-12-19). Escopo atual: **Android e Desktop (Windows/Linux)**.
**PS4 está fora de escopo nesta fase** — nada aqui foi desenvolvido, testado
ou adaptado para PS4; onde o core compartilhado com o PS4 precisou ser
tocado, o comportamento do PS4 foi preservado byte-a-byte.

Esta é a fonte de verdade desta etapa; `docs/ROADMAP.md` e
`docs/MOCHY_MUSIC_COMPARISON.md` continuam como estavam (histórico/PS4).

Regra seguida em todo este documento: só entra aqui o que foi **implementado
e compilado**; o que foi só decidido/planejado fica marcado como tal.

---

## Fase 0 — Inventário (concluída)

### Matriz de licenças dos repositórios de referência

| Repo | Licença | Pode incorporar código? |
|---|---|---|
| Ember | MIT | Sim, com crédito |
| Spotube (KRTirtho/spotube) | AGPL-3.0 | Não — só estudo de comportamento |
| RiMusic | GPL-3.0 | Não — só estudo |
| Finamp | MPL-2.0 | Por arquivo, mantendo MPL nesses arquivos |
| OuterTune | GPL-3.0 | Não — só estudo |
| jellyfin-android | GPL-2.0 | Não — só estudo |
| Fathom | AGPL-3.0 | Não — só estudo |
| Pelagica | GPL-3.0 | Não — só estudo |
| jellyfin-mpv-shim | GPLv3 efetivo | Não — só estudo |
| Mochy-Music | GPL-3.0 | Não — só estudo (já documentado em MOCHY_MUSIC_COMPARISON.md) |

Nota: `SpotubeDev/Spotube` citado no pedido original não existe; o projeto
real é `KRTirtho/spotube`.

### Recuperado do histórico do projeto (research já feita antes desta etapa)

- `docs/MOONLIGHT_MUSIC_RESEARCH.md` (16/nov) já havia avaliado Spotify/Apple
  Music/Tidal/YouTube Music para o core C++ e concluído que **stream completo
  sem DRM é inviável** — continua valendo para extração de stream bruto.
  Controlar o app oficial via SDK (ex.: Spotify App Remote), sem extrair
  nada, é uma categoria diferente e será avaliado separadamente na Fase 2.
- Já integrados e **mantidos sem reimplementação**: Deezer (`src/music/deezer.*`,
  preview 30s), Audius, Internet Archive, e o ranking de relevância portado do
  Rheoson (Apache-2.0).
- Reaproveitável: Cadence (MIT, referência de arquitetura de providers).

### Auditoria do estado atual

- **Logo/identidade**: não existia nenhum arquivo de logo no repositório —
  confirma que precisa ser criado do zero (Fase 1, item 3, em andamento).
- **Intro do Desktop**: já existe e é procedural (`src/app/screens_intro.cpp`,
  sem PNG/vídeo), ~6.2s, tema lua+foguete+traço vermelho. Tinha o problema de
  depender de pausas artificiais de inicialização (corrigido — ver Fase 1).
- **REA**: tentativa de uso bloqueada por checklist automático de segurança
  ("Undermining Oversight"). Não contornado; inventário de Fase 0 feito lendo
  o código-fonte público dos repositórios de referência diretamente.

---

## Fase 1 — Identidade visual e navegação (em andamento)

### Item 1 — Remoção completa da aba Rádio ✅ implementado e compilado

- **Android**: removida a entrada "Rádio" da navegação principal, a
  `RadioScreen` (composable), a rota `"radio"` e o `RadioViewModel`.
- **Desktop/PS4 (core compartilhado)**: removida a entrada "Radios" da barra
  lateral, o registro da tela (`roots_[Section::Radio]`) e a opção "Seção
  Radios" das Configurações (`settings.showRadio`).
  O motor de rádio (`radio::RadioBrowser`/`Favorites`, `App::playStation`,
  `App::station`) **foi mantido** porque o Light Tester do PS4
  (`screens_tester.cpp`, fora de escopo) depende dele para seu teste de
  stream — remover teria exigido renumerar/mexer num arquivo exclusivo de
  diagnóstico do PS4, que não deve ser tocado nesta fase.
  `App::visible()` agora exclui `Section::Radio` incondicionalmente, então a
  navegação por teclado/gamepad nunca alcança o slot vazio.

### Item 2 — Intro do Desktop sem duração artificial ✅ implementado e compilado

- Causa raiz real encontrada: `App::init()` tinha **~3.8s de
  `platform.sleepMs(...)` incondicionais**, intercalados com
  `platform.notify(...)` de diagnóstico — pausas que existem só para espaçar
  notificações legíveis durante debug em PS4 físico, mas que rodavam em
  **qualquer plataforma**, inclusive Desktop, onde não havia nenhum
  carregamento acontecendo ali. Era espera 100% artificial, antes mesmo da
  vinheta de abertura começar.
- Corrigido: essas pausas agora só rodam quando `platform.name() == "ps4"`.
  Comportamento do PS4 fica idêntico; Desktop/Windows deixam de ter esse
  atraso.
- A vinheta animada (~6.2s, puramente procedural, pode ser pulada a qualquer
  momento com X/O/Triângulo) foi mantida como peça de identidade visual
  deliberada — o carregamento real (fontes, settings, biblioteca local) já
  termina antes dela ser empurrada na pilha (`App::showIntroIfEnabled()` só é
  chamada depois de `App::init()` retornar `true`), então não há mais
  nenhuma espera de carregamento disfarçada de animação.
- **Testado localmente**: `make test` (SDL2 instalado neste ambiente),
  228 testes, 1 falha pré-existente e não relacionada
  (`account_ensure_initialized_is_idempotent`, confirmada falhando
  identicamente no commit anterior a esta mudança — não investigada agora).
- **Compilado e validado via CI** (GitHub Actions, Android + Windows) e
  **localmente** (build host + suíte de testes) — não testado em aparelho
  físico nem no PS4 (fora de escopo).

### Item 3 — Identidade visual própria (logo, ícones, cores, tipografia)

**Cores e tipografia: já existiam, prontas e já compartilhadas** entre
Android (`ui/theme/Theme.kt`) e Desktop/PS4 (`src/ui/theme.hpp`) — paleta
"espacial" (preto profundo, roxo escuro, lilás, "Rocket Red") + fonte Outfit
em ambas as plataformas. Isso já batia com a referência de logo que você
mandou (lua + foguete vermelho sobre roxo/preto) quase exatamente — nenhuma
mudança necessária aqui, só confirmado e documentado.

**Logo/ícones — implementado e compilado** a partir da arte de referência
(lua crescente + foguete vermelho) que você enviou:
- **Android**: ícone adaptável de verdade (`mipmap-anydpi-v26/ic_launcher.xml`
  + `ic_launcher_round.xml`), com camada de fundo (gradiente radial nas cores
  do tema) e camada de frente (a arte com o fundo recortado para transparência,
  centralizada na zona segura) — substitui o antigo ícone placeholder "M"
  azul genérico. Ícones legados (`ic_launcher.png`/`ic_launcher_round.png`)
  também regenerados em todas as densidades (mdpi–xxxhdpi) para compatibilidade
  com launchers antigos (API < 26).
- **Windows**: `assets/icons/moonlight.ico` (6 tamanhos, 16–256px) embutido no
  `moonlight_win.exe` via recurso `.rc` compilado pelo `windres` do toolchain
  MinGW já existente no projeto. **Validado localmente de ponta a ponta**
  replicando exatamente os passos do CI (toolchain MinGW + SDL2-devel-mingw):
  o `.exe` final contém a seção `.rsrc` com os 6 ícones embutidos.
- **Linux**: gerado `assets/icons/moonlight_linux_256.png`, mas **não foi
  ligado em tempo de execução** (`SDL_SetWindowIcon`) nem empacotado — o
  projeto hoje não tem CI nem empacotamento para Linux (só existe
  `build-windows.yml` e `build-android.yml`; o build "host" roda sem levar
  uma pasta de assets junto, então um ícone de janela carregado de arquivo
  quebraria silenciosamente nessa configuração atual). Fica registrado como
  pendência real: ligar o ícone da janela e decidir o empacotamento Linux
  (AppImage/.deb/`.desktop`) é trabalho novo, não uma correção pontual.

Compilado e validado via CI (GitHub Actions, Android) e localmente
(cross-compile completo com o toolchain MinGW real, replicando o CI do
Windows) — não testado em aparelho físico.

### Item 4 — Navegação principal: Música, Filmes, Séries ✅ implementado e compilado (forma da navegação)

**Android**: barra inferior reduzida a `Música / Filmes / Séries` (3 itens; era
`Início / Música / Filmes / Séries / Biblioteca`, 5). O app agora abre direto
em "Música" (`NavHost startDestination = "music"`, era `"home"`). As rotas e
telas `HomeScreen`/`LibraryScreen` continuam existindo no código (não foram
apagadas), só saíram da barra.

**Desktop/PS4 (compartilhado, não-PS4-exclusivo)**: `kNav[]` (ícones do
sidebar) reduzido a `Música / Filmes / Séries / Configurações` (4; era 11:
Início, Música, Filmes, Séries, Vídeos, Canais, Biblioteca, Jogos, Apoie,
Fontes, Configurações). `App::visible()` passou a restringir também o ciclo
de setas/gamepad (`App::step()`) às mesmas 4 seções — antes só escondia
Rádio. A seção inicial (`section_`) mudou de `Section::Home` para
`Section::Music`, espelhando o Android. As 7 seções retiradas do sidebar
(`makeHome`, `makeVideos`, `makeLive`, `makeLibrary`, `makeGames`,
`makeSupport`, `makeSources`) **continuam existindo e compilando
normalmente** — nenhuma tela foi apagada — e passaram a ser alcançáveis por
dentro de **Configurações**, como 7 itens novos na lista (mesmo padrão já
usado por "Light Tester"/"Testar vídeo"/"Problemas ao reproduzir": `app.push(...)`).
Isso evita o único risco real dessa mudança (ciclo de setas cair num slot de
sidebar que não existe mais e crashar em `App::current()`), porque
`visible()` e `kNav[]` ficaram consistentes entre si.

**Achado importante, registrado para orientar o Item 5**: no Android, o
`CatalogScreen` (tela real de Filmes/Séries) **não tem clique nos itens, nem
favorito, nem progresso** — e `LibraryItem` nunca é inserido em lugar nenhum
no banco. Ou seja, a tela "Biblioteca" do Android hoje mostra listas
permanentemente vazias; não existe conteúdo real para "fundir" em
Filmes/Séries ainda, só rótulos. Já no Desktop, o sistema é real e
funcional: `Library::toggleFavorite`/`continueWatching` são alimentados de
verdade por `screens_media.cpp` (tela de detalhe usada por filmes/séries).
Essa assimetria é esperada (Desktop é mais maduro nessa parte) e significa
que a fusão de conteúdo (favoritos/continuar assistindo/histórico dentro de
cada uma das 3 áreas, em vez de uma aba "Início"/"Biblioteca" separada) é
trabalho de conteúdo real — isso é o Item 5 ("telas principais... com
conteúdo, hierarquia visual e estados completos"), não uma renomeação de
rótulos. Este item 4 resolveu a **forma** da navegação (só 3 áreas +
Configurações, nos dois sistemas); o Item 5 resolve o que cada área mostra.

Validado localmente: `make`/`cmake --build` (Desktop, `ml_ui`/`moonlight_host`)
compila limpo; `./build/moonlight_tests` — mesmas 2 falhas pré-existentes e
não relacionadas já confirmadas via `git stash` A/B contra o commit original
(sem minhas mudanças, a falha é idêntica): `account_ensure_initialized_is_idempotent`
(já conhecida) e, nova observação, um **segfault pré-existente** logo no
início do teste `theme_light_dark_and_persisted`, aparentemente ligado à
mesma causa de `font_render_and_wrap` falhar (carregamento de fonte via
`assetsDir()`/fixtures neste ambiente de build) — não investigado a fundo
agora, fora do escopo desta etapa, mas registrado aqui para não ser
confundido com uma regressão desta mudança. CI do Android (GitHub Actions)
verde. Nada testado em aparelho físico ou PS4.

### Item 5 (Android) — Filmes/Séries ganham conteúdo real ✅ implementado e compilado (CI)

Fecha a lacuna descrita no item 4 (CatalogScreen sem clique/favorito/progresso):

- **MetaDetailScreen** (nova tela): pôster, sinopse, elenco, direção, ano,
  avaliação, gêneros, temporadas/episódios — tudo vindo do `fetchMeta` do
  protocolo Stremio que já existia (só não tinha UI). Favoritar grava de
  verdade via `LibraryRepository` (existia em `Library.kt`, pronto, nunca
  instanciado por nenhuma tela).
- "Assistir"/"Ver fontes" chama `fetchPlayableStreams` de verdade; mostra
  estado honesto ("nenhuma fonte com stream reproduzível") quando não há URL
  direta — nunca finge que tocaria. Torrent/YouTube reconhecidos, nunca
  reproduzidos (mesma política do Desktop).
- **VideoPlayerScreen** (nova tela): ExoPlayer/Media3 real (já era
  dependência do app) + `PlayerView` com controles padrão. Retoma de onde
  parou e grava progresso a cada ~5s e ao sair.
- **CatalogScreen**: pôsteres agora clicáveis → detalhe; ganhou shelves reais
  de "Continuar assistindo"/"Favoritos" filtradas por tipo — primeiro
  conteúdo real movido para dentro de Filmes/Séries (o item 4 resolveu só a
  navegação).

**Deliberadamente fora de escopo** (fica para a Fase 3 — "Módulos de Filmes e
Séries"): seleção de faixa de áudio/legenda, velocidade, PiP, skip-intro,
avanço automático de episódio. O player entregue é a base real (mesmo
ExoPlayer) sobre a qual esse trabalho continua, não uma versão descartável.

Não foi possível compilar localmente (sem Android SDK neste sandbox); 2
iterações via CI do GitHub Actions (1 erro de compilação real — campo
`description` no lugar errado + import de `clickable` ausente — corrigido e
verde na 2ª tentativa). Nada testado em aparelho físico.

**Pendente, mesmo item**: Música (que já tinha uma experiência rica da etapa
anterior — equalizador, playlists, scrobble) e a consistência Desktop
correspondente (Desktop ainda não tem as shelves de Favoritos/Continuar
dentro de Filmes/Séries — ver item 6).

### Item 6 — Consistência Android/Desktop ✅ implementado e compilado (Filmes/Séries)

`CatalogScreen::buildRows()` (Desktop/PS4, `screens_media.cpp`) passou a
injetar as mesmas 2 shelves reais do Android — "Continuar assistindo" e
"Favoritos" — antes de qualquer row de addon, usando
`app.library.continueWatching()`/`favorites()` (já eram reais e
funcionais no Desktop, só ficavam isoladas na tela "Início" retirada da
navegação no item 4) filtradas por tipo. Reaproveita 100% do
grid/seleção/navegação por gamepad já existente — mesmo padrão que a row
"Destaques" do modo demonstração já usava. Compila limpo
(`cmake --build`), CI do Windows verde, mesmas 2 falhas pré-existentes e
não relacionadas no `moonlight_tests` (já documentadas acima).

**Com isso, Android e Desktop chegam ao mesmo ponto para Filmes/Séries**:
navegação reduzida às 3 áreas (item 4), clique → detalhe com
sinopse/elenco/temporadas, favoritar real, "continuar assistindo" real nos
dois sistemas. Diferença que permanece, documentada e não escondida: o
Desktop já reproduz o vídeo de fato quando há stream (sistema de player já
existente, mais maduro); o Android agora também reproduz (player novo via
ExoPlayer, item 5) mas ainda sem seleção de áudio/legenda/velocidade/PiP —
isso é Fase 3 nos dois sistemas.

**Música**: já tinha uma experiência rica construída antes desta etapa de
reestruturação (equalizador, playlists, scrobble Last.fm/ListenBrainz,
busca/filtro, shuffle/repeat, histórico) — não foi deliberadamente
retrabalhada agora porque já atendia "conteúdo, hierarquia visual e estados
completos" do item 5; não há gap equivalente ao que existia em Filmes/Séries
para fechar aqui.

---

## Fase 1 — status geral: itens 1–6 implementados e compilados (ambas as plataformas, onde aplicável)

Pendências conhecidas e documentadas, nenhuma escondida: ícone Linux gerado
mas não ligado em runtime nem empacotado (item 3); player de vídeo sem
áudio/legenda/velocidade/PiP (fica para Fase 3, nos dois sistemas); 2 falhas
pré-existentes no `moonlight_tests` não relacionadas a este trabalho.
Builds de demonstração (Android APK via CI; Windows .exe via CI) prontos
para avaliação visual antes de avançar para a Fase 2 (integrações de
streaming), conforme pedido.

---

## Pós-Fase-1 — nova direção visual (a pedido do usuário, em andamento)

Usuário trouxe 6 imagens de referência no chat: um mockup de app estilo
"Discover/My Courses" (busca em pílula, chips coloridos com ícone circular,
cards com selo "Featured", fundo creme) e 5 logos/mascotes em estilo badge
retrô/vintage (STARS Studio, Ikea-style, Authentic Vintage Apparel, Night
Cat Hamburg, FADEK). Pedido: aplicar essa linguagem visual ao Moonlight já
existente.

**Interpretação explícita (comunicada ao usuário)**: a base escura/
cinematográfica definida na Fase 1 item 3 (`MoonlightSpaceBlack`/
`DeepPurple`/`Lilac`/`RocketRed`) não foi substituída por um tema claro —
isso contradiria o pedido original de "UI escura e cinematográfica,
moderna/elegante". O que foi adotado das referências é a *forma* dos
componentes: busca em pílula, chips bicolor com ícone num círculo sólido,
cards com selo "Featured"/"Recente" no canto.

**Primeiro passo (Android, implementado e compilado via CI)**: topo do
`MusicScreen` redesenhado — campo de busca arredondado, nova
`MusicQuickChipsRow` (Tocar tudo/Embaralhar/Playlists/Biblioteca, todos
ligados a ações reais que já existiam na TopAppBar) e `MusicDiscoverCard`
(capa + título/artista + selo, substituindo a fileira de chips de texto
puro da seção "Reproduzidas recentemente"). Tokens de cor em `Theme.kt`
passaram de `private` para `internal` para serem reaproveitados fora do
arquivo do tema.

**Segundo passo (Android + Desktop, implementado e compilado via CI,
dez/2026)** — retomado após a pausa para a auditoria do YouTube Music e a
análise de gaps do Mochy Music, a pedido explícito do usuário ("Sim,
estender pra Filmes/Séries e Desktop"):

- **Android (`CatalogScreen`, Filmes/Séries)**: mesmo busca em pílula +
  fileira de chips bicolor (generalizada de `MusicQuickChipsRow` para
  `QuickChipsRow`, reutilizável, não duplicada) com ações reais
  (Continuar/Favoritos/Fontes/Atualizar); os cards de pôster passaram a
  usar `DiscoverCard` (generalizado de `MusicDiscoverCard`, aspecto 2:3
  em vez de quadrado) com selo "Continuando"/"Favorito" nas prateleiras de
  Continuar assistindo/Favoritos — essas prateleiras antes usavam
  `LibraryShelf` (pôster + nome, sem selo), removido por ficar sem uso.
- **Desktop (`CatalogScreen`, Filmes/Séries)**: `drawPosterCard` ganhou um
  parâmetro `badge` opcional (selo arredondado no canto superior esquerdo,
  mesmo estilo do selo "DEMONSTRACAO" já usado em `DetailScreen`); as
  linhas de Continuar assistindo/Favoritos (já existentes desde a Fase 1,
  item 6) agora desenham esse selo. A Música no Desktop já tinha seu
  próprio mecanismo de selo (fonte YouTube/JioSaavn em `screens_music.cpp`)
  de uma sessão anterior, então não foi alterada aqui.

**Ainda não feito** (se o usuário quiser ir além): o campo de busca em
pílula e a fileira de chips coloridos no Desktop (mudança maior na UI
imperativa em Canvas, mais arriscada — avaliada mas não feita nesta
passada); e, se o usuário gostar da direção, considerar um mascote próprio
do Moonlight (nos moldes do "FADEK" mostrado) para estados vazios/
onboarding — ainda não decidido, não implementado.

---

## Auditoria e correção — integração Google/YouTube Music (dez/2026)

A expansão visual (seção acima) foi **pausada a pedido do usuário** para
investigar por que ele não conseguia conectar o YouTube Music. Resultado
completo da investigação e das correções abaixo.

### O que existe de fato (nunca é "YouTube Music" de verdade)

Nem Android nem Desktop acessam a biblioteca real do YouTube Music (curtidas,
playlists do YTMusic, histórico) — **essa API não é pública**. O que existe:

- **Android**: login Google (Google Sign-In) + escopo `youtube.readonly` +
  **YouTube Data API v3** pública (`playlists.list?mine=true`,
  `playlistItems.list`) — ou seja, as playlists *regulares* do YouTube do
  usuário, não a biblioteca do YouTube Music. Isso já estava corretamente
  documentado em comentários no código e nunca foi anunciado como "YouTube
  Music" em nenhuma tela.
- **Desktop/PS4**: Device Authorization Grant (RFC 8628) com as credenciais
  públicas do "YouTube TV" (as mesmas usadas por Kodi/LibreELEC e outros
  players open-source) para obter um token OAuth real, usado depois em
  chamadas ao **InnerTube** (`music.youtube.com/youtubei/v1/search` e
  `/browse`) — a API interna/não documentada que o site e os apps do YouTube
  Music usam. É assim que o Desktop consegue buscar e (quando logado) listar
  curtidas/playlists reais do YouTube Music — mas é um endpoint privado,
  descoberto por engenharia reversa, fora do que a YouTube Data API v3 cobre.

### ⚠️ Achado que precisa de uma decisão sua (não decidi sozinho)

O recurso de Desktop acima — login Google + biblioteca do YouTube Music via
InnerTube — é exatamente o tipo de coisa que você pediu para eu **não**
construir daqui para frente ("não usar endpoints privados obtidos por
engenharia reversa"). Ele já existia antes desta auditoria (não foi criado
agora) e tecnicamente funciona bem — mas não é uma API oficialmente suportada
pelo Google, pode quebrar sem aviso, e é uma zona cinzenta em relação aos
termos de uso. A busca anônima por metadados (sem login) é bem mais segura:
é o mesmo tipo de chamada que o próprio site faz para visitantes não
logados, só para descoberta de músicas.

Não removi nem desliguei nada disso — só corrigi um bug real nele (abaixo).
Três caminhos possíveis, pra você escolher:
1. Manter como está, deixando claro na UI que é um método não-oficial.
2. Manter só a busca anônima (metadados/descoberta) e remover a parte de
   login + biblioteca pessoal via InnerTube.
3. Remover todo o InnerTube e, se quiser algo equivalente ao Android, trocar
   por YouTube Data API v3 (OAuth oficial) — mas aí é só playlists regulares
   do YouTube, nunca a biblioteca do YouTube Music.

### Causa mais provável do "não consigo conectar" (Android)

Builds de debug (inclusive as geradas pela CI) usam
`com.moonlight.android.debug` como package name (`applicationIdSuffix =
".debug"`), mas o Android OAuth Client ID no Google Cloud Console só
reconhece o app pelo par **(package name + SHA-1 do keystore)**. Se só
`com.moonlight.android` (release) estiver cadastrado lá, o login com a APK
de debug falha — normalmente com `ApiException` código 10
(`DEVELOPER_ERROR`) — antes mesmo de chegar ao escopo do YouTube.
**Isto depende de uma ação sua no Google Cloud Console** (cadastrar um
segundo OAuth Client ID Android para `com.moonlight.android.debug` + o
SHA-1 do keystore de debug, ou assinar a APK de teste com o keystore de
release) — não inventei nem alterei nenhuma credencial.

### Bugs reais corrigidos (Android)

1. `GoogleAuth.fetchAccessToken` nunca tratava `UserRecoverableAuthException`
   — a tela de consentimento do escopo YouTube nunca aparecia na primeira
   vez. Corrigido: o `AccountViewModel` agora detecta essa exceção e expõe
   um `Intent` que a tela abre num segundo `ActivityResultLauncher`.
2. Falha ao buscar token/playlists era **totalmente silenciosa** — sem
   estado de erro, sem log, a lista só ficava vazia para sempre. Corrigido:
   novo estado `PlaylistsState` (Idle/Loading/Loaded/NeedsConsent/Error) com
   mensagem legível.
3. `hasYouTubeScope()` existia mas nunca era chamado — nada distinguia
   "conta Google logada" de "escopo YouTube concedido". Corrigido: checado
   antes de tentar a API.
4. Reiniciar o app restaurava "Connected" mas nunca recarregava as
   playlists — ficavam vazias até um novo login manual. Corrigido.
5. Erros HTTP da API mostravam só "HTTP 403" — agora extrai a mensagem
   estruturada do Google (`error.message`/`error.errors[].reason`).
6. UI agora mostra, por capacidade: conta Google conectada (ou não),
   playlists disponíveis (ou erro/precisa autorizar), última sincronização,
   e um aviso explícito de que **não há reprodução nativa** do YouTube/
   YouTube Music — só metadados.

### Bugs reais corrigidos (Desktop)

1. Na tela de Configurações, tentar "reconectar" com um token só *expirado*
   (não revogado) sempre iniciava um Device Flow novo do zero (abrir URL,
   digitar código de novo) — `ytauth::refresh()` já existia e já era
   testado, mas nunca era chamado daqui. Corrigido: tenta renovar em
   silêncio primeiro; só pede autorização nova se o refresh de fato falhar.

### Testes criados

- **Android**: nenhuma dependência de teste existia no módulo. Adicionadas
  (`junit`, `kotlinx-coroutines-test`, `okhttp3:mockwebserver`) + novo
  arquivo `YouTubePlaylistsApiTest.kt` (5 casos: parse de sucesso, lista
  vazia, erro estruturado do Google, fallback sem JSON, itens de playlist
  ignorando entradas sem videoId) — todos usando `MockWebServer`, sem
  nenhuma conta Google real. Novo step `testDebugUnitTest` na CI (não
  existia nenhum antes) — confirmado rodando e verde.
- **Desktop**: já existiam testes de `ytauth`/`ytmusic`/`youtube`
  (`tests/test_ytauth.cpp` etc.) cobrindo os estados de sessão e
  armazenamento — continuam passando após a correção do `googleAction()`.

### O que ainda depende de você

- Cadastrar (ou confirmar) o OAuth Client ID Android para o package de
  debug `com.moonlight.android.debug` no Google Cloud Console, com o SHA-1
  do keystore de debug usado pela CI — sem isso, o login Google nunca vai
  completar na APK de debug.
- Decidir um dos 3 caminhos acima para o recurso de biblioteca do YouTube
  Music via InnerTube no Desktop.
- Você ainda não testou o Moonlight no PC — a CI passando não substitui
  esse teste manual; as correções acima foram validadas por build + testes
  automatizados, não por uso real no Windows/Linux.

---

## Fases 2–5 — não iniciadas
