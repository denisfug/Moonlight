# Moonlight HB — Android

App Android independente para o Moonlight HB. Kotlin + Jetpack Compose + Media3 ExoPlayer.

## Pré-requisitos

- Android Studio Hedgehog (2023.1.1) ou superior
- Android SDK 34 (compileSdk) + NDK não necessário
- JDK 17

## Build

```bash
cd android
./gradlew assembleDebug          # APK de debug
./gradlew assembleRelease        # APK de release (requer keystore)
```

O APK gerado fica em `app/build/outputs/apk/`.

## Arquitetura

```
app/src/main/kotlin/com/moonlight/android/
├── ui/
│   ├── MainActivity.kt          # Activity + NavHost
│   ├── theme/Theme.kt           # Paleta Moonlight (mesma identidade do app PS4)
│   └── screens/Screens.kt       # Home, Music, Radio, Catalog, Library, Settings, Player
├── data/
│   └── Library.kt               # Room DB + LibraryRepository (mesma semântica do C++ core)
│       ├── LibraryItem          # Espelha LibraryItem em src/library/library.hpp
│       ├── LibraryDao           # CRUD + Flow para UI reativa
│       └── LibraryRepository    # exportJson/mergeFrom para sync com TV
└── service/
    └── MoonlightPlaybackService.kt  # MediaSessionService com ExoPlayer
```

## Funcionalidades implementadas

| Funcionalidade       | Estado              |
|---------------------|---------------------|
| UI básica (Compose) | ✅ telas funcionais  |
| Tema Moonlight      | ✅                  |
| Navegação           | ✅ NavHost           |
| Biblioteca (Room)   | ✅ 3 abas: favoritos, continuar, histórico |
| Sync TV↔Android     | ✅ exportJson/mergeFrom |
| Música local        | ✅ MusicViewModel (MediaStore scanner) + permissão runtime |
| Rádio               | ✅ RadioViewModel (Radio Browser API) + busca |
| Playback (ExoPlayer)| ✅ service + navegação para player; controles via notificação |
| Stremio (catálogo)  | 🔧 placeholder (adicionar fonte via configurações) |
| Controles de player | 🔧 UI de controles pendente (playback já funciona em 2º plano) |

## Sincronização com a TV (PS4)

O Android e a TV compartilham o mesmo formato JSON de biblioteca:

```json
{ "version": 1, "favorites": [...], "history": [...] }
```

No Android: `LibraryRepository.exportJson()` / `mergeFrom(json)`.
Na TV: `Library::exportJson()` / `mergeFrom(json, now)` via `GET/POST /api/sync/`.

Semântica: favoritos por união de IDs, histórico por last-write-wins em `updatedAt`.
