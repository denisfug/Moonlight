package com.moonlight.android.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import androidx.navigation.NavController
import com.moonlight.android.data.LrcParser
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.LyricsState
import com.moonlight.android.ui.viewmodel.LyricsViewModel
import com.moonlight.android.ui.viewmodel.PlaybackState

@Composable
fun PlayerScreen(navController: NavController) {
    val vm = playbackViewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    val r = LocalRetro.current
    var adding by remember { mutableStateOf(false) }
    if (adding) AddToPlaylistSheet(s.title, s.artist, s.uri, s.albumArtUri) { adding = false }

    Box(Modifier.fillMaxSize().background(r.paper)) {
        // Capa desfocada ao fundo. O blur nativo existe do Android 12 em diante; antes disso, só a cor.
        if (Build.VERSION.SDK_INT >= 31) {
            Cover(s.albumArtUri, s.title, Modifier.fillMaxSize().scale(1.2f).blur(60.dp))
            Box(Modifier.fillMaxSize().background(r.paper.copy(alpha = if (r.dark) 0.70f else 0.74f)))
        }
        Column(
            Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Filled.KeyboardArrowDown, "Fechar", { navController.popBackStack() })
                Spacer(Modifier.weight(1f))
                if (s.uri.isNotBlank()) RoundIconButton(Icons.Filled.PlaylistAdd, "Adicionar à playlist", { adding = true })
                Spacer(Modifier.width(8.dp))
                RoundIconButton(Icons.Filled.GraphicEq, "Equalizador e fade", { navController.navigate("sound") }, fill = Periwinkle)
            }
            RetroCard(Modifier.fillMaxWidth(0.86f).aspectRatio(1f), lift = 6.dp) {
                Cover(s.albumArtUri, s.title, Modifier.fillMaxSize())
                if (s.isRadio) Badge("Ao vivo", Modifier.padding(12.dp))
            }
            Spacer(Modifier.height(22.dp))
            Text(
                s.title.ifBlank { "Nada tocando" }, style = MaterialTheme.typography.headlineSmall, color = r.ink,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
            )
            if (s.artist.isNotBlank()) Text(
                s.artist, style = MaterialTheme.typography.titleMedium, color = r.inkSoft,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)
            )
            s.error?.let { ErrorCard(it) { vm.retry() } }
            if (!s.isRadio) SeekBar(s) { vm.seekTo(it) }
            Controls(s, vm::toggleShuffle, vm::skipPrev, vm::togglePause, vm::skipNext, vm::cycleRepeatMode)
            if (!s.isRadio && s.title.isNotBlank()) LyricsCard(s) { vm.seekTo(it) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    RetroCard(Modifier.fillMaxWidth().padding(top = 14.dp), fill = Pink) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Não tocou: $message", Modifier.weight(1f).padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = com.moonlight.android.ui.theme.OnColor)
            TextButton(onClick = onRetry) { Text("Tentar de novo", color = com.moonlight.android.ui.theme.OnColor) }
        }
    }
}

@Composable
private fun SeekBar(s: PlaybackState, onSeek: (Long) -> Unit) {
    val r = LocalRetro.current
    var drag by remember(s.uri) { mutableStateOf<Float?>(null) }
    val now = if (s.durationMs > 0) (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Slider(
            value = drag ?: now, enabled = s.durationMs > 0,
            onValueChange = { drag = it },
            onValueChangeFinished = { drag?.let { onSeek((it * s.durationMs).toLong()) }; drag = null },
            colors = SliderDefaults.colors(thumbColor = r.ink, activeTrackColor = r.ink, inactiveTrackColor = r.ink.copy(alpha = 0.25f))
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatMs(drag?.let { (it * s.durationMs).toLong() } ?: s.positionMs), style = MaterialTheme.typography.labelMedium, color = r.ink)
            Text(formatMs(s.durationMs), style = MaterialTheme.typography.labelMedium, color = r.ink)
        }
    }
}

@Composable
private fun Controls(s: PlaybackState, onShuffle: () -> Unit, onPrev: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit, onRepeat: () -> Unit) {
    val r = LocalRetro.current
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        ModeButton(Icons.Filled.Shuffle, "Embaralhar", s.shuffleEnabled, onShuffle)
        IconButton(onClick = onPrev, modifier = Modifier.size(52.dp)) { Icon(Icons.Filled.SkipPrevious, "Anterior", Modifier.size(36.dp), tint = r.ink) }
        RetroCard(Modifier.size(80.dp), PillShape, Yellow, 5.dp, onToggle) {
            val m = Modifier.align(Alignment.Center)
            if (s.isLoading) CircularProgressIndicator(m.size(30.dp), color = com.moonlight.android.ui.theme.OnColor, strokeWidth = 4.dp)
            else Icon(
                if (s.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (s.isPlaying) "Pausar" else "Tocar",
                m.size(40.dp), tint = com.moonlight.android.ui.theme.OnColor
            )
        }
        IconButton(onClick = onNext, modifier = Modifier.size(52.dp)) { Icon(Icons.Filled.SkipNext, "Próxima", Modifier.size(36.dp), tint = r.ink) }
        ModeButton(if (s.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat, "Repetir", s.repeatMode != Player.REPEAT_MODE_OFF, onRepeat)
    }
}

@Composable
private fun ModeButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val r = LocalRetro.current
    Box(
        Modifier.size(48.dp).clip(PillShape).background(if (on) Periwinkle else androidx.compose.ui.graphics.Color.Transparent)
            .then(if (on) Modifier.border(2.dp, r.ink, PillShape) else Modifier).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, if (on) "$label, ligado" else label, tint = if (on) com.moonlight.android.ui.theme.OnColor else r.ink) }
}

@Composable
private fun LyricsCard(s: PlaybackState, onSeek: (Long) -> Unit) {
    val vm: LyricsViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val r = LocalRetro.current
    // Espera a duração: com ela a LRCLIB acerta a versão certa da música.
    LaunchedEffect(s.title, s.artist, s.durationMs > 0) { if (s.durationMs > 0) vm.loadFor(s.title, s.artist, s.durationMs) }

    RetroCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Letra", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            when (val l = state) {
                LyricsState.Idle, LyricsState.Loading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
                LyricsState.NotFound -> Text("Não achei a letra desta música.", style = MaterialTheme.typography.bodyMedium, color = r.inkSoft)
                is LyricsState.PlainOnly -> Text(l.text, style = MaterialTheme.typography.bodyLarge)
                is LyricsState.Synced -> {
                    val active = LrcParser.activeLineIndex(l.lines, s.positionMs)
                    val list = rememberLazyListState()
                    LaunchedEffect(active) { if (active >= 0) list.animateScrollToItem((active - 2).coerceAtLeast(0)) }
                    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().height(280.dp)) {
                        itemsIndexed(l.lines) { i, line ->
                            Text(
                                line.text.ifBlank { "♪" },
                                style = if (i == active) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                                color = if (i == active) r.ink else r.inkSoft.copy(alpha = 0.65f),
                                modifier = Modifier.fillMaxWidth().clickable { onSeek(line.timeMs) }.padding(vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
