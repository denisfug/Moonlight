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
| UI básica (Compose) | ✅ estrutura pronta  |
| Tema Moonlight      | ✅                  |
| Navegação           | ✅ NavHost           |
| Biblioteca (Room)   | ✅ modelo completo   |
| Sync TV↔Android     | ✅ exportJson/mergeFrom |
| Playback (ExoPlayer)| 🔧 service pronto, UI pendente |
| Música local        | 🔧 pendente         |
| Stremio (catálogo)  | 🔧 pendente         |
| Rádio               | 🔧 pendente         |

## Sincronização com a TV (PS4)

O Android e a TV compartilham o mesmo formato JSON de biblioteca:

```json
{ "version": 1, "favorites": [...], "history": [...] }
```

No Android: `LibraryRepository.exportJson()` / `mergeFrom(json)`.
Na TV: `Library::exportJson()` / `mergeFrom(json, now)` via `GET/POST /api/sync/`.

Semântica: favoritos por união de IDs, histórico por last-write-wins em `updatedAt`.
