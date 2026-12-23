package com.moonlight.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.PlaybackState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeChild

private data class Tab(val label: String, val icon: ImageVector, val route: String)

private val tabs = listOf(
    Tab("Música", Icons.Filled.MusicNote, "music"),
    Tab("Buscar", Icons.Filled.Search, "search"),
    Tab("Filmes", Icons.Filled.Movie, "movies"),
    Tab("Séries", Icons.Filled.Tv, "series"),
    Tab("Conta", Icons.Filled.Person, "account"),
)

/** Altura ocupada pela barra (e mini-player): as listas deixam esse espaço no fim. */
val LocalChromeHeight = compositionLocalOf { 0.dp }

@Composable
fun ChromeSpacer(extra: Dp = 0.dp) = Spacer(Modifier.height(LocalChromeHeight.current + extra))

@Composable
private fun Modifier.glass(haze: HazeState, shape: androidx.compose.ui.graphics.Shape): Modifier {
    val r = LocalRetro.current
    return clip(shape)
        .hazeChild(haze, shape, HazeStyle(tint = r.glass, blurRadius = 24.dp, noiseFactor = 0.04f))
        .border(2.dp, r.ink, shape)
}

/** Barra e mini-player de vidro: o conteúdo passa por trás desfocado. */
@Composable
fun BottomChrome(
    haze: HazeState, route: String?, state: PlaybackState, modifier: Modifier = Modifier,
    onTab: (String) -> Unit, onOpenPlayer: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 14.dp).navigationBarsPadding().padding(bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.hasTrack) MiniPlayer(haze, state, onOpenPlayer, onToggle, onNext)
        Row(
            Modifier.fillMaxWidth().height(66.dp).glass(haze, RoundedCornerShape(24.dp)).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { t ->
                val on = t.route == route
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp))
                        .clickable(role = Role.Tab) { onTab(t.route) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        Modifier.size(width = 46.dp, height = 28.dp).clip(PillShape)
                            .background(if (on) Yellow else Color.Transparent)
                            .then(if (on) Modifier.border(2.dp, OnColor, PillShape) else Modifier),
                        contentAlignment = Alignment.Center
                    ) { Icon(t.icon, null, Modifier.size(19.dp), tint = if (on) OnColor else LocalRetro.current.ink) }
                    Text(t.label, style = MaterialTheme.typography.labelSmall, color = LocalRetro.current.ink, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(haze: HazeState, s: PlaybackState, onOpen: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit) {
    val r = LocalRetro.current
    Box(Modifier.fillMaxWidth().height(60.dp).glass(haze, RoundedCornerShape(20.dp)).clickable(onClick = onOpen)) {
        Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(s.albumArtUri, s.title, Modifier.size(42.dp).clip(CircleShape).border(2.dp, r.ink, CircleShape))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.titleSmall, color = r.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.error ?: s.artist, style = MaterialTheme.typography.bodySmall, color = r.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onToggle) {
                if (s.isLoading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp, color = r.ink)
                else Icon(if (s.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (s.isPlaying) "Pausar" else "Tocar", tint = r.ink)
            }
            IconButton(onClick = onNext) { Icon(Icons.Filled.SkipNext, "Próxima", tint = r.ink) }
        }
        if (s.durationMs > 0) Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth(s.positionMs.toFloat().div(s.durationMs).coerceIn(0f, 1f))
                .height(4.dp).background(Yellow)
        )
    }
}
