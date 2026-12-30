# Componentes de terceiros

O app Android usa bibliotecas e referências abaixo.

| Componente | Licença | Uso |
|---|---|---|
| [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) | GPL-3.0-or-later | Busca e áudio do YouTube Music (InnerTube) |
| [Haze](https://github.com/chrisbanes/haze) | Apache-2.0 | Blur da barra e do mini-player |
| [Alfa Slab One](https://fonts.google.com/specimen/Alfa+Slab+One) | OFL-1.1 | Fonte dos títulos |
| [LRCLIB](https://lrclib.net) | API pública | Letras |

Como o NewPipeExtractor é GPL-3.0, **distribuir o APK a outras pessoas exige
publicar o código-fonte do app sob GPL-3.0**. É o que este repositório faz (ver LICENSE).

Mochy Music (GPL-3.0) e RiMusic (GPL-3.0) serviram de referência de funcionalidades;
nenhum arquivo deles foi copiado.

## Versão de PC (Windows)

| Componente | Licença | Uso |
|---|---|---|
| [SDL2](https://libsdl.org) | zlib | Janela, teclado, mouse, controle e som |
| [libmpv](https://mpv.io) | GPL-2.0-or-later (inclui FFmpeg) | Vídeo e arquivos de música que não são MP3. DLL separada, compilada por [shinchiro/mpv-winbuild-cmake](https://github.com/shinchiro/mpv-winbuild-cmake) |
| Cabeçalhos do mpv (`third_party/mpv`) | ISC | Compilação |
| [libwebp](https://chromium.googlesource.com/webm/libwebp) (`third_party/libwebp`) | BSD-3-Clause | Capas em WebP (PC e PS4), só o decodificador |

## Desktop (`desktop/`)

Electron (MIT), Preact e htm (MIT / Apache-2.0), hls.js (Apache-2.0), Lucide (ISC), fflate (MIT), music-metadata (MIT), YouTube.js (MIT),
fontes Outfit e Bricolage Grotesque (OFL-1.1). O instalador do Windows inclui o mpv (GPL-2.0-or-later), como programa separado.

## PS4 (`src/`)

Mbed TLS (Apache-2.0), minimp3 (CC0), stb (domínio público), qrcodegen (MIT), libwebp (BSD-3-Clause), fontes Outfit e Bricolage Grotesque (OFL-1.1), compilado com o OpenOrbis.

- **GoldHEN Plugins SDK** (MIT, © 2022 GoldHEN): trecho em `third_party/goldhen`, que dá acesso a `/data` e ao pendrive no PS4.
- **FAAD2** 2.11 (GPL-2.0-or-later): decodificador AAC do PS4, em `third_party/faad2`.
