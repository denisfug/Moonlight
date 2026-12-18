# Auditoria de compatibilidade — Moonlight Account (Desktop/PS4)

Levantamento inicial (abaixo) foi feito somente leitura, sem tocar em `src/`.
**Desde então, a implementação descrita em "Próximos passos" já foi feita** —
ver `docs/ROADMAP.md` ("Moonlight Account — Desktop (01.50+)") para o estado
atual (compilado, testado no PC, não testado em hardware PS4).

## O que já existe no Desktop/PS4 (C++)

### 1. Autenticação Google — mais madura que a versão Android nova

`src/music/ytauth.hpp/.cpp` já implementa OAuth2 **Device Authorization
Grant** (RFC 8628): fluxo sem navegador, adequado para PS4 (que não tem
browser) e também funcional no Desktop. Está **totalmente wired**:

- `App::ytSession` (campo público em `src/app/app.hpp:121`) — sessão
  compartilhada carregada no boot (`app.cpp:202`) e salva via
  `ytauth::saveSession`.
- Tela de login em `screens_misc.cpp` (device code, polling, estado
  pendente/ativo/expirado) e consumo em `screens_music.cpp` para chamadas
  autenticadas ao YouTube Music (InnerTube).
- Sessão: `accessToken`, `refreshToken`, `expiresAt`, `accountName`,
  `accountEmail` — já é, na prática, um proto-modelo de "conta" por sessão
  de app.

**Diferença da nova implementação Android:** o Android usa Google Sign-In
nativo (SDK `play-services-auth`), mais adequado a um aparelho com tela/
browser e melhor UX mobile. O Desktop/PS4 usa Device Flow por não ter
(ou não precisar expor) um browser do sistema. **Isto é intencional, não
uma inconsistência** — ambos os fluxos terminam no mesmo formato de sessão
(token + refresh + e-mail), que é o que importa para unificar depois.

### 2. Biblioteca/histórico/progresso — já espelhado 1:1 com Android

`src/library/library.hpp` (`LibraryItem`, favoritos, histórico, progresso,
`exportJson()/mergeFrom()`) é exatamente o modelo que `android/.../data/Library.kt`
já replica campo a campo. Mecanismo de sync manual (exportar/importar JSON,
last-write-wins por `updatedAt`) idêntico nas duas plataformas.

### 3. Fontes de catálogo (addons Stremio) — protocolo idêntico

`src/addons/protocol.hpp/.cpp` + `source_manager.hpp/.cpp` é o mesmo
protocolo que acabamos de portar para Android
(`android/.../data/addon/StremioProtocol.kt` +
`AddonSourceManager.kt`). Mesmas regras de segurança nos dois lados:
apenas `StreamKind::Url` é reproduzido; torrent/YouTube são reconhecidos
no parser mas nunca tocados.

### 4. Fontes de música — parcialmente equivalente

Desktop tem: Subsonic/Navidrome (`music/subsonic.hpp`), Internet Archive
(`music/archive.hpp`), Audius (`music/audius.hpp`), YouTube Data API v3
metadados (`music/youtube.hpp`), YouTube Music via InnerTube
(`music/ytmusic.hpp`, exige sessão ytauth), JioSaavn, Openverse.

Android (recém-implementado): Subsonic/Navidrome, Internet Archive, Audius,
YouTube Data API v3. **Ainda não portado**: YouTube Music via InnerTube —
deixei de fora deliberadamente nesta etapa porque usar InnerTube (API não
documentada publicamente, não-oficial) é uma decisão que vale confirmar
antes de replicar no Android; o Desktop já faz isso sob a mesma sessão
ytauth, mas é uma linha mais sensível que a YouTube Data API v3 oficial.
Converse comigo se quiser que eu avalie portar isso também.

## O que NÃO existe em nenhuma plataforma ainda

- Um identificador de "Moonlight Account" único e estável, independente de
  qual serviço (Google) está conectado.
- Vínculo de múltiplos dispositivos a uma mesma conta.
- Revogação remota de sessão de outro dispositivo.
- Qualquer sincronização automática (hoje é 100% manual via export/import
  JSON, nas duas plataformas).

## Pontos de integração futura (sem quebrar nada hoje)

Quando o backend for aprovado, a unificação recai em:

1. Dar um `accountId` estável a cada sessão `ytauth::Session` (Desktop/PS4)
   e `MoonlightAccountEntity` (Android) — hoje nenhum dos dois tem isso,
   só o e-mail Google como identificador fraco.
2. Trocar `exportJson()/mergeFrom()` (ambas plataformas) por chamadas reais
   ao backend, mantendo a mesma lógica de merge last-write-wins já testada.
3. PS4 consome o backend escolhido (Supabase recomendado) via
   `core/net.hpp` (HttpClient já existente, TLS próprio funcionando desde
   v01.13) — chamadas REST simples, sem SDK nativo necessário.

Nenhuma dessas três ações foi implementada — dependem da aprovação do
backend.
