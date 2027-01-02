package com.moonlight.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.navigation.NavController
import com.moonlight.android.data.PlayerLook
import com.moonlight.android.data.PlayerStyle
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.PlaybackState
import com.moonlight.android.ui.viewmodel.PlaybackViewModel
import kotlinx.coroutines.delay

private val Cream = Color(0xFFFDF0D5)
private val Night = Color(0xFF0B1426)

/** Player da TV: capa grande parada, a cor dela no fundo, e letra ou fila ao lado. */
@Composable
fun TvPlayerScreen(navController: NavController) {
    val vm = playbackViewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    val mood = rememberCoverMood(s.albumArtUri, s.title)
    val hold = LocalHold.current
    var queue by remember { mutableStateOf(false) }
    val play = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(200); runCatching { play.requestFocus() } }
    val tone = lerp(mood.color, Night, 0.62f)
    // Letra e fila usam as cores do player; aqui o fundo é sempre escuro.
    val p = playerPalette(PlayerLook.of(PlayerStyle.GLASS), mood.color, LocalRetro.current).copy(ink = Cream, soft = Cream.copy(alpha = 0.7f), panel = Color.White.copy(alpha = 0.1f))
    CompositionLocalProvider(LocalContentColor provides Cream) {
        Row(Modifier.fillMaxSize().background(tone).padding(horizontal = 44.dp, vertical = 30.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            Column(Modifier.weight(1.15f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                Cover(s.albumArtUri, s.title, Modifier.size(232.dp).clip(RoundedCornerShape(18.dp)), LARGE)
                Spacer(Modifier.height(16.dp))
                Text(s.title.ifBlank { "Nada tocando" }, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.error?.let { "Não tocou: $it" } ?: s.artist, style = MaterialTheme.typography.titleMedium, color = Cream.copy(alpha = 0.75f), maxLines = if (s.error == null) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (!s.isRadio) Seek(vm, s) else Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Key(Icons.Filled.Shuffle, "Embaralhar", s.shuffleEnabled, vm::toggleShuffle)
                    Key(Icons.Filled.SkipPrevious, "Anterior", onClick = vm::skipPrev)
                    Key(if (s.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (s.isPlaying) "Pausar" else "Tocar", true, { if (s.error != null) vm.retry() else vm.togglePause() }, 60.dp, Modifier.focusRequester(play), s.isLoading)
                    Key(Icons.Filled.SkipNext, "Próxima", onClick = vm::skipNext)
                    Key(if (s.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat, "Repetir", s.repeatMode != Player.REPEAT_MODE_OFF, vm::cycleRepeatMode)
                    Key(if (queue) Icons.Filled.Lyrics else Icons.Filled.QueueMusic, if (queue) "Ver letra" else "Ver fila", onClick = { queue = !queue })
                    if (s.uri.isNotBlank() && !s.isRadio) Key(Icons.Filled.MoreVert, "Mais opções", onClick = { hold(HeldItem(s.title, s.artist, s.albumArtUri, s.uri)) })
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight(), Alignment.CenterStart) {
                when {
                    queue -> Queue(vm)
                    s.hasTrack && !s.isRadio -> Lyrics(s, vm.position, p, 400.dp, big = true) { vm.seekTo(it) }
                }
            }
        }
    }
}

@Composable
private fun Key(icon: ImageVector, label: String, on: Boolean = false, onClick: () -> Unit, size: Dp = 46.dp, modifier: Modifier = Modifier, busy: Boolean = false) =
    RetroCard(modifier.size(size), CircleShape, if (on) Yellow else Color(0xFF22375F), 0.dp, line = false, onClick = onClick) {
        if (busy) CircularProgressIndicator(Modifier.size(size * 0.5f).align(Alignment.Center), color = OnColor, strokeWidth = 3.dp)
        else Icon(icon, if (on && label != "Pausar" && label != "Tocar") "$label, ligado" else label, Modifier.size(size * 0.5f).align(Alignment.Center), tint = if (on) OnColor else Cream)
    }

/** Com a barra escolhida, esquerda e direita andam 10 segundos. */
@Composable
private fun Seek(vm: PlaybackViewModel, s: PlaybackState) {
    // Um desenho por segundo basta, e a tela inteira é redesenhada pelo processador.
    val at = vm.position.collectAsStateWithLifecycle()
    val now by remember { derivedStateOf { at.value / 1000 * 1000 } }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).onKeyEvent { e ->
            val n = e.nativeKeyEvent
            val step = when (n.keyCode) { android.view.KeyEvent.KEYCODE_DPAD_LEFT -> -10_000L; android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> 10_000L; else -> 0L }
            if (step == 0L || s.durationMs <= 0) false
            else { if (n.action == android.view.KeyEvent.ACTION_DOWN) vm.seekTo((vm.position.value + step).coerceIn(0, s.durationMs - 1000)); true }
        }.focusable(interactionSource = source)
    ) {
        val part = if (s.durationMs > 0) (now.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f
        Box(Modifier.fillMaxWidth().height(22.dp), Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(if (focused) 10.dp else 5.dp).clip(CircleShape).background(Cream.copy(alpha = 0.25f))) {
                Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(if (focused) Yellow else Cream))
            }
        }
        Row { Text(clock(now), style = MaterialTheme.typography.labelMedium); Spacer(Modifier.weight(1f)); Text(if (s.durationMs > 0) clock(s.durationMs) else "", style = MaterialTheme.typography.labelMedium) }
    }
}

private fun clock(ms: Long): String { val t = ms.coerceAtLeast(0) / 1000; return "%d:%02d".format(t / 60, t % 60) }

@Composable
private fun Queue(vm: PlaybackViewModel) {
    val next by vm.upNext.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Text("A seguir", Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.titleLarge)
        if (next.isEmpty()) Text("Nada na fila. Músicas parecidas entram sozinhas.", style = MaterialTheme.typography.bodyLarge)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(6.dp)) {
            itemsIndexed(next) { _, item ->
                val m = item.mediaMetadata
                RetroCard(Modifier.fillMaxWidth(), fill = Color(0xFF22375F), lift = 0.dp, line = false, onClick = { vm.playFromQueue(item) }) {
                    Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(m.artworkUri?.toString(), m.title?.toString().orEmpty(), Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(m.title?.toString().orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(m.artist?.toString().orEmpty(), style = MaterialTheme.typography.bodySmall, color = Cream.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
