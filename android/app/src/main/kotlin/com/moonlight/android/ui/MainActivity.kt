package com.moonlight.android.ui

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.moonlight.android.data.ThemeMode
import com.moonlight.android.ui.components.BottomChrome
import com.moonlight.android.ui.components.LocalChromeHeight
import com.moonlight.android.ui.components.playbackViewModel
import com.moonlight.android.ui.screens.*
import com.moonlight.android.ui.theme.MoonlightTheme
import com.moonlight.android.ui.viewmodel.OnlineViewModel
import com.moonlight.android.ui.viewmodel.PrefsViewModel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze

class MainActivity : ComponentActivity() {
    private val online: OnlineViewModel by viewModels()
    private val prefs: PrefsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleLink(intent)
        setContent {
            val mode by prefs.theme.collectAsStateWithLifecycle()
            val dark = when (mode) {
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                else -> false
            }
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                            else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            if (mode != null) MoonlightTheme(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { MoonlightApp() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    private fun handleLink(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme == "moonlight" && uri.host == "spotify") online.onSpotifyRedirect(uri)
    }
}

private val chromeRoutes = setOf("music", "search", "movies", "series", "account", "playlists", "playlist/{id}", "library")

@Composable
fun MoonlightApp() {
    val navController = rememberNavController()
    val pbVm = playbackViewModel()
    val playback by pbVm.state.collectAsStateWithLifecycle()
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showChrome = route in chromeRoutes
    val haze = remember { HazeState() }
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val chrome = if (showChrome) navInset + 66.dp + 22.dp + (if (playback.hasTrack) 68.dp else 0.dp) else navInset + 16.dp

    CompositionLocalProvider(LocalChromeHeight provides chrome) {
        Box(Modifier.fillMaxSize()) {
            // O fundo entra no haze junto com o conteúdo, senão o vidro ficaria transparente nas áreas vazias.
            Surface(Modifier.fillMaxSize().haze(haze), color = MaterialTheme.colorScheme.background) {
                AppNavHost(navController)
            }
            if (showChrome) BottomChrome(
                haze, route, playback, Modifier.align(Alignment.BottomCenter),
                onTab = { r ->
                    if (r != route) navController.navigate(r) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                onOpenPlayer = { navController.navigate("player") { launchSingleTop = true } },
                onToggle = { if (playback.error != null) pbVm.retry() else pbVm.togglePause() },
                onNext = { pbVm.skipNext() }
            )
        }
    }
}

@Composable
private fun AppNavHost(navController: androidx.navigation.NavHostController) {
    NavHost(navController = navController, startDestination = "music") {
        composable("music")    { MusicScreen(navController) }
        composable("movies")   { CatalogScreen(navController, "movie") }
        composable("series")   { CatalogScreen(navController, "series") }
        composable("library")  { LibraryScreen(navController) }
        composable("sources") { SourcesScreen(navController) }
        composable("account") { AccountHubScreen(navController) }
        composable("search") { SearchScreen(navController) }
        composable("youtube") { YouTubeScreen(navController) }
        composable("spotify") { SpotifyScreen(navController) }
        composable("sound") { SoundScreen(navController) }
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
