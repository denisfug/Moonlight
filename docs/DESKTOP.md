# Moonlight Desktop (Windows e Linux)

Pasta `desktop/`. Decisão de 27/12/2026: a tela de PC em C++ (`src/`) desenhava tudo pelo processador,
travava em computadores simples e não chegava ao acabamento pedido. O Desktop passou a ter projeto próprio em
Electron, que usa a placa de vídeo. O Android não mudou. O PS4 continua em `src/`, parado a pedido do usuário.

## Auditoria do que existia

| Função da versão antiga | No Desktop novo |
|---|---|
| Fontes no protocolo do Stremio, ficha, episódios, links | Mantida, com loja, próximo episódio e "Continuar" |
| Audius, Internet Archive, Jamendo, Openverse, Deezer (prévia), rádios, Subsonic | Mantida |
| YouTube Music só como resultado, abrindo no site | Toca dentro do app desde 2.0.1 (`main/youtube.js`), por decisão do dono do projeto |
| Músicas e vídeos do computador | Mantida, com capas e mais formatos |
| Canais por lista M3U | Mantida, em Biblioteca > Ao vivo |
| Favoritos e histórico | Mantida; dados antigos são trazidos na primeira abertura |
| Jogos (três abas com texto) | Refeita e funcional |
| Controle pelo celular por QR code | **Ainda não portada** |
| Conta Google por código | **Não portada**: só servia para listar metadados |
| JioSaavn (só metadados) | Retirada: nada nela tocava |

## Arquitetura

- `main/`: rede, arquivos, fontes, jogos e players. `ui/`: telas (Preact + htm, sem etapa de build).
- A tela não acessa disco nem Node: tudo passa por uma lista fechada de pedidos (`api` em `main/index.js`).
- Música, vídeo e jogos têm motores separados (`ui/player.js`, `ui/video.js` + `main/mpv.js`, `main/games.js`).
  Compartilham só favoritos, histórico, busca e os componentes visuais (`ui/core.js`).
- Vídeo toca na janela; formato que o Chromium não abre (HEVC, AC3, AVI...) vai para o mpv, que devolve onde parou.

## Jogos

1. **Identificar**: `scan()` lê a pasta que a pessoa escolhe. Steam e Epic são lidas dos arquivos que elas deixam no PC.
2. **Reconhecer**: por extensão; ISO por dentro (PS1, PS2, PSP, GameCube); zip só pelo índice.
3. **Organizar**: `jogo.json` na pasta do jogo ou `games.json` na raiz: `name, description, category, author, license, cover, path|url, gamepad`.
4. **Navegador**: pasta, zip ou página com `index.html`. O resto não é tratado como jogo de navegador.
5. **Abrir**: servidor em 127.0.0.1, porta sorteada e endereço secreto por jogo (`file://` quebra módulos, WebAssembly e som).
6. **Jogar**: página com o jogo, controle convertido em teclas (configurável) ou direto.
7. **Voltar**: botão que traz o Moonlight para a frente, exatamente onde estava; conta o tempo jogado.

Emuladores não vêm no app. O Lab encontra os instalados e `ENGINES` em `main/games.js` é o ponto para adicionar outros.
Nada baixa jogos. A pasta de jogos do usuário ainda não foi enviada: nenhum jogo vem cadastrado.

## Conferir

`cd desktop && npm ci && npm test && npm start`. O fluxo `build-desktop.yml` abre o programa num Windows com internet,
percorre as áreas e publica as telas no branch `ci-desktop`.
