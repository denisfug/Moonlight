package com.moonlight.android.ui

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.moonlight.android.data.ThemeMode
import com.moonlight.android.ui.components.BottomChrome
import com.moonlight.android.data.BarGlass
import com.moonlight.android.ui.components.GlassSource
import com.moonlight.android.ui.components.Intro
import com.moonlight.android.ui.components.LocalTv
import com.moonlight.android.ui.components.TvFocus
import com.moonlight.android.ui.components.TvRail
import com.moonlight.android.ui.components.isTv
import com.moonlight.android.ui.components.tvTabs
import com.moonlight.android.ui.components.glassSource
import com.moonlight.android.ui.components.UpdatePrompt
import com.moonlight.android.ui.components.LocalChromeHeight
import com.moonlight.android.ui.components.playbackViewModel
import com.moonlight.android.ui.components.prefsViewModel
import com.moonlight.android.ui.screens.*
import com.moonlight.android.ui.theme.MoonlightTheme
import com.moonlight.android.ui.viewmodel.AddonInbox
import com.moonlight.android.ui.viewmodel.OnlineViewModel
import com.moonlight.android.ui.viewmodel.PrefsViewModel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze

open class MainActivity : ComponentActivity() {
    private val online: OnlineViewModel by viewModels()
    private val prefs: PrefsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = isTv()
        if (tv && this !is TvActivity) { startActivity(Intent(intent).setClass(this, TvActivity::class.java)); finish(); return }
        enableEdgeToEdge()
        if (savedInstanceState == null) handleLink(intent)
        // A abertura toca quando o app é aberto do zero, não ao voltar para ele nem vindo de um link.
        val coldStart = savedInstanceState == null && !opened && intent.data == null && intent.action != Intent.ACTION_SEND
        opened = true
        if (!tv) watchFrames()
        setContent(if (tv) stillComposition() else null) {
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
            // Um download interrompido continua quando o app volta para a tela.
            LaunchedEffect(Unit) { runCatching { com.moonlight.android.data.Films.resume(applicationContext); com.moonlight.android.data.Films.publish(applicationContext); com.moonlight.android.data.Films.clean(applicationContext) } }
            LaunchedEffect(Unit) { runCatching { com.moonlight.android.data.PlaylistSync.all(applicationContext) } }
            val intro by prefs.intro.collectAsStateWithLifecycle()
            var introOver by rememberSaveable { mutableStateOf(!coldStart) }
            if (mode != null && intro != null) MoonlightTheme(dark) {
                val app = @Composable { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    MoonlightApp(introOver)
                    UpdatePrompt()
                    SendToTv()
                    if (introOver) com.moonlight.android.ui.components.FallNotice()
                    Intro(playing = intro == true && !introOver) { introOver = true }
                } }
                if (tv) com.moonlight.android.ui.components.TvMode(app) else app()
            }
        }
    }

    /** Na TV nada se anima: cada quadro é desenhado pelo processador. */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun stillComposition() = window.decorView.createLifecycleAwareWindowRecomposer(
        object : androidx.compose.ui.MotionDurationScale { override val scaleFactor = 0f }, lifecycle)

    /** Na TV, sair da tela para a música e solta o player: nada fica rodando por trás. */
    private val playback: com.moonlight.android.ui.viewmodel.PlaybackViewModel by viewModels()
    override fun onStart() {
        super.onStart()
        if (this is TvActivity) {
            com.moonlight.android.data.TvRemote.onText = { t -> runOnUiThread { com.moonlight.android.ui.viewmodel.SharedText.link.value = true; online.search(t) } }
            com.moonlight.android.data.TvRemote.resume(this)
        }
    }
    override fun onStop() {
        if (this is TvActivity) { playback.pause(); com.moonlight.android.data.TvRemote.pause() }
        super.onStop()
    }
    override fun onDestroy() {
        if (this is TvActivity && isFinishing) stopService(Intent(this, com.moonlight.android.service.MoonlightPlaybackService::class.java))
        super.onDestroy()
    }

    private companion object { var opened = false }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    /**
     * Mede os quadros enquanto o vidro está ligado. Se metade deles passar de
     * 22 ms (abaixo de uns 45 por segundo), troca o vidro por uma barra lisa.
     */
    private fun watchFrames() {
        if (android.os.Build.VERSION.SDK_INT < 31) return
        val times = ArrayList<Long>(WINDOW)
        window.addOnFrameMetricsAvailableListener({ _, m, _ ->
            if (prefs.glass.value != BarGlass.BLUR || m.getMetric(android.view.FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@addOnFrameMetricsAvailableListener
            times += m.getMetric(android.view.FrameMetrics.TOTAL_DURATION) / 1_000_000
            if (times.size >= WINDOW) {
                times.sort()
                if (times[WINDOW / 2] > 22) prefs.glassTooSlow()
                times.clear()
            }
        }, android.os.Handler(mainLooper))
    }

    private fun handleLink(intent: Intent?) {
        // "Compartilhar" do Spotify ou do YouTube Music com o Moonlight.
        if (intent?.action == Intent.ACTION_SEND) { intent.getStringExtra(Intent.EXTRA_TEXT)?.let { online.onShared(it) }; return }
        val uri = intent?.data ?: return
        if (uri.scheme == "moonlight" && uri.host == "tv" && !isTv()) com.moonlight.android.data.TvSend.target.value = com.moonlight.android.data.TvSend.parse(uri.getQueryParameter("h"), uri.getQueryParameter("k"))
        if (uri.scheme == "moonlight" && uri.host == "spotify") online.onSpotifyRedirect(uri)
        // Botão "Install" dos sites de addon. Só preenche o campo; quem confirma é a pessoa.
        if (uri.scheme == "stremio" && !uri.host.isNullOrBlank()) AddonInbox.link.value = uri.toString()
    }
}

private const val WINDOW = 180

private val chromeRoutes = setOf("music", "search", "movies", "series", "account", "playlists", "playlist/{id}", "library", "look",
    "artist/{id}?name={name}", "collection/{id}?p={p}", "discography/{id}?p={p}&t={t}")

@Composable
fun MoonlightApp(ready: Boolean = true) {
    val navController = rememberNavController()
    val pbVm = playbackViewModel()
    val playback by pbVm.state.collectAsStateWithLifecycle()
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showChrome = route in chromeRoutes
    val inbox by AddonInbox.link.collectAsStateWithLifecycle()
    LaunchedEffect(inbox) { if (inbox != null) navController.navigate("addons") { launchSingleTop = true } }
    val tv = LocalTv.current
    val wantsGlass by prefsViewModel().glass.collectAsStateWithLifecycle()
    // Só existe desfoque em tempo real do Android 12 em diante; em aparelho com pouca memória fica desligado.
    val lowRam = (LocalContext.current.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).isLowRamDevice
    val sdk = android.os.Build.VERSION.SDK_INT
    // Ligado antes de a tela assentar, com a música pausada e nada se mexendo, o desfoque ficava sem
    // desenhar e a barra aparecia transparente. Até assentar, ela é lisa.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(ready) { if (ready) { kotlinx.coroutines.delay(600); settled = true } }
    val glass = when {
        !settled || lowRam || !showChrome || tv -> BarGlass.SOLID
        wantsGlass == BarGlass.LIQUID && sdk < 33 -> if (sdk >= 31) BarGlass.BLUR else BarGlass.SOLID
        sdk < wantsGlass.minSdk -> BarGlass.SOLID
        else -> wantsGlass
    }
    val haze = remember(settled) { HazeState() }
    val liquid = remember { if (sdk >= 33) GlassSource() else null }
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val chrome = if (tv) 36.dp else if (showChrome) navInset + 66.dp + 22.dp + (if (playback.hasTrack) 62.dp else 0.dp) else navInset + 16.dp

    val shared by com.moonlight.android.ui.viewmodel.SharedText.link.collectAsStateWithLifecycle()
    LaunchedEffect(shared) { if (shared) { com.moonlight.android.ui.viewmodel.SharedText.link.value = false; navController.navigate("search") { launchSingleTop = true } } }

    CompositionLocalProvider(LocalChromeHeight provides chrome) {
    com.moonlight.android.ui.components.SongMenuHost(navController) {
        val toTab = { r: String ->
            if (r != route) navController.navigate(r) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
        // O menu sai da tela no player; ao abrir outra aba, a escolha passa para o conteúdo.
        if (tv) TvFocus(entry?.id, ready && route?.startsWith("videoplayer") != true, Modifier.fillMaxSize(), rail = {
            if (showChrome || route in tvTabs) TvRail(route, playback, toTab) { navController.navigate("player") { launchSingleTop = true } }
        }) { AppNavHost(navController) }
        else Box(Modifier.fillMaxSize()) {
            // O fundo entra no haze junto com o conteúdo, senão o vidro ficaria transparente nas áreas vazias.
            Surface(
                when {
                    glass == BarGlass.BLUR -> Modifier.fillMaxSize().haze(haze)
                    glass == BarGlass.LIQUID && sdk >= 33 && liquid != null -> Modifier.fillMaxSize().glassSource(liquid)
                    else -> Modifier.fillMaxSize()
                }, color = MaterialTheme.colorScheme.background) {
                AppNavHost(navController)
            }
            if (showChrome) BottomChrome(
                if (glass == BarGlass.BLUR) haze else null, if (glass == BarGlass.LIQUID) liquid else null, route, playback, pbVm.position, Modifier.align(Alignment.BottomCenter),
                onTab = toTab,
                onOpenPlayer = { navController.navigate("player") { launchSingleTop = true } },
                onToggle = { if (playback.error != null) pbVm.retry() else pbVm.togglePause() },
                onNext = { pbVm.skipNext() }
            )
        }
    }
    }
}

private val tabRoutes = setOf("music", "search", "movies", "series", "account")
/** Trocar de aba é na hora: esmaecer desenharia as duas telas inteiras, uma sobre a outra. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.betweenTabs() =
    initialState.destination.route in tabRoutes && targetState.destination.route in tabRoutes

@Composable
private fun AppNavHost(navController: androidx.navigation.NavHostController) {
    NavHost(navController = navController, startDestination = "music",
        enterTransition = { if (betweenTabs()) EnterTransition.None else fadeIn(tween(130)) },
        exitTransition = { if (betweenTabs()) ExitTransition.None else fadeOut(tween(80)) },
        popEnterTransition = { if (betweenTabs()) EnterTransition.None else fadeIn(tween(130)) },
        popExitTransition = { if (betweenTabs()) ExitTransition.None else fadeOut(tween(80)) }
    ) {
        composable("artist/{id}?name={name}", arguments = listOf(
            navArgument("name") { type = NavType.StringType; nullable = true; defaultValue = null }
        )) { e -> ArtistScreen(navController, e.arguments?.getString("id")?.takeIf { it != "_" }, e.arguments?.getString("name")) }
        composable("collection/{id}?p={p}", arguments = listOf(
            navArgument("p") { type = NavType.StringType; nullable = true; defaultValue = null }
        )) { e -> CollectionScreen(navController, e.arguments?.getString("id").orEmpty(), e.arguments?.getString("p")) }
        composable("discography/{id}?p={p}&t={t}", arguments = listOf(
            navArgument("p") { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument("t") { type = NavType.StringType; nullable = true; defaultValue = null }
        )) { e -> DiscographyScreen(navController, e.arguments?.getString("id").orEmpty(), e.arguments?.getString("p"), e.arguments?.getString("t") ?: "Discografia") }
        composable("music")    { MusicScreen(navController) }
        composable("movies")   { CatalogScreen(navController, "movie") }
        composable("series")   { CatalogScreen(navController, "series") }
        composable("library")  { LibraryScreen(navController) }
        composable("recap") { RecapScreen(navController) }
        composable("foryou") { ForYouScreen(navController) }
        composable("mix/{id}") { e -> MixScreen(navController, e.arguments?.getString("id").orEmpty()) }
        composable("statsfm") { StatsFmScreen(navController) }
        composable("tv") { TvScreen(navController) }
        composable("downloads") { DownloadsScreen(navController) }
        composable("connect") { ConnectScreen() }
        composable("store") { StoreScreen(navController, startWithMusic = false) }
        composable("sources") { StoreScreen(navController, startWithMusic = true) }
        composable("account") { AccountHubScreen(navController) }
        composable("search") { SearchScreen(navController) }
        composable("youtube") { YouTubeScreen(navController) }
        composable("spotify") { SpotifyScreen(navController) }
        composable("sound") { SoundScreen(navController) }
        composable("look") { LookScreen(navController) }
        composable("playerstyle") { PlayerStyleScreen(navController) }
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
        composable("player",
            enterTransition = { slideInVertically(tween(240)) { it } }, exitTransition = { fadeOut(tween(80)) },
            popEnterTransition = { fadeIn(tween(130)) }, popExitTransition = { slideOutVertically(tween(200)) { it } }
        ) { if (LocalTv.current) TvPlayerScreen(navController) else PlayerScreen(navController) }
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
                poster = decodeArg(args.getString("poster")),
                onBack = { navController.popBackStack() }
            )
        }
    }
}

private fun decodeArg(raw: String?): String =
    (try { java.net.URLDecoder.decode(raw ?: "", "UTF-8") } catch (e: Exception) { raw ?: "" }).let { if (it == "-") "" else it }
