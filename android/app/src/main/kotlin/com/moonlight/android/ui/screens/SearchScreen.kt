package com.moonlight.android.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.moonlight.android.data.online.OnlineTrack
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.toMediaItem

/** Busca no YouTube Music. Aceita também link de playlist do YouTube ou do Spotify. */
@Composable
fun SearchScreen(navController: NavController) {
    val vm = onlineViewModel()
    val pbVm = playbackViewModel()
    val s by vm.search.collectAsStateWithLifecycle()
    val playback by pbVm.state.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf<OnlineTrack?>(null) }
    adding?.let { t -> AddToPlaylistSheet(t.title, t.artist, t.uri, t.coverUrl) { adding = null } }

    val side = Modifier.padding(horizontal = 16.dp)
    val isLink = vm.isPlaylistLink(text)
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(top = 12.dp, bottom = LocalChromeHeight.current)
    ) {
        item { SpaceHeader("Buscar", "YouTube Music e suas fontes", side) }
        item { RetroSearch(text, { text = it }, "Música, artista ou link de playlist", side.padding(vertical = 6.dp)) { vm.search(text) } }
        item { MessageCard(side) }
        if (isLink) item {
            RetroButton("Importar esta playlist", { vm.importLink(text); text = "" }, side.padding(vertical = 8.dp).fillMaxWidth(), Icons.Filled.Download)
        }
        if (s.searched.isBlank() && !isLink) item {
            Column(side) {
                SectionTitle("Trazer playlists")
                QuickChipsGrid(
                    listOf(
                        QuickChip("YT Music", Icons.Filled.PlayCircle, Pink) { navController.navigate("youtube") },
                        QuickChip("Spotify", Icons.Filled.LibraryMusic, Periwinkle) { navController.navigate("spotify") },
                        QuickChip("Playlists", Icons.Filled.QueueMusic, Yellow) { navController.navigate("playlists") },
                        QuickChip("Mais fontes", Icons.Filled.Storefront, Pink) { navController.navigate("sources") }
                    )
                )
            }
        }
        if (s.loading) item {
            Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        s.error?.let { e -> item { EmptyCard("A busca falhou", e, "Tentar de novo", Icons.Filled.Refresh) { vm.search(s.searched) } } }
        if (!s.loading && s.error == null && s.searched.isNotBlank() && s.results.isEmpty() && s.others.isEmpty()) item {
            Text("Nenhuma música com \"${s.searched}\".", side.padding(vertical = 24.dp), style = MaterialTheme.typography.bodyLarge)
        }
        if (s.artists.isNotEmpty()) item {
            androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(s.artists.size) { i -> ArtistChip(s.artists[i]) { navController.openCard(s.artists[i]) } }
            }
        }
        itemsIndexed(s.results, contentType = { _, _ -> "track" }) { i, t ->
            SwipeTrack({ pbVm.enqueue(t.toMediaItem()) }, side.padding(vertical = 4.dp)) {
            TrackRow(
                t.title, t.artist, t.coverUrl, active = playback.uri == t.uri, uri = t.uri,
                meta = if (t.durationMs > 0) formatMs(t.durationMs) else null,
                modifier = Modifier,
                onClick = {
                    // O resto da busca é a mesma música em outras versões: depois dela vêm as parecidas (o serviço acrescenta).
                    pbVm.setShuffleEnabled(false)
                    pbVm.playQueue(listOf(t.toMediaItem()))
                    navController.navigate("player")
                }
            ) { IconButton(onClick = { adding = t }) { Icon(Icons.Filled.PlaylistAdd, "Adicionar à playlist") } }
            }
        }
        s.others.forEach { shelf ->
            item { SectionTitle(shelf.source, side) }
            itemsIndexed(shelf.tracks, contentType = { _, _ -> "track" }) { i, t ->
                SwipeTrack({ pbVm.enqueue(t.toMediaItem()) }, side.padding(vertical = 4.dp)) {
                TrackRow(
                    t.title, t.artist, t.coverUrl, active = playback.uri == t.uri, uri = t.uri,
                    meta = if (t.durationMs > 0) formatMs(t.durationMs) else null,
                    modifier = Modifier,
                    onClick = {
                        pbVm.playQueue(shelf.tracks.map { it.toMediaItem() }, i)
                        navController.navigate("player")
                    }
                ) { IconButton(onClick = { adding = t }) { Icon(Icons.Filled.PlaylistAdd, "Adicionar à playlist") } }
                }
            }
        }
    }
}

/** Aviso do que está acontecendo com importações e login. */
@Composable
fun MessageCard(modifier: Modifier = Modifier) {
    val vm = onlineViewModel()
    val message by vm.message.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val m = message ?: return
    RetroCard(modifier.fillMaxWidth().padding(vertical = 8.dp), fill = Yellow, lift = 3.dp) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            val ink = com.moonlight.android.ui.theme.OnColor
            if (busy) { CircularProgressIndicator(Modifier.size(20.dp), color = ink, strokeWidth = 3.dp); Spacer(Modifier.width(12.dp)) }
            Text(m, Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium, color = ink)
            if (!busy) IconButton(onClick = vm::consumeMessage) { Icon(Icons.Filled.Close, "Fechar aviso", tint = ink) }
        }
    }
}
