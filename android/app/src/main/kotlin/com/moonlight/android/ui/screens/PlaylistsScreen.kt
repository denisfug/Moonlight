package com.moonlight.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.moonlight.android.ui.components.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.moonlight.android.ui.viewmodel.toMediaItem
import com.moonlight.android.ui.viewmodel.playableItem
import com.moonlight.android.ui.viewmodel.PlaylistViewModel

/**
 * Playlists de usuário — gap do Mochy Music resolvido localmente (Room),
 * sem nenhuma dependência externa. Ver data/Playlist.kt e
 * docs/MOCHY_MUSIC_COMPARISON.md.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen(navController: NavController) {
    val vm: PlaylistViewModel = viewModel()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val lastMessage by vm.lastMessage.collectAsStateWithLifecycle()
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<com.moonlight.android.data.PlaylistWithCount?>(null) }
    var deleteTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    deleteTarget?.let { (id, plName) ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Excluir \"$plName\"?") },
            text = { Text("A playlist some deste aparelho. No YouTube ela continua como está.") },
            confirmButton = { TextButton(onClick = { vm.delete(id); deleteTarget = null }) { Text("Excluir") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancelar") } }
        )
    }

    LaunchedEffect(lastMessage) {
        lastMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    if (showCreateDialog) {
        PlaylistDialog("Nova playlist", "", "", { showCreateDialog = false }) { name, about -> vm.create(name, about); showCreateDialog = false }
    }
    renameTarget?.let { t ->
        PlaylistDialog("Editar playlist", t.name, t.about, { renameTarget = null }) { n, a -> vm.edit(t.id, n, a); renameTarget = null }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Playlists") },
                navigationIcon = {
                    if (!com.moonlight.android.ui.components.LocalTv.current) IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, "Voltar")
                    }
                }
            )
        },
        bottomBar = { ChromeSpacer() },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Filled.Add, "Nova playlist")
            }
        }
    ) { padding ->
        if (playlists.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Filled.QueueMusic, null, Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Text("Nenhuma playlist ainda", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(4.dp))
                Text("Toque em + para criar a primeira",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(contentPadding = padding) {
                items(playlists, key = { it.id }) { pl ->
                    RetroCard(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                        onClick = { navController.navigate("playlist/${pl.id}") }
                    ) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            MosaicCover(coverList(pl.covers), pl.name, Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(pl.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${pl.trackCount} música${if (pl.trackCount != 1) "s" else ""}",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { renameTarget = pl }) { Icon(Icons.Filled.Edit, "Editar playlist") }
                            IconButton(onClick = { deleteTarget = pl.id to pl.name }) { Icon(Icons.Filled.Delete, "Excluir playlist") }
                        }
                    }
                }
            }
        }
    }
}

/** Diálogo de criar e de editar uma playlist. */
@Composable
private fun PlaylistDialog(title: String, name0: String, about0: String, onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var name by remember { mutableStateOf(name0) }
    var about by remember { mutableStateOf(about0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Nome") }, singleLine = true)
                OutlinedTextField(about, { about = it }, Modifier.fillMaxWidth(), label = { Text("Descrição (opcional)") }, maxLines = 4)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(name, about) }, enabled = name.isNotBlank()) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

internal fun coverList(covers: String?) = covers?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

@Composable
fun PlaylistDetailScreen(navController: NavController, playlistId: Long) {
    val vm: PlaylistViewModel = viewModel()
    val pbVm = playbackViewModel()
    val playback by pbVm.state.collectAsStateWithLifecycle()
    val items by vm.itemsOf(playlistId).collectAsStateWithLifecycle(initialValue = emptyList())
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val pl = playlists.firstOrNull { it.id == playlistId }
    var editing by remember { mutableStateOf(false) }
    var arranging by remember { mutableStateOf(false) }
    fun play(index: Int, shuffle: Boolean = false) {
        if (items.isEmpty()) return
        pbVm.setShuffleEnabled(shuffle)
        pbVm.playQueue(items.map { playableItem(it.uri, it.title, it.artist, it.albumArtUri) }, index)
        navController.navigate("player")
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val writes = remember { com.moonlight.android.data.GoogleAuth.writes(context) }
    var exporting by remember { mutableStateOf(false) }
    if (exporting) AlertDialog(
        onDismissRequest = { exporting = false },
        title = { Text("Levar para o YouTube?") },
        text = { Text("Cria uma playlist privada com este nome na sua conta. Depois, o que mudar aqui muda lá, e o que mudar lá muda aqui.") },
        confirmButton = { TextButton({ exporting = false; vm.export(playlistId) }) { Text("Criar") } },
        dismissButton = { TextButton({ exporting = false }) { Text("Cancelar") } }
    )
    if (editing && pl != null) PlaylistDialog("Editar playlist", pl.name, pl.about, { editing = false }) { n, a -> vm.edit(playlistId, n, a); editing = false }

    val message by vm.lastMessage.collectAsStateWithLifecycle()
    val bar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(playlistId) { vm.sync(playlistId) }
    LaunchedEffect(message) { message?.let { vm.consumeMessage(); scope.launch { bar.showSnackbar(it) } } }
    fun drop(entry: com.moonlight.android.data.PlaylistItemEntity) {
        vm.removeItem(entry)
        scope.launch {
            bar.currentSnackbarData?.dismiss()
            if (bar.showSnackbar("Saiu da playlist", "Desfazer", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) vm.putBack(entry)
        }
    }
    // Recomendações e busca no fim da lista, para encher a playlist sem sair dela.
    val here = remember(items) { items.map { it.uri }.toSet() }
    var round by remember { mutableIntStateOf(0) }
    var recs by remember { mutableStateOf<List<com.moonlight.android.data.online.OnlineTrack>?>(null) }
    LaunchedEffect(round) {
        recs = null
        // A lista leva um instante para sair do banco; vazia depois disso é vazia mesmo.
        val now = kotlinx.coroutines.withTimeoutOrNull(700) { snapshotFlow { items }.first { it.isNotEmpty() } } ?: emptyList()
        recs = try { com.moonlight.android.data.Recommend.forPlaylist(context, now, round) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    var find by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var asked by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<com.moonlight.android.data.online.OnlineTrack>?>(null) }
    LaunchedEffect(find, asked) {
        found = null
        if (find.isBlank()) return@LaunchedEffect
        if (asked != find) kotlinx.coroutines.delay(600)
        found = try { com.moonlight.android.data.online.OnlineMusic.search(find.trim()).distinctBy { it.uri }.take(12) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }
    // Buscando, o campo sobe para o topo: os resultados ficariam atrás do teclado.
    val rows = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(find.isNotBlank(), found) { if (find.isNotBlank()) rows.animateScrollToItem(1 + items.size.coerceAtLeast(1), -with(density) { 40.dp.roundToPx() }) }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().imePadding(), rows, contentPadding = PaddingValues(bottom = LocalChromeHeight.current)) {
        item {
            CollectionHeader(
                pl?.name ?: "Playlist", (if (items.size == 1) "1 música" else "${items.size} músicas") + if (pl?.source.isNullOrBlank()) "" else if (writes && pl?.source?.startsWith("ytme:") == true) ", igual no YouTube" else ", acompanha o YouTube", coverList(pl?.covers), items.isNotEmpty(),
                onPlay = { play(0) }, onShuffle = { play(items.indices.random(), true) }, about = pl?.about.orEmpty(),
                top = {
                    RoundIconButton(Icons.Filled.ArrowBack, "Voltar", { navController.popBackStack() })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (items.isNotEmpty()) RoundIconButton(if (arranging) Icons.Filled.Check else Icons.Filled.SwapVert, if (arranging) "Pronto" else "Organizar", { arranging = !arranging })
                        if (writes && pl != null && pl.source.isBlank() && items.isNotEmpty()) RoundIconButton(Icons.Filled.CloudUpload, "Levar para o YouTube", { exporting = true })
                        RoundIconButton(Icons.Filled.Edit, "Editar nome e descrição", { editing = true })
                    }
                }
            )
        }
        if (items.isEmpty()) item {
            EmptyCard("Playlist vazia", "Procure uma música e toque no botão de adicionar.", "Buscar músicas", Icons.Filled.Search) { navController.navigate("search") }
        }
        itemsIndexed(items, key = { _, item -> item.id }, contentType = { _, _ -> "track" }) { index, entry ->
            SwipeTrack(
                { pbVm.enqueue(playableItem(entry.uri, entry.title, entry.artist, entry.albumArtUri)) },
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), { drop(entry) }
            ) { TrackRow(entry.title, entry.artist, entry.albumArtUri, active = playback.uri == entry.uri, uri = entry.uri, removeLabel = "Tirar desta playlist", onRemove = { drop(entry) }, onClick = { play(index) }) {
                if (arranging) {
                    IconButton({ vm.moveItem(items, index, -1) }, Modifier.size(40.dp), index > 0) { Icon(Icons.Filled.KeyboardArrowUp, "Mover para cima") }
                    IconButton({ vm.moveItem(items, index, 1) }, Modifier.size(40.dp), index < items.size - 1) { Icon(Icons.Filled.KeyboardArrowDown, "Mover para baixo") }
                    IconButton({ drop(entry) }, Modifier.size(40.dp)) { Icon(Icons.Filled.Close, "Remover") }
                }
            } }
        }
        if (!arranging) {
            item(key = "achar") {
                Column(Modifier.padding(horizontal = 16.dp).padding(top = 18.dp)) {
                    SectionTitle("Adicionar músicas")
                    RetroSearch(find, { find = it }, "Buscar para esta playlist", Modifier.padding(vertical = 6.dp)) { asked = find }
                    if (find.isBlank()) SectionTitle("Recomendadas", Modifier.padding(top = 6.dp), if (recs == null) null else "Trocar") { round++ }
                }
            }
            val list = if (find.isNotBlank()) found else recs?.filter { it.uri !in here }?.take(8)
            if (list == null) item(key = "esperando") { Box(Modifier.fillMaxWidth().padding(28.dp), Alignment.Center) { CircularProgressIndicator() } }
            else if (list.isEmpty()) item(key = "nada") { Text(if (find.isNotBlank()) "Nada com \"$find\"." else "Sem recomendações agora. Confira a internet ou toque em Trocar.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium) }
            else items(list, key = { "rec:" + it.uri }, contentType = { "track" }) { t ->
                TrackRow(t.title, t.artist, t.coverUrl, playback.uri == t.uri, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), uri = t.uri, keepTrailing = true, onClick = {
                    pbVm.setShuffleEnabled(false); pbVm.playQueue(listOf(t.toMediaItem())); navController.navigate("player")
                }) {
                    if (t.uri in here) Icon(Icons.Filled.Check, "Já está na playlist", Modifier.padding(12.dp))
                    else IconButton({ vm.addTrack(playlistId, pl?.name ?: "Playlist", t.title, t.artist, t.uri, t.coverUrl) }) { Icon(Icons.Filled.AddCircleOutline, "Adicionar a esta playlist") }
                }
            }
        }
    }
    SnackbarHost(bar, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalChromeHeight.current))
    }
}

/**
 * Bottom sheet "Adicionar à playlist" — usado a partir da tela de Música.
 * Mostra as playlists existentes e permite criar uma nova na hora.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    title: String,
    artist: String,
    uri: String,
    albumArtUri: String?,
    onDismiss: () -> Unit
) {
    val vm: PlaylistViewModel = viewModel()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    var showCreateDialog by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState()

    if (showCreateDialog) {
        PlaylistDialog("Nova playlist", "", "", { showCreateDialog = false }) { name, about -> vm.create(name, about); showCreateDialog = false }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Adicionar à playlist", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            if (playlists.isEmpty()) {
                Text(
                    "Nenhuma playlist ainda. Crie uma abaixo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                playlists.forEach { pl ->
                    ListItem(
                        headlineContent = { Text(pl.name) },
                        supportingContent = { Text("${pl.trackCount} faixas") },
                        leadingContent = { Icon(Icons.Filled.QueueMusic, null) },
                        modifier = Modifier.clickable {
                            vm.addTrack(pl.id, pl.name, title, artist, uri, albumArtUri)
                            onDismiss()
                        }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Filled.Add, null)
                Spacer(Modifier.width(4.dp))
                Text("Nova playlist")
            }
        }
    }
}
