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
import androidx.media3.common.MediaItem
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
object PlayTarget { var stream: com.moonlight.android.data.addon.Stremio.Stream? = null }

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    type: String,
    itemId: String,
    season: Int,
    episode: Int,
    streamUrl: String,
    name: String,
    poster: String
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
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
    val exoPlayer = remember {
        val target = PlayTarget.stream
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(target?.requestHeaders.orEmpty())
        val sources = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(context)
            .setDataSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, http))
        ExoPlayer.Builder(context).setMediaSourceFactory(sources).build().apply {
            setMediaItem(MediaItem.fromUri(target?.url ?: streamUrl))
            addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) { failed = true }
            })
            prepare()
            if (resumeMs!! > 0) seekTo(resumeMs!!)
            playWhenReady = true
        }
    }

    // Grava progresso periodicamente (não só ao sair) para sobreviver a um
    // fechamento abrupto do app.
    LaunchedEffect(exoPlayer) {
        while (true) {
            delay(5000)
            if (exoPlayer.duration > 0) {
                vm.saveProgress(name, poster, exoPlayer.currentPosition, exoPlayer.duration)
            }
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            if (exoPlayer.duration > 0) {
                vm.saveProgress(name, poster, exoPlayer.currentPosition, exoPlayer.duration)
            }
            exoPlayer.release()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            PlayerView(context).apply {
                player = exoPlayer
                useController = true
            }
        }
    )
    if (failed) Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text("Este link não abriu. Volte e escolha outra opção.", color = androidx.compose.ui.graphics.Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
