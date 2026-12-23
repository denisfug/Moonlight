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
    var renameTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var deleteTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    deleteTarget?.let { (id, plName) ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Excluir \"$plName\"?") },
            text = { Text("A playlist some deste aparelho. As músicas não são apagadas.") },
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
                            PlanetArt(pl.name, Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(pl.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${pl.trackCount} música${if (pl.trackCount != 1) "s" else ""}",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { renameTarget = pl.id to pl.name }) { Icon(Icons.Filled.Edit, "Renomear playlist") }
                            IconButton(onClick = { deleteTarget = pl.id to pl.name }) { Icon(Icons.Filled.Delete, "Excluir playlist") }
                        }
                    }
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
    val pbVm = playbackViewModel()
    val playback by pbVm.state.collectAsStateWithLifecycle()
    val items by vm.itemsOf(playlistId).collectAsStateWithLifecycle(initialValue = emptyList())
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val name = playlists.firstOrNull { it.id == playlistId }?.name ?: "Playlist"
    var showRenameDialog by remember { mutableStateOf(false) }
    fun playFrom(index: Int) {
        pbVm.playQueue(items.map { playableItem(it.uri, it.title, it.artist, it.albumArtUri) }, index)
        navController.navigate("player")
    }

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
        bottomBar = { ChromeSpacer() },
        floatingActionButton = {
            if (items.isNotEmpty()) RetroButton("Tocar tudo", { playFrom(0) }, icon = Icons.Filled.PlayArrow)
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
                    TrackRow(
                        entry.title, entry.artist, entry.albumArtUri, active = playback.uri == entry.uri,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        onClick = { playFrom(index) },
                        trailing = {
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
                        }
                    )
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
