package com.moonlight.android.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.moonlight.android.ui.screens.*
import com.moonlight.android.ui.theme.MoonlightTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MoonlightTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MoonlightApp()
                }
            }
        }
    }
}

@Composable
fun MoonlightApp() {
    val navController = rememberNavController()
    // "home" saiu da barra de navegacao principal (Fase 1, item 4 — nav reduzida
    // a Musica/Filmes/Series); o app agora abre direto na primeira aba real.
    NavHost(navController = navController, startDestination = "music") {
        composable("home")     { HomeScreen(navController) }
        composable("music")    { MusicScreen(navController) }
        composable("movies")   { CatalogScreen(navController, "movie") }
        composable("series")   { CatalogScreen(navController, "series") }
        composable("library")  { LibraryScreen(navController) }
        composable("settings") { SettingsScreen(navController) }
        composable("sources") { SourcesScreen(navController) }
        composable("account") { AccountScreen(navController) }
        composable("addons") { AddonsScreen(navController) }
        composable("scrobble") { ScrobbleScreen(navController) }
        composable("playlists") { PlaylistsScreen(navController) }
        composable(
            "playlist/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType })
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getLong("id") ?: 0L
            PlaylistDetailScreen(navController, id)
        }
        composable("player") { PlayerScreen(navController) }
        // Detalhe de filme/série (Fase 1, item 5) — sourceId=0 sinaliza para
        // MetaDetailViewModel/AddonSourceManager tentar todas as fontes
        // habilitadas (usado quando se chega aqui por um item de
        // Favoritos/Continuar assistindo, que não guarda a fonte original).
        composable(
            "detail/{sourceId}/{type}/{id}/{name}/{poster}",
            arguments = listOf(
                navArgument("sourceId") { type = NavType.LongType },
                navArgument("type") { type = NavType.StringType },
                navArgument("id") { type = NavType.StringType },
                navArgument("name") { type = NavType.StringType },
                navArgument("poster") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val args = backStackEntry.arguments!!
            MetaDetailScreen(
                navController = navController,
                sourceId = args.getLong("sourceId"),
                type = args.getString("type") ?: "movie",
                itemId = decodeArg(args.getString("id")),
                fallbackName = decodeArg(args.getString("name")),
                fallbackPoster = decodeArg(args.getString("poster"))
            )
        }
        // Player de vídeo real (Media3/ExoPlayer) — ver VideoPlayerScreen.kt
        // para o que está e o que não está implementado ainda (áudio/legenda,
        // velocidade, PiP ficam para a Fase 3).
        composable(
            "videoplayer/{type}/{itemId}/{season}/{episode}/{streamUrl}/{name}/{poster}",
            arguments = listOf(
                navArgument("type") { type = NavType.StringType },
                navArgument("itemId") { type = NavType.StringType },
                navArgument("season") { type = NavType.IntType },
                navArgument("episode") { type = NavType.IntType },
                navArgument("streamUrl") { type = NavType.StringType },
                navArgument("name") { type = NavType.StringType },
                navArgument("poster") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val args = backStackEntry.arguments!!
            VideoPlayerScreen(
                type = args.getString("type") ?: "movie",
                itemId = decodeArg(args.getString("itemId")),
                season = args.getInt("season"),
                episode = args.getInt("episode"),
                streamUrl = decodeArg(args.getString("streamUrl")),
                name = decodeArg(args.getString("name")),
                poster = decodeArg(args.getString("poster"))
            )
        }
    }
}

private fun decodeArg(raw: String?): String =
    try { java.net.URLDecoder.decode(raw ?: "", "UTF-8") } catch (e: Exception) { raw ?: "" }
