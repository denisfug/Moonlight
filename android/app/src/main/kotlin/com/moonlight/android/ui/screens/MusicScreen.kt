package com.moonlight.android.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.MusicHistoryRepository
import com.moonlight.android.data.TrackMeta
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.LocalTrack
import com.moonlight.android.ui.viewmodel.MusicViewModel
import com.moonlight.android.ui.viewmodel.playableItem
import com.moonlight.android.ui.viewmodel.toMediaItem
import kotlinx.coroutines.launch

@Composable
fun MusicScreen(navController: NavController) {
    val vm: MusicViewModel = appViewModel()
    val pbVm = playbackViewModel()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val playback by pbVm.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val history = remember { MusicHistoryRepository(MoonlightDatabase.get(ctx).musicHistoryDao()) }
    val played by history.recent.collectAsStateWithLifecycle(initialValue = emptyList())
    // Limpar só esvazia esta fileira; a retrospectiva continua contando.
    val keep = remember { ctx.getSharedPreferences("recent", 0) }
    var since by remember { mutableStateOf(keep.getLong("since", 0)) }
    val mixing by pbVm.finding.collectAsStateWithLifecycle()
    val forYou by com.moonlight.android.data.ForYou.page.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(1500); com.moonlight.android.data.ForYou.load(ctx) }
    val recap = remember { com.moonlight.android.data.RecapSeason.now() }
    val hold = LocalHold.current
    // Tirada daqui, a música só volta se tocar de novo.
    var gone by remember { mutableStateOf(keep.getStringSet("tiradas", emptySet())!!.toSet()) }
    val recent = remember(played, since, gone) { played.filter { it.playedAt > since && "${it.rowId}" !in gone } }

    var query by remember { mutableStateOf("") }
    val shown = remember(tracks, query) {
        if (query.isBlank()) tracks else tracks.filter {
            it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true)
        }
    }

    var adding by remember { mutableStateOf<LocalTrack?>(null) }
    adding?.let { t ->
        AddToPlaylistSheet(t.title, t.artist, t.uri.toString(), t.albumArtUri?.toString()) { adding = null }
    }

    val audioPerm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, audioPerm) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[audioPerm] == true) { allowed = true; vm.scan() }
    }
    val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(audioPerm, Manifest.permission.POST_NOTIFICATIONS) else arrayOf(audioPerm)
    LaunchedEffect(Unit) { if (!allowed) ask.launch(perms) }

    fun playFrom(i: Int, shuffle: Boolean = false) {
        if (shown.isEmpty()) return
        pbVm.setShuffleEnabled(shuffle)
        pbVm.playQueue(shown.map { it.toMediaItem() }, i)
        navController.navigate("player")
    }

    val side = Modifier.padding(horizontal = 16.dp)
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(top = 12.dp, bottom = LocalChromeHeight.current)
    ) {
        item {
            SpaceHeader("Música", if (tracks.isEmpty()) "Sua nave sonora" else "${tracks.size} músicas no aparelho", side)
        }
        item { RetroSearch(query, { query = it }, "Título, artista ou álbum", side.padding(vertical = 6.dp)) }
        if (query.isBlank()) item {
            QuickChipsGrid(
                listOf(
                    QuickChip("Tocar tudo", Icons.Filled.PlayArrow, Yellow) { playFrom(0) },
                    QuickChip(if (mixing) "Escolhendo..." else "Aleatório", Icons.Filled.Shuffle, Periwinkle) { pbVm.smartShuffle(tracks) { ok -> navController.navigate(if (ok) "player" else "foryou") } },
                    QuickChip("Playlists", Icons.Filled.QueueMusic, Pink) { navController.navigate("playlists") },
                    QuickChip("Para você", Icons.Filled.AutoAwesome, Yellow) { navController.navigate("foryou") }
                ),
                side.padding(vertical = 8.dp)
            )
        }
        if (query.isBlank() && recap != null) item {
            RetroCard(side.padding(vertical = 6.dp).fillMaxWidth(), fill = Yellow, onClick = { navController.navigate("recap") }) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconDot(Icons.Filled.AutoAwesome, Pink)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Sua retrospectiva de ${recap.name}", style = MaterialTheme.typography.titleMedium, color = OnColor)
                        Text("Veja o que você mais ouviu", style = MaterialTheme.typography.bodyMedium, color = OnColor)
                    }
                }
            }
        }
        if (query.isBlank() && forYou.mixes.isNotEmpty()) {
            item { SectionTitle("Feitas para você", side, "Ver tudo") { navController.navigate("foryou") } }
            item { MixRow(forYou.mixes, navController) }
        }
        if (query.isBlank() && recent.isNotEmpty()) {
            item { SectionTitle("Tocadas há pouco", side, "Limpar") { since = System.currentTimeMillis(); keep.edit().putLong("since", since).apply() } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(recent.take(20), key = { _, e -> e.rowId }) { i, e ->
                        DiscoverCard(e.title, e.artist, e.albumArtUri, if (i == 0) "Última" else null, onHold = {
                            hold(HeldItem(e.title, e.artist, e.albumArtUri, e.uri, removeLabel = "Tirar de Tocadas há pouco") {
                                gone = gone + "${e.rowId}"; keep.edit().putStringSet("tiradas", gone).apply()
                            })
                        }) {
                            // Recentes a partir desta e, depois, o resto do aparelho embaralhado:
                            // música sozinha na fila não teria para onde passar no final.
                            val now = recent.drop(i).map { playableItem(it.uri, it.title, it.artist, it.albumArtUri) }
                            val known = now.map { it.mediaId }.toSet()
                            pbVm.setShuffleEnabled(false)
                            pbVm.playQueue(now + tracks.filter { it.uri.toString() !in known }.shuffled().map { it.toMediaItem() })
                            navController.navigate("player")
                        }
                    }
                }
            }
        }
        item {
            SectionTitle(if (query.isBlank()) "Suas músicas" else "${shown.size} encontradas", side.padding(top = 6.dp), "Atualizar") { vm.scan() }
        }
        when {
            loading && tracks.isEmpty() -> item {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            !allowed -> item {
                EmptyCard("O app ainda não pode ver suas músicas", "Libere o acesso ao áudio para listar o que está no aparelho.",
                    "Liberar acesso", Icons.Filled.LockOpen) { ask.launch(perms) }
            }
            tracks.isEmpty() -> item {
                EmptyCard("Nenhuma música no aparelho", "Procure qualquer música no YouTube Music.",
                    "Buscar online", Icons.Filled.Search) { navController.navigate("search") }
            }
            shown.isEmpty() -> item {
                EmptyCard("Nada com \"$query\"", "Tente encontrar no YouTube Music.",
                    "Buscar online", Icons.Filled.Search) { navController.navigate("search") }
            }
        }
        itemsIndexed(shown, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, t ->
            SwipeTrack({ pbVm.enqueue(t.toMediaItem()) }, side.padding(vertical = 4.dp)) { TrackRow(
                t.title, if (TrackMeta.isUnknown(t.artist)) "Artista desconhecido" else t.artist, t.albumArtUri?.toString(),
                active = playback.uri == t.uri.toString(), uri = t.uri.toString(), meta = formatMs(t.durationMs),
                onClick = { playFrom(i) }
            ) {
                IconButton(onClick = { adding = t }) { Icon(Icons.Filled.PlaylistAdd, "Adicionar à playlist") }
            } }
        }
    }
}

@Composable
fun EmptyCard(title: String, text: String, button: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    RetroCard(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            RetroButton(button, onClick, icon = icon)
        }
    }
}

internal fun formatMs(ms: Long): String {
    val total = ms / 1000
    return "%d:%02d".format(total / 60, total % 60)
}
