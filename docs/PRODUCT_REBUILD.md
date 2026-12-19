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

### Itens 4–6 (navegação Música/Filmes/Séries, telas principais, consistência Android/Desktop) — não iniciados

---

## Fases 2–5 — não iniciadas
