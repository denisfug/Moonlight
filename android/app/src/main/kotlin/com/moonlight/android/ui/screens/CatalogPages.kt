package com.moonlight.android.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.moonlight.android.data.online.*
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.viewmodel.MusicViewModel
import com.moonlight.android.ui.viewmodel.toMediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/** Carrega algo da internet e deixa tentar de novo. O MusicCatalog guarda o resultado, então voltar é imediato. */
@Composable
fun <T> rememberLoad(vararg keys: Any?, load: suspend () -> T): Pair<Load<T>, () -> Unit> {
    var attempt by remember { mutableIntStateOf(0) }
    val state = produceState<Load<T>>(Load.Loading, *keys, attempt) {
        value = Load.Loading
        value = try { Load.Ok(load()) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Load.Failed(if (e is java.net.UnknownHostException) "Sem internet." else e.message ?: "Algo deu errado")
        }
    }
    return state.value to { attempt++ }
}

fun NavController.openArtist(name: String, id: String? = null) =
    navigate("artist/${id ?: "_"}?name=${Uri.encode(name)}") { launchSingleTop = true }

fun NavController.openCard(c: CatalogCard) {
    when (c.kind) {
        CardKind.ARTIST -> openArtist(c.title, c.id)
        CardKind.ALBUM, CardKind.PLAYLIST -> navigate("collection/${c.id}" + (c.params?.let { "?p=${Uri.encode(it)}" } ?: ""))
        CardKind.VIDEO -> Unit
    }
}

