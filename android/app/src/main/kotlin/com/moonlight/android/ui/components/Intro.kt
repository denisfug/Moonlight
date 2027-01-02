package com.moonlight.android.ui.components

import android.content.Context
import android.media.AudioManager
import android.util.Log
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.RawResourceDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import com.moonlight.android.R
import kotlinx.coroutines.delay

// As cores exatas do vídeo, iguais nos dois temas.
private val Navy = Color(0xFF14284B)
private val Cream = Color(0xFFFDF0D5)
private const val RATIO = 864f / 1920f
private const val DAWN_MS = 2800L     // o "POW" que troca a noite pelo creme

/**
 * Abertura desenhada (tools/intro/render_intro.py). Toque pula. O som só sai com
 * o celular fora do silencioso e sem outra música tocando.
 */
@OptIn(UnstableApi::class)
@Composable
fun Intro(playing: Boolean, onDone: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    val started = remember { playing }
    if (!started) return
    if (!playing) leaving = true
    // O vídeo termina em creme liso; daí o app aparece por trás.
    val veil by animateFloatAsState(if (leaving) 0f else 1f, tween(260), label = "intro")
    if (veil == 0f) return
    if (leaving) { Box(Modifier.fillMaxSize().graphicsLayer { alpha = veil }.background(Cream)); return }

    val context = LocalContext.current
    var firstFrame by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(onDone)
    val tv = LocalTv.current
    val player = remember {
        ExoPlayer.Builder(context, videoRenderers(context)).build().apply {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            volume = if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL && !audio.isMusicActive) 0.7f else 0f
            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            setMediaItem(MediaItem.fromUri(RawResourceDataSource.buildRawResourceUri(if (tv) R.raw.intro_tv else R.raw.intro)))
            prepare()
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            // Só começa a andar com o 1º quadro na tela: enquanto o app carrega, ela espera em vez de perder o começo.
            override fun onRenderedFirstFrame() { firstFrame = true; player.play(); Log.i("Intro", "primeiro quadro") }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { Log.i("Intro", "fim"); done() } }
            override fun onPlayerError(error: PlaybackException) { Log.w("Intro", "não tocou", error); done() }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { done() }
    LaunchedEffect(Unit) { delay(9_000); done() }      // nunca prende a pessoa aqui
    LaunchedEffect(firstFrame) { while (firstFrame && !day) { day = player.currentPosition >= DAWN_MS; delay(30) } }
    val here = remember { FocusRequester() }
    if (tv) LaunchedEffect(Unit) { repeat(8) { runCatching { here.requestFocus() }; delay(250) } }
    val sides by animateColorAsState(if (day) Cream else Navy, tween(90), label = "fundo")

    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds().background(sides)
            .semantics { contentDescription = "Pular abertura" }
            .then(if (tv) Modifier.focusRequester(here).onKeyEvent { if (it.nativeKeyEvent.action == android.view.KeyEvent.ACTION_UP) done(); true }.focusable() else Modifier)
            .clickable(remember { MutableInteractionSource() }, null) { done() },
        contentAlignment = Alignment.Center
    ) {
        // Em pé ocupa a tela toda, cortando o que sobra; deitado ou no tablet mostra inteiro.
        val fill = maxWidth / maxHeight in RATIO..0.65f
        val size = if (tv) Modifier.fillMaxSize() else if (fill) Modifier.requiredSize(maxWidth, maxWidth / RATIO) else Modifier.requiredSize(maxHeight * RATIO, maxHeight)
        AndroidView({ SurfaceView(it).also(player::setVideoSurfaceView) }, size)
        if (!firstFrame) Box(Modifier.fillMaxSize().background(Navy))
    }
}
