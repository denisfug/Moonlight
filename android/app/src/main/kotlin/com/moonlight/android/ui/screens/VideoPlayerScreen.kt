package com.moonlight.android.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.google.android.gms.cast.framework.CastContext
import com.moonlight.android.ui.components.TvSheet
import com.moonlight.android.ui.components.videoMime
import com.moonlight.android.ui.theme.Yellow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.moonlight.android.data.LibraryRepository
import com.moonlight.android.data.MoonlightDatabase
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Player de vídeo real (Fase 1, item 5) para Filmes/Séries — primeira versão:
 * ExoPlayer/Media3 (já era dependência do app, usado para música) + PlayerView
 * com os controles padrão (play/pause, seek, tela cheia). Retoma de onde
 * parou quando há progresso salvo e grava progresso real a cada ~5s e ao
 * sair, via LibraryRepository (mesma gravação usada por MetaDetailScreen).
 *
 * Deliberadamente fora de escopo aqui (fica para a Fase 3 — "Módulos de
 * Filmes e Séries" do plano de reestruturação): seleção de faixa de
 * áudio/legenda, velocidade de reprodução, PiP, skip-intro e avanço
 * automático para o próximo episódio. Construir isso agora, de forma rasa,
 * só para "marcar concluído" violaria a regra explícita do pedido original
 * ("não implemente funcionalidades isoladas apenas para marcar tarefas como
 * concluídas"); o player abaixo é a base real (mesmo ExoPlayer) sobre a qual
 * esse trabalho será feito, não uma versão descartável.
 */
class VideoPlayerStateViewModel(
    application: Application,
    private val itemId: String,
    private val type: String,
    private val videoId: String,
    private val season: Int,
    private val episode: Int
) : AndroidViewModel(application) {
    private val dao = MoonlightDatabase.get(application).libraryDao()
    private val repo = LibraryRepository(dao)

    suspend fun resumePositionMs(): Long = dao.findProgress(itemId, videoId)?.positionMs ?: 0L

    fun saveProgress(name: String, poster: String, positionMs: Long, durationMs: Long) {
        if (type == "tv") return
        viewModelScope.launch {
            repo.updateProgress(
                com.moonlight.android.data.LibraryItem(
                    id = itemId, type = type, name = name, poster = poster,
                    videoId = videoId, season = season, episode = episode,
                    positionMs = positionMs, durationMs = durationMs
                )
            )
        }
    }

    class Factory(
        private val application: Application, private val itemId: String, private val type: String,
        private val videoId: String, private val season: Int, private val episode: Int
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            VideoPlayerStateViewModel(application, itemId, type, videoId, season, episode) as T
    }
}

/** Vídeo escolhido. Vai por aqui, e não pela rota, porque o link pode ter qualquer caractere e cabeçalhos próprios. */
object PlayTarget {
    var stream: com.moonlight.android.data.addon.Stremio.Stream? = null
    /** Preenchido quando o vídeo está baixado, inteiro ou em parte. */
    var saved: androidx.media3.exoplayer.offline.DownloadRequest? = null
    /** Arquivo da pasta Downloads/Moonlight. */
    var file: String? = null
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    type: String,
    itemId: String,
    season: Int,
    episode: Int,
    streamUrl: String,
    name: String,
    poster: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val tv = com.moonlight.android.ui.components.LocalTv.current
    // Saiu para outro app da TV: solta o decodificador e a superfície na hora.
    if (tv) androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { onBack() }
    // videoId: identifica o progresso de forma única por episódio/filme (vazio = filme).
    val videoId = if (episode > 0) "s${season}e$episode" else ""
    val vm: VideoPlayerStateViewModel = viewModel(
        key = "vplayer_${itemId}_${season}_$episode",
        factory = VideoPlayerStateViewModel.Factory(application, itemId, type, videoId, season, episode)
    )

    var resumeMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(itemId, videoId) { resumeMs = vm.resumePositionMs() }

    if (resumeMs == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    var failed by remember { mutableStateOf(false) }
    val saved = remember { PlayTarget.saved }
    val file = remember { PlayTarget.file }
    DisposableEffect(saved) {
        com.moonlight.android.data.Films.playing = saved?.id
        onDispose { com.moonlight.android.data.Films.playing = null }
    }
    val exoPlayer = remember {
        val target = PlayTarget.stream
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
            .setUserAgent(com.moonlight.android.data.addon.AddonSourceManager.VIDEO_UA)
            .setDefaultRequestProperties(target?.requestHeaders.orEmpty())
        val sources = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(context)
            .setDataSourceFactory(
                if (saved != null) com.moonlight.android.data.Films.reader(context, target?.requestHeaders.orEmpty())
                else androidx.media3.datasource.DefaultDataSource.Factory(context, http))
        ExoPlayer.Builder(context, com.moonlight.android.ui.components.videoRenderers(context)).setMediaSourceFactory(sources).build().apply {
            setMediaItem(saved?.toMediaItem() ?: MediaItem.fromUri(file ?: target?.url ?: streamUrl))
            addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) { failed = true }
            })
            prepare()
            if (resumeMs!! > 0) seekTo(resumeMs!!)
            playWhenReady = true
        }
    }

    // ---- TV: o player muda de dono, a tela é a mesma ----
    val stream = PlayTarget.stream
    var sheet by remember { mutableStateOf(false) }
    var casting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val cast = remember { if (tv) null else runCatching { CastPlayer(CastContext.getSharedInstance(context.applicationContext)) }.getOrNull() }
    val now: Player = if (casting && cast != null) cast else exoPlayer
    DisposableEffect(cast) {
        cast?.setSessionAvailabilityListener(object : SessionAvailabilityListener {
            override fun onCastSessionAvailable() {
                val at = exoPlayer.currentPosition
                exoPlayer.pause()
                failed = false
                casting = true
                scope.launch {
                    val s = stream ?: return@launch
                    val mime = withContext(Dispatchers.IO) { videoMime(s) }
                    val meta = MediaMetadata.Builder().setTitle(name).apply { if (poster.isNotBlank()) setArtworkUri(android.net.Uri.parse(poster)) }.build()
                    cast.setMediaItem(MediaItem.Builder().setUri(s.url).setMimeType(mime).setMediaMetadata(meta).build(), at)
                    cast.playWhenReady = true
                    cast.prepare()
                }
            }
            override fun onCastSessionUnavailable() {
                if (!casting) return
                val at = lastTvPosition
                casting = false
                if (at > 0) exoPlayer.seekTo(at)
                exoPlayer.play()
            }
        })
        val errors = object : Player.Listener { override fun onPlayerError(error: PlaybackException) { failed = true } }
        cast?.addListener(errors)
        // Sair da tela não derruba o filme: a TV segue tocando sozinha.
        onDispose { cast?.removeListener(errors); cast?.setSessionAvailabilityListener(null); cast?.release() }
    }

    // Grava progresso periodicamente (não só ao sair) para sobreviver a um fechamento abrupto do app.
    LaunchedEffect(now) {
        while (true) {
            delay(5000)
            if (casting && now.currentPosition > 0) lastTvPosition = now.currentPosition
            if (now.duration > 0 && now.currentPosition > 0) vm.saveProgress(name, poster, now.currentPosition, now.duration)
        }
    }
    val current by rememberUpdatedState(now)
    DisposableEffect(exoPlayer) {
        onDispose {
            if (current.duration > 0 && current.currentPosition > 0) vm.saveProgress(name, poster, current.currentPosition, current.duration)
            exoPlayer.release()
        }
    }

    var controls by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                val view = if (android.os.Build.VERSION.SDK_INT >= 34)
                    android.view.LayoutInflater.from(it).inflate(com.moonlight.android.R.layout.video_player, null) as PlayerView
                else PlayerView(it)
                view.apply {
                    useController = true
                    // O controle remoto fala direto com o player: OK mostra os botões, setas andam.
                    if (tv) { findViewById<androidx.media3.ui.PlayerControlView>(androidx.media3.ui.R.id.exo_controller)?.setAnimationEnabled(false); isFocusable = true; isFocusableInTouchMode = true; post { requestFocus() } }
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> controls = v == android.view.View.VISIBLE })
                }
            },
            update = { it.player = now }
        )
        if (casting) Text("Passando na TV", Modifier.align(Alignment.Center).padding(bottom = 140.dp), color = Color.White, style = MaterialTheme.typography.titleLarge)
        if (failed) Text(
            if (casting) "A TV não conseguiu abrir este vídeo. Volte para o celular ou espelhe a tela." else "Este link não abriu. Volte e escolha outra opção.",
            Modifier.align(Alignment.Center).padding(32.dp), color = Color.White, textAlign = TextAlign.Center
        )
        if (controls || casting || failed) Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))).statusBarsPadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!tv) IconButton(onBack) { Icon(Icons.Filled.ArrowBack, "Voltar", tint = Color.White) }
            Text(name, Modifier.weight(1f).padding(horizontal = 8.dp), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!tv) IconButton({ sheet = true }) { Icon(if (casting) Icons.Filled.CastConnected else Icons.Filled.Cast, "Ver na TV", tint = if (casting) Yellow else Color.White) }
        }
    }
    if (sheet) TvSheet(
        castReady = cast != null,
        blocked = when {
            stream == null -> "Este vídeo não pode ir para a TV."
            stream.requestHeaders.isNotEmpty() -> "O servidor deste vídeo só aceita o celular. Escolha outra opção do filme ou espelhe a tela."
            else -> null
        },
        casting = casting, onStop = { runCatching { CastContext.getSharedInstance(context.applicationContext).sessionManager.endCurrentSession(true) } },
        onClose = { sheet = false }
    )
}

/** Último ponto visto na TV: quando a conexão cai, o player dela já zerou. */
private var lastTvPosition = 0L
