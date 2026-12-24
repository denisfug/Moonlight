package com.moonlight.android.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.Periwinkle

/** Capa única, ou quatro capas juntas quando há músicas de discos diferentes. */
@Composable
fun MosaicCover(covers: List<String>, seed: String, modifier: Modifier = Modifier, px: Int = CARD) {
    if (covers.size < 4) { Cover(covers.firstOrNull(), seed, modifier, px); return }
    Column(modifier) {
        covers.take(4).chunked(2).forEach { pair ->
            Row(Modifier.weight(1f)) { pair.forEach { Cover(it, seed, Modifier.weight(1f).fillMaxHeight(), CARD) } }
        }
    }
}

/** Topo das páginas de álbum e playlist: capa sobre ela mesma desfocada, nome, descrição, Tocar e Aleatório. */
@Composable
fun CollectionHeader(
    title: String, subtitle: String, covers: List<String>, ready: Boolean,
    onPlay: () -> Unit, onShuffle: () -> Unit, about: String = "",
    top: @Composable RowScope.() -> Unit, byline: @Composable () -> Unit = {}
) {
    val r = LocalRetro.current
    val mood = rememberCoverMood(covers.firstOrNull(), title)
    Box(Modifier.fillMaxWidth()) {
        mood.blurred?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = if (r.dark) 0.55f else 0.75f) }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to r.paper.copy(alpha = 0.15f), 0.55f to r.paper.copy(alpha = 0.55f), 0.92f to r.paper)))
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, content = top)
            RetroCard(Modifier.padding(top = 4.dp).size(232.dp), lift = 7.dp, clip = true) { MosaicCover(covers, title, Modifier.fillMaxSize()) }
            Text(title, Modifier.padding(top = 18.dp), style = MaterialTheme.typography.headlineMedium, color = r.ink, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            byline()
            if (subtitle.isNotBlank()) Text(subtitle, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, color = r.inkSoft, textAlign = TextAlign.Center)
            if (about.isNotBlank()) {
                var open by remember(about) { mutableStateOf(false) }
                Text(about, Modifier.padding(top = 10.dp).clickable(remember { MutableInteractionSource() }, null) { open = !open }, style = MaterialTheme.typography.bodyMedium, color = r.ink,
                    textAlign = TextAlign.Center, maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RetroButton("Tocar", onPlay, Modifier.weight(1f), Icons.Filled.PlayArrow, enabled = ready)
                RetroButton("Aleatório", onShuffle, Modifier.weight(1f), Icons.Filled.Shuffle, Periwinkle, ready)
            }
        }
    }
}