@Composable
fun ArtistChip(c: CatalogCard, onClick: () -> Unit) {
    RetroCard(shape = PillShape, lift = 3.dp, onClick = onClick) {
        Row(Modifier.padding(start = 6.dp, end = 18.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(c.cover, c.title, Modifier.size(46.dp).clip(CircleShape).border(2.dp, LocalRetro.current.ink, CircleShape))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(c.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text("Ver artista", style = MaterialTheme.typography.labelMedium, color = LocalRetro.current.inkSoft)
            }
        }
    }
}

@Composable
private fun Waiting(load: Load<*>, onBack: () -> Unit, retry: () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp)) {
        BackHeader("", onBack)
        if (load is Load.Failed) EmptyCard("Não carregou", load.message, "Tentar de novo", Icons.Filled.Refresh, retry)
        else Box(Modifier.fillMaxWidth().padding(64.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

private fun LazyListScope.shelves(list: List<Shelf>, nav: NavController, playVideo: (CatalogCard) -> Unit) {
    items(list, contentType = { "shelf" }) { s ->
        Column(Modifier.padding(top = 10.dp)) {
            SectionTitle(s.title, Modifier.padding(horizontal = 16.dp), if (s.moreId != null) "Ver tudo" else null) {
                val id = s.moreId ?: return@SectionTitle
                val p = s.moreParams?.let { "p=${Uri.encode(it)}" } ?: ""
                nav.navigate(if (id.startsWith("VL")) "collection/$id?$p" else "discography/$id?$p&t=${Uri.encode(s.title)}")
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(s.cards) { c -> CatalogCardView(c) { if (c.kind == CardKind.VIDEO) playVideo(c) else nav.openCard(c) } }
            }
        }
    }
}

@Composable
private fun CatalogCardView(c: CatalogCard, onClick: () -> Unit) {
    if (c.kind == CardKind.ARTIST) Column(Modifier.width(120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RetroCard(Modifier.size(116.dp), CircleShape, clip = true, onClick = onClick) { Cover(c.cover, c.title, Modifier.fillMaxSize(), CARD) }
        Text(c.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    } else DiscoverCard(
        c.title, c.subtitle.replace(" • ", " · "), c.cover, null,
        aspect = if (c.kind == CardKind.VIDEO) 16f / 9f else 1f, width = if (c.kind == CardKind.VIDEO) 220.dp else 150.dp, onClick = onClick
    )
}

/** Página do artista: mais tocadas, álbuns, singles, playlists, parecidos e a história dele. */
@Composable
fun ArtistScreen(nav: NavController, id: String?, name: String?) {
    val (load, retry) = rememberLoad(id, name) {
        (if (id != null) MusicCatalog.artist(id) else MusicCatalog.artistByName(name.orEmpty()))
            ?: throw IllegalStateException("Não achei \"$name\" no YouTube Music.")
    }
    val a = (load as? Load.Ok)?.value ?: return Waiting(load, { nav.popBackStack() }, retry)
    val vm = playbackViewModel()
    val playback by vm.state.collectAsStateWithLifecycle()
    val local by appViewModel<MusicViewModel>().tracks.collectAsStateWithLifecycle()
    val mine = remember(local, a.name) { local.filter { it.artist.contains(a.name, true) } }
    val scope = rememberCoroutineScope()
    val r = LocalRetro.current
    val side = Modifier.padding(horizontal = 16.dp)

    fun play(list: List<OnlineTrack>, i: Int, shuffle: Boolean = false) {
        if (list.isEmpty()) return
        vm.setShuffleEnabled(shuffle)
        vm.playQueue(list.map { it.toMediaItem() }, i)
        nav.navigate("player")
    }
    /** Toca a lista completa das mais ouvidas; se não vier, as que já estão na tela. */
    fun playAll(shuffle: Boolean) = scope.launch {
        val all = a.songsId?.let { runCatching { MusicCatalog.collection(it, null).tracks }.getOrNull() }?.ifEmpty { null } ?: a.songs
        play(all, if (shuffle && all.isNotEmpty()) all.indices.random() else 0, shuffle)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalChromeHeight.current)) {
        item {
            Box(Modifier.fillMaxWidth().height(340.dp)) {
                Cover(a.photo, a.name, Modifier.fillMaxSize().padding(bottom = 3.dp), LARGE)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.25f), 0.35f to Color.Transparent, 0.62f to r.paper.copy(alpha = 0.55f), 1f to r.paper)))
                RoundIconButton(Icons.Filled.ArrowBack, "Voltar", { nav.popBackStack() }, Modifier.statusBarsPadding().padding(start = 16.dp, top = 8.dp))
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp)) {
                    Text(a.name, style = MaterialTheme.typography.displaySmall, color = r.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (a.listeners.isNotBlank()) Text(a.listeners, style = MaterialTheme.typography.titleSmall, color = r.ink)
                }
            }
        }
        item {
            Row(side.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RetroButton("Tocar", { playAll(false) }, Modifier.weight(1f), Icons.Filled.PlayArrow, enabled = a.songs.isNotEmpty())
                RetroButton("Embaralhar", { playAll(true) }, Modifier.weight(1f), Icons.Filled.Shuffle, Periwinkle, a.songs.isNotEmpty())
            }
        }
        if (a.songs.isNotEmpty()) {
            item { SectionTitle("Mais tocadas", side, if (a.songsId != null) "Ver todas" else null) { nav.navigate("collection/${a.songsId}") } }
            itemsIndexed(a.songs, contentType = { _, _ -> "track" }) { i, t ->
                TrackRow(t.title, t.artist, t.coverUrl, playback.uri == t.uri, side.padding(vertical = 4.dp), onClick = { play(a.songs, i) })
            }
        }
        if (mine.isNotEmpty()) {
            item { SectionTitle("No seu aparelho", side.padding(top = 10.dp)) }
            itemsIndexed(mine.take(10), contentType = { _, _ -> "track" }) { i, t ->
                TrackRow(t.title, t.artist, t.albumArtUri?.toString(), playback.uri == t.uri.toString(), side.padding(vertical = 4.dp), onClick = {
                    vm.setShuffleEnabled(false); vm.playQueue(mine.map { it.toMediaItem() }, i); nav.navigate("player")
                })
            }
        }
        shelves(a.shelves, nav) { c -> play(listOf(OnlineTrack(c.title, a.name, "${OnlineMusic.YT}:${c.id}", c.cover)), 0) }
        if (a.about.isNotBlank()) item {
            SectionTitle("História", side.padding(top = 10.dp))
            AboutCard(a.about, side)
        }
    }
}

