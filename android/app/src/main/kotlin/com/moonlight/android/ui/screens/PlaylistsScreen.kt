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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.navigation.NavController
import com.moonlight.android.ui.viewmodel.PlaybackViewModel
import com.moonlight.android.ui.viewmodel.PlaylistViewModel
import kotlinx.coroutines.launch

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
    var renameTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(lastMessage) {
        lastMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = "Nova playlist",
            initialValue = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name -> vm.create(name); showCreateDialog = false }
        )
    }
    renameTarget?.let { (id, currentName) ->
        PlaylistNameDialog(
            title = "Renomear playlist",
            initialValue = currentName,
            onDismiss = { renameTarget = null },
            onConfirm = { name -> vm.rename(id, name); renameTarget = null }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Playlists") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, "Voltar")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.importFromMochy() }) {
                        Icon(Icons.Filled.Download, "Importar do Mochy Music")
                    }
                }
            )
        },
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
                    ListItem(
                        headlineContent = { Text(pl.name) },
                        supportingContent = {
                            Text("${pl.trackCount} faixa${if (pl.trackCount != 1) "s" else ""}")
                        },
                        leadingContent = { Icon(Icons.Filled.QueueMusic, null) },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { renameTarget = pl.id to pl.name }) {
                                    Icon(Icons.Filled.Edit, "Renomear playlist")
                                }
                                IconButton(onClick = { vm.delete(pl.id) }) {
                                    Icon(Icons.Filled.Delete, "Excluir playlist")
                                }
                            }
                        },
                        modifier = Modifier.clickable { navController.navigate("playlist/${pl.id}") }
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

/** Diálogo reutilizado tanto para criar quanto para renomear uma playlist. */
@Composable
private fun PlaylistNameDialog(title: String, initialValue: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text("Nome") }, singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(navController: NavController, playlistId: Long) {
    val vm: PlaylistViewModel = viewModel()
    val pbVm: PlaybackViewModel = viewModel()
    val items by vm.itemsOf(playlistId).collectAsStateWithLifecycle(initialValue = emptyList())
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val name = playlists.firstOrNull { it.id == playlistId }?.name ?: "Playlist"
    var showRenameDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val noPlaybackMessage = "Faixa importada (só metadados) — sem reprodução direta disponível"

    if (showRenameDialog) {
        PlaylistNameDialog(
            title = "Renomear playlist",
            initialValue = name,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName -> vm.rename(playlistId, newName); showRenameDialog = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, "Voltar")
                    }
                },
                actions = {
                    IconButton(onClick = { showRenameDialog = true }) {
                        Icon(Icons.Filled.Edit, "Renomear playlist")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (items.isNotEmpty()) {
                FloatingActionButton(onClick = {
                    val playable = items.filterNot { it.uri.startsWith("youtube:") }
                    if (playable.isEmpty()) {
                        scope.launch { snackbarHostState.showSnackbar(noPlaybackMessage) }
                        return@FloatingActionButton
                    }
                    val mediaItems = playable.map { entry ->
                        MediaItem.Builder()
                            .setUri(entry.uri)
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(entry.title)
                                    .setArtist(entry.artist)
                                    .setArtworkUri(entry.albumArtUri?.let { android.net.Uri.parse(it) })
                                    .build()
                            )
                            .build()
                    }
                    pbVm.playQueue(mediaItems, startIndex = 0)
                    navController.navigate("player")
                }) {
                    Icon(Icons.Filled.PlayArrow, "Tocar tudo")
                }
            }
        }
    ) { padding ->
        if (items.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Playlist vazia", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(4.dp))
                Text("Adicione faixas pela tela de Música",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(contentPadding = padding) {
                itemsIndexed(items, key = { _, item -> item.id }) { index, entry ->
                    ListItem(
                        headlineContent = { Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(entry.artist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { Icon(Icons.Filled.MusicNote, null) },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { vm.moveItem(items, index, -1) },
                                    enabled = index > 0,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Filled.KeyboardArrowUp, "Mover para cima")
                                }
                                IconButton(
                                    onClick = { vm.moveItem(items, index, 1) },
                                    enabled = index < items.size - 1,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Filled.KeyboardArrowDown, "Mover para baixo")
                                }
                                IconButton(onClick = { vm.removeItem(entry.id) }) {
                                    Icon(Icons.Filled.Close, "Remover")
                                }
                            }
                        },
                        modifier = Modifier.clickable {
                            if (entry.uri.startsWith("youtube:")) {
                                scope.launch { snackbarHostState.showSnackbar(noPlaybackMessage) }
                            } else {
                                pbVm.play(uri = entry.uri, title = entry.title, artist = entry.artist,
                                    albumArtUri = entry.albumArtUri, isRadio = false)
                                navController.navigate("player")
                            }
                        }
                    )
                    HorizontalDivider()
                }
            }
        }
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
        PlaylistNameDialog(
            title = "Nova playlist",
            initialValue = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name -> vm.create(name); showCreateDialog = false }
        )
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
