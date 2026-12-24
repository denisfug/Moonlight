<div align="center">

<img src="docs/img/logo.png" width="180" alt="Logo do Moonlight: uma lua e um foguete">

# Moonlight

**Música, filmes e séries num app só, com cara de desenho.**

[![Versão](https://img.shields.io/github/v/release/denisfug/Moonlight?label=vers%C3%A3o&color=F9C04E)](https://github.com/denisfug/Moonlight/releases/latest)
[![Android 8+](https://img.shields.io/badge/Android-8%2B-A9C2F7)](https://github.com/denisfug/Moonlight/releases/latest)
[![Licença GPL-3.0](https://img.shields.io/badge/licen%C3%A7a-GPL--3.0-F9AFC3)](LICENSE)

### Baixar

[**📱 Android**](https://github.com/denisfug/Moonlight/releases/latest/download/Moonlight.apk) &nbsp;·&nbsp; [**💻 Windows** (teste)](https://github.com/denisfug/Moonlight/releases/latest/download/Moonlight-Windows.zip) &nbsp;·&nbsp; [**🎮 PS4** (teste)](https://github.com/denisfug/Moonlight/releases/latest/download/Moonlight-PS4.pkg)

<img src="docs/img/telas.png" width="820" alt="Telas do Moonlight: música, player, estilos do player e conta">

</div>

## Como instalar no Android

1. Toque em **Android**, ali em cima, e abra o arquivo.
2. Se o celular pedir, permita instalar apps do seu navegador.
3. Toque em **Instalar**.

Depois disso, o próprio app avisa quando sai versão nova. Também dá para procurar em **Conta > Atualizar o Moonlight**.

## O que ele faz

**Música**

- Toca o que está no celular e o que você busca no YouTube Music
- Página do artista com discografia e história
- Letra sincronizada, fila, playlists e equalizador
- Seis estilos de player, do Moonlight ao disco de vinil
- No fim da música, o volume baixa até sumir e a próxima sobe
- Traz playlists do Spotify e registra no Last.fm e no ListenBrainz

**Filmes e séries**

- Catálogos por addons do Stremio, com quantos links você quiser de uma vez
- Guarda onde você parou e os seus favoritos
- Manda o vídeo para a TV por Chromecast ou Google TV
- Opções de outros serviços abrem no app deles

O Moonlight não hospeda nem oferece filmes, séries ou músicas. As fontes são escolhidas por você: use só as que tem direito de acessar. Links de torrent não são reproduzidos.

## Plataformas

| Plataforma | Situação |
|---|---|
| Android | Pronto para usar |
| Windows | Versão de teste. Música e catálogo funcionam, vídeo ainda não |
| PlayStation 4 com GoldHEN | Versão de teste |

Detalhes das versões de PS4 e PC em [docs/PS4_E_PC.md](docs/PS4_E_PC.md).

## Compilar o app Android

Precisa do JDK 17 e do Android SDK 34.

```bash
cd android
./gradlew assembleRelease
```

O APK sai em `android/app/build/outputs/apk/release/`. Para publicar uma versão: **Actions > Publicar versão > Run workflow**.

| Pasta | O que tem |
|---|---|
| `android/` | App Android, em Kotlin e Jetpack Compose |
| `src/` | Versões de PC e PS4, em C++17 |
| `tools/intro/` | Script que desenha a abertura e os ícones |
| `docs/` | Decisões e detalhes técnicos |

## Licença

[GPL-3.0](LICENSE). Bibliotecas e referências em [NOTICE.md](NOTICE.md).