/** Texto longo com "ler mais". */
@Composable
fun AboutCard(text: String, modifier: Modifier = Modifier) {
    var open by remember(text) { mutableStateOf(false) }
    RetroCard(modifier.fillMaxWidth(), onClick = { open = !open }) {
        Column(Modifier.padding(16.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = if (open) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis)
            Text(if (open) "Mostrar menos" else "Ler tudo", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Álbum ou playlist do YouTube Music. */
@Composable
fun CollectionScreen(nav: NavController, id: String, params: String?) {
    val (load, retry) = rememberLoad(id) { MusicCatalog.collection(id, params) }
    val c = (load as? Load.Ok)?.value ?: return Waiting(load, { nav.popBackStack() }, retry)
    val vm = playbackViewModel()
    val online = onlineViewModel()
    val playback by vm.state.collectAsStateWithLifecycle()
    val r = LocalRetro.current
    val side = Modifier.padding(horizontal = 16.dp)
    fun play(i: Int, shuffle: Boolean = false) {
        if (c.tracks.isEmpty()) return
        vm.setShuffleEnabled(shuffle); vm.playQueue(c.tracks.map { it.toMediaItem() }, i); nav.navigate("player")
    }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = LocalChromeHeight.current)) {
        item {
            Row(side.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                RoundIconButton(Icons.Filled.ArrowBack, "Voltar", { nav.popBackStack() })
                RoundIconButton(Icons.Filled.LibraryAdd, "Salvar nas playlists", { online.saveCollection(c.title, c.tracks) })
            }
            Column(side.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                RetroCard(Modifier.size(210.dp), lift = 6.dp, clip = true) { Cover(c.cover ?: c.tracks.firstOrNull()?.coverUrl, c.title, Modifier.fillMaxSize(), CARD) }
                Text(c.title, Modifier.padding(top = 14.dp), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                if (c.artist.isNotBlank()) TextButton(onClick = { nav.openArtist(c.artist, c.artistId) }) { Text(c.artist) }
                Text(c.subtitle, style = MaterialTheme.typography.bodyMedium, color = r.inkSoft, textAlign = TextAlign.Center)
            }
        }
        item { MessageCard(side) }
        item {
            Row(side.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RetroButton("Tocar", { play(0) }, Modifier.weight(1f), Icons.Filled.PlayArrow, enabled = c.tracks.isNotEmpty())
                RetroButton("Embaralhar", { if (c.tracks.isNotEmpty()) play(c.tracks.indices.random(), true) }, Modifier.weight(1f), Icons.Filled.Shuffle, Periwinkle, c.tracks.isNotEmpty())
            }
        }
        itemsIndexed(c.tracks, contentType = { _, _ -> "track" }) { i, t ->
            TrackRow(t.title, t.artist, t.coverUrl, playback.uri == t.uri, side.padding(vertical = 4.dp),
                if (t.durationMs > 0) formatMs(t.durationMs) else null, { play(i) })
        }
        if (c.about.isNotBlank()) item {
            SectionTitle("Sobre", side.padding(top = 10.dp))
            AboutCard(c.about, side)
        }
        shelves(c.shelves, nav) { v -> vm.playQueue(listOf(OnlineTrack(v.title, c.artist, "${OnlineMusic.YT}:${v.id}", v.cover).toMediaItem())); nav.navigate("player") }
    }
}

/** Discografia completa em grade. */
@Composable
fun DiscographyScreen(nav: NavController, id: String, params: String?, title: String) {
    val (load, retry) = rememberLoad(id, params) { MusicCatalog.grid(id, params) }
    val cards = (load as? Load.Ok)?.value ?: return Waiting(load, { nav.popBackStack() }, retry)
    val vm = playbackViewModel()
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp), Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalChromeHeight.current),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { BackHeader(title, { nav.popBackStack() }) }
        items(cards) { c ->
            DiscoverCard(c.title, c.subtitle.replace(" • ", " · "), c.cover, null, width = 180.dp) {
                if (c.kind == CardKind.VIDEO) {
                    vm.playQueue(listOf(OnlineTrack(c.title, "", "${OnlineMusic.YT}:${c.id}", c.cover).toMediaItem())); nav.navigate("player")
                } else nav.openCard(c)
            }
        }
    }
}
