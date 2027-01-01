package com.moonlight.android.ui.components

import android.net.ConnectivityManager
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import com.moonlight.android.data.TrackMeta
import com.moonlight.android.data.online.Clip
import com.moonlight.android.data.online.Clips
import kotlinx.coroutines.delay

/** Clipe da música que está tocando. Só procura com o player aberto, e só no Wi-Fi. */
@Composable
fun rememberClip(on: Boolean, title: String, artist: String, ahead: () -> Long): Clip? {
    val context = LocalContext.current
    return produceState<Clip?>(null, on, title, artist) {
        value = null
        if (!on || title.isBlank() || TrackMeta.isUnknown(artist)) return@produceState
        delay(900)   // quem está pulando faixas não gasta busca
        val net = context.getSystemService(ConnectivityManager::class.java)
        if (net == null || net.isActiveNetworkMetered) return@produceState
        // O vídeo só começa a baixar quando a música já tem folga: ela vem primeiro.
        while (ahead() < 20_000) delay(700)
        value = Clips.find(title, artist)
    }.value
}

/** Muitas prévias abrem em tela preta. */
private const val START = 3_000L

/** Vídeo mudo em repetição, cortado para preencher. Qualquer falha some com ele e a capa continua. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun ClipView(url: String, playing: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var shown by remember(url) { mutableStateOf(false) }
    var started by remember(url) { mutableStateOf(false) }   // até a música tocar, fica a capa
    var front by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val frame = remember(url) { AspectRatioFrameLayout(context).apply { resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM } }
    val player = remember(url) {
        ExoPlayer.Builder(context).setLoadControl(
            // Guarda os 30 s na memória: repetir não baixa de novo.
            DefaultLoadControl.Builder().setBackBuffer(40_000, true).setBufferDurationsMs(30_000, 40_000, 1_000, 1_000).setTargetBufferBytes(24 shl 20).build()
        ).build().apply {
            volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).setMaxVideoSize(1280, 720).build()
            val view = TextureView(context)
            frame.addView(view)
            setVideoTextureView(view)
            addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { shown = true }
                override fun onVideoSizeChanged(v: VideoSize) { if (v.height > 0) frame.setAspectRatio(v.width * v.pixelWidthHeightRatio / v.height) }
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) seekTo(START) }
                override fun onPlayerError(error: PlaybackException) { shown = false }
            })
            setMediaItem(MediaItem.fromUri(url), START); prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) front = true else if (e == Lifecycle.Event.ON_PAUSE) front = false }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    LaunchedEffect(player, playing, front) { player.playWhenReady = playing && front; if (playing) started = true }
    val alpha by animateFloatAsState(if (shown && started) 1f else 0f, tween(600), label = "clipe")
    key(url) { AndroidView({ frame }, modifier.clipToBounds().graphicsLayer { this.alpha = alpha.coerceIn(0f, 1f) }) }
}
