package com.moonlight.android.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.moonlight.android.ui.viewmodel.*
import kotlinx.coroutines.launch

// ──────────────────────────────────────────────────────────────
// Shared bottom navigation
// ──────────────────────────────────────────────────────────────

private data class NavItem(val label: String, val icon: ImageVector, val route: String)

private val navItems = listOf(
    // Navegacao principal reduzida as 3 areas centrais do produto (reestruturacao
    // Fase 1, item 4). "Inicio" e "Biblioteca" saem da barra: seu conteudo real
    // (favoritos, continuar assistindo, historico) ainda nao existe de verdade
    // para Filmes/Series hoje (CatalogScreen nao tem favorito nem progresso —
    // ver docs/PRODUCT_REBUILD.md), entao mover os rotulos pra dentro das abas
    // agora seria so redecorar uma tela vazia. As telas HomeScreen/LibraryScreen
    // continuam no codigo (rotas "home"/"library" preservadas), so nao aparecem
    // mais na barra; a fusao real de conteudo e o proximo passo (item 5).
    NavItem("Música",     Icons.Filled.MusicNote,   "music"),
    NavItem("Filmes",     Icons.Filled.Movie,       "movies"),
    NavItem("Séries",     Icons.Filled.Tv,          "series"),
)

@Composable
private fun MoonlightBottomBar(navController: NavController, currentRoute: String) {
    NavigationBar {
        navItems.forEach { item ->
            NavigationBarItem(
                icon = { Icon(item.icon, contentDescription = item.label) },
                label = { Text(item.label, maxLines = 1) },
                selected = currentRoute == item.route,
                onClick = {
                    if (currentRoute != item.route) {
                        navController.navigate(item.route) {
                            popUpTo("home") { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Home screen
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(navController: NavController) {
    val libVm: LibraryViewModel = viewModel()
    val history by libVm.history.collectAsStateWithLifecycle(emptyList())
    val favorites by libVm.favorites.collectAsStateWithLifecycle(emptyList())

    Scaffold(
        topBar = { TopAppBar(title = { Text("Moonlight HB") }) },
        bottomBar = { MoonlightBottomBar(navController, "home") }
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item { SectionHeader("Continuar assistindo") }
            if (history.isEmpty()) {
                item {
                    Text("Nenhum item ainda", Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(history.take(10)) { item ->
                    ListItem(
                        headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            if (item.durationMs > 0) {
                                LinearProgressIndicator(
                                    progress = { item.progress.toFloat() },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                )
                            }
                        },
                        leadingContent = { Icon(Icons.Filled.PlayCircle, null) },
                        modifier = Modifier.clickable { }
                    )
                }
            }
            item { SectionHeader("Favoritos") }
            if (favorites.isEmpty()) {
                item {
                    Text("Nenhum favorito", Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(favorites.take(10)) { item ->
                    ListItem(
                        headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { Icon(Icons.Filled.Favorite, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { }
                    )
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Music screen — local MP3 scanner
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(navController: NavController) {
    val vm: MusicViewModel = viewModel()
    val pbVm: PlaybackViewModel = viewModel()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val pbState by pbVm.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    // Histórico de reprodução musical — ver docs/MOCHY_MUSIC_COMPARISON.md.
    val historyRepo = remember {
        com.moonlight.android.data.MusicHistoryRepository(
            com.moonlight.android.data.MoonlightDatabase.get(ctx).musicHistoryDao()
        )
    }
    val recentlyPlayed by historyRepo.recent.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()

    // Busca/filtro local (título/artista/álbum) — útil para bibliotecas grandes.
    var searchQuery by remember { mutableStateOf("") }
    val filteredTracks = remember(tracks, searchQuery) {
        if (searchQuery.isBlank()) tracks
        else tracks.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.artist.contains(searchQuery, ignoreCase = true) ||
                it.album.contains(searchQuery, ignoreCase = true)
        }
    }

    // Playlists de usuário — ver data/Playlist.kt e docs/MOCHY_MUSIC_COMPARISON.md.
    var addToPlaylistTrack by remember { mutableStateOf<LocalTrack?>(null) }
    addToPlaylistTrack?.let { track ->
        AddToPlaylistSheet(
            title = track.title,
            artist = track.artist,
            uri = track.uri.toString(),
            albumArtUri = track.albumArtUri?.toString(),
            onDismiss = { addToPlaylistTrack = null }
        )
    }

    val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        Manifest.permission.READ_MEDIA_AUDIO
    else
        Manifest.permission.READ_EXTERNAL_STORAGE

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) vm.scan() }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(ctx, perm) != PackageManager.PERMISSION_GRANTED) {
            permLauncher.launch(perm)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Música") },
                actions = {
                    if (filteredTracks.isNotEmpty()) {
                        IconButton(onClick = {
                            pbVm.playQueue(filteredTracks.map { it.toMediaItem() }, startIndex = 0)
                            navController.navigate("player")
                        }) {
                            Icon(Icons.Filled.PlayArrow, "Tocar tudo")
                        }
                        IconButton(onClick = {
                            pbVm.setShuffleEnabled(true)
                            pbVm.playQueue(filteredTracks.map { it.toMediaItem() }, startIndex = filteredTracks.indices.random())
                            navController.navigate("player")
                        }) {
                            Icon(Icons.Filled.Shuffle, "Embaralhar")
                        }
                    }
                    IconButton(onClick = { navController.navigate("playlists") }) {
                        Icon(Icons.Filled.QueueMusic, "Playlists")
                    }
                    IconButton(onClick = { vm.scan() }) {
                        Icon(Icons.Filled.Refresh, "Recarregar")
                    }
                }
            )
        },
        bottomBar = { MoonlightBottomBar(navController, "music") }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (loading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else if (tracks.isEmpty()) {
                Column(Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.MusicOff, null,
                        Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    Text("Nenhum arquivo MP3 encontrado",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text("Adicione músicas ao seu dispositivo\ne toque em Recarregar",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center)
                }
            } else {
                LazyColumn {
                    // ── Discover-style header (nova direção visual pedida pelo
                    // usuário, a partir de referências de mockup tipo app de
                    // cursos + badges/mascotes retrô): busca em pílula + chips
                    // coloridos de atalho real + cards com capa e badge no
                    // lugar da fileira de chips de texto plano. Mantém a base
                    // escura/cinematográfica já definida na identidade visual
                    // (Fase 1, item 3) — não vira tema claro; o que muda é a
                    // forma dos componentes (pílulas, chips bicolor, cards com
                    // selo), não a paleta de fundo do app inteiro.
                    item {
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Buscar por título, artista ou álbum") },
                            leadingIcon = { Icon(Icons.Filled.Search, null) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Filled.Close, "Limpar busca")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            colors = TextFieldDefaults.colors(
                                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    if (searchQuery.isBlank()) item {
                        MusicQuickChipsRow(
                            onPlayAll = {
                                if (filteredTracks.isNotEmpty()) {
                                    pbVm.playQueue(filteredTracks.map { it.toMediaItem() }, startIndex = 0)
                                    navController.navigate("player")
                                }
                            },
                            onShuffle = {
                                if (filteredTracks.isNotEmpty()) {
                                    pbVm.setShuffleEnabled(true)
                                    pbVm.playQueue(filteredTracks.map { it.toMediaItem() }, startIndex = filteredTracks.indices.random())
                                    navController.navigate("player")
                                }
                            },
                            onPlaylists = { navController.navigate("playlists") },
                            onHistory = { navController.navigate("library") }
                        )
                    }
                    if (recentlyPlayed.isNotEmpty() && searchQuery.isBlank()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Em alta agora",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                TextButton(onClick = { scope.launch { historyRepo.clear() } }) {
                                    Text("Limpar")
                                }
                            }
                        }
                        item {
                            androidx.compose.foundation.lazy.LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp)
                            ) {
                                itemsIndexed(recentlyPlayed, key = { _, it -> it.rowId }) { index, entry ->
                                    MusicDiscoverCard(
                                        title = entry.title,
                                        subtitle = entry.artist,
                                        coverUri = entry.albumArtUri,
                                        badge = if (index == 0) "Recente" else null,
                                        onClick = {
                                            pbVm.play(
                                                uri = entry.uri,
                                                title = entry.title,
                                                artist = entry.artist,
                                                albumArtUri = entry.albumArtUri,
                                                isRadio = false
                                            )
                                            navController.navigate("player")
                                        }
                                    )
                                }
                            }
                        }
                        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
                    }
                    item {
                        Text(
                            "${filteredTracks.size} faixa${if (filteredTracks.size != 1) "s" else ""}",
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (filteredTracks.isEmpty()) {
                        item {
                            Text(
                                "Nenhuma faixa encontrada para \"$searchQuery\"",
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(filteredTracks, key = { it.id }) { track ->
                        val isCurrentTrack = pbState.title == track.title && pbState.isPlaying
                        ListItem(
                            headlineContent = {
                                Text(
                                    track.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (isCurrentTrack) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            supportingContent = {
                                Text("${track.artist} · ${track.album}",
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall)
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isCurrentTrack) {
                                        Icon(Icons.Filled.VolumeUp, null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp))
                                    } else {
                                        val min = track.durationMs / 60000
                                        val sec = (track.durationMs % 60000) / 1000
                                        Text("%d:%02d".format(min, sec),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { addToPlaylistTrack = track }) {
                                        Icon(Icons.Filled.PlaylistAdd, "Adicionar à playlist",
                                            modifier = Modifier.size(20.dp))
                                    }
                                }
                            },
                            leadingContent = {
                                Icon(Icons.Filled.AudioFile, null,
                                    tint = if (isCurrentTrack) MaterialTheme.colorScheme.primary
                                           else MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            modifier = Modifier.clickable {
                                pbVm.play(
                                    uri = track.uri.toString(),
                                    title = track.title,
                                    artist = track.artist,
                                    isRadio = false
                                )
                                navController.navigate("player")
                            }
                        )
                        HorizontalDivider(Modifier.padding(start = 72.dp))
                    }
                }
            }
        }
    }
}


// ──────────────────────────────────────────────────────────────
// Catalog screen (movies / series) — Stremio sources placeholder
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(navController: NavController, type: String) {
    val title = if (type == "movie") "Filmes" else "Séries"
    val route = if (type == "movie") "movies" else "series"
    val context = LocalContext.current
    val application = context.applicationContext as android.app.Application
    val vm: CatalogViewModel = viewModel(
        key = "catalog_$type",
        factory = CatalogViewModel.Factory(application, type)
    )
    val state by vm.state.collectAsStateWithLifecycle()
    // Favoritos/Continuar assistindo de verdade (Fase 1, item 5), filtrados
    // por tipo a partir do mesmo LibraryRepository usado por MetaDetailScreen
    // — antes, "Biblioteca" era uma aba separada e sempre vazia para
    // filmes/séries (ver docs/PRODUCT_REBUILD.md).
    val libVm: LibraryViewModel = viewModel(key = "library_shared")
    val favorites by libVm.favorites.collectAsStateWithLifecycle(emptyList())
    val continuing by libVm.continueWatching.collectAsStateWithLifecycle(emptyList())
    val typedFavorites = favorites.filter { it.type == type }
    val typedContinuing = continuing.filter { it.type == type }

    // Busca local por título — mesmo tratamento da Música (ver MusicScreen).
    var searchQuery by remember { mutableStateOf("") }
    val filteredRows = remember(state.rows, searchQuery) {
        if (searchQuery.isBlank()) state.rows
        else state.rows.map { row -> row.copy(items = row.items.filter { it.name.contains(searchQuery, ignoreCase = true) }) }
            .filter { it.items.isNotEmpty() }
    }
    val filteredContinuing = remember(typedContinuing, searchQuery) {
        if (searchQuery.isBlank()) typedContinuing else typedContinuing.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }
    val filteredFavorites = remember(typedFavorites, searchQuery) {
        if (searchQuery.isBlank()) typedFavorites else typedFavorites.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }

    fun navigateToLibraryItem(item: com.moonlight.android.data.LibraryItem) {
        val encodedId = java.net.URLEncoder.encode(item.id, "UTF-8")
        val encodedName = java.net.URLEncoder.encode(item.name, "UTF-8")
        val encodedPoster = java.net.URLEncoder.encode(item.poster, "UTF-8")
        navController.navigate("detail/0/$type/$encodedId/$encodedName/$encodedPoster")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                actions = {
                    IconButton(onClick = { navController.navigate("addons") }) {
                        Icon(Icons.Filled.Extension, "Gerenciar fontes")
                    }
                }
            )
        },
        bottomBar = { MoonlightBottomBar(navController, route) }
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.rows.isEmpty() && typedFavorites.isEmpty() && typedContinuing.isEmpty() ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.AddCircleOutline, null,
                        Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    Text("Nenhum catálogo de $title disponível",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text("Adicione um addon de catálogo (URL do manifest.json)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = { navController.navigate("addons") }) {
                        Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Adicionar fonte")
                    }
                }
            }
            else -> LazyColumn(contentPadding = padding) {
                // ── Discover-style header (mesma linguagem visual da Música —
                // ver docs/PRODUCT_REBUILD.md, seção "Pós-Fase-1"): busca em
                // pílula + chips bicolor de atalho real + cards com pôster e
                // selo, no lugar da fileira de pôsteres com nome embaixo.
                item {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Buscar em $title") },
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Filled.Close, "Limpar busca")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(28.dp),
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
                if (searchQuery.isBlank()) item {
                    QuickChipsRow(listOf(
                        QuickChip("Continuar", Icons.Filled.PlayArrow, com.moonlight.android.ui.theme.MoonlightRocketRed) {
                            typedContinuing.firstOrNull()?.let { navigateToLibraryItem(it) }
                        },
                        QuickChip("Favoritos", Icons.Filled.Favorite, com.moonlight.android.ui.theme.MoonlightLilac) {
                            typedFavorites.firstOrNull()?.let { navigateToLibraryItem(it) }
                        },
                        QuickChip("Fontes", Icons.Filled.Extension, com.moonlight.android.ui.theme.MoonlightStardust) {
                            navController.navigate("addons")
                        },
                        QuickChip("Atualizar", Icons.Filled.Refresh, com.moonlight.android.ui.theme.MoonlightMidPurple) {
                            vm.reload()
                        }
                    ))
                }
                if (filteredContinuing.isNotEmpty()) item {
                    DiscoverShelf(
                        title = "Continuar assistindo",
                        items = filteredContinuing.map { DiscoverShelfItem(it.id, it.name, it.poster, "Continuando") },
                        onClick = { id -> filteredContinuing.firstOrNull { it.id == id }?.let { navigateToLibraryItem(it) } }
                    )
                }
                if (filteredFavorites.isNotEmpty()) item {
                    DiscoverShelf(
                        title = "Favoritos",
                        items = filteredFavorites.map { DiscoverShelfItem(it.id, it.name, it.poster, "Favorito") },
                        onClick = { id -> filteredFavorites.firstOrNull { it.id == id }?.let { navigateToLibraryItem(it) } }
                    )
                }
                if (state.rows.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Nenhum catálogo de $title disponível ainda.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { navController.navigate("addons") }) { Text("Adicionar fonte") }
                    }
                }
                if (searchQuery.isNotBlank() && filteredRows.isEmpty()) item {
                    Text("Nada encontrado para \"$searchQuery\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp))
                }
                items(filteredRows, key = { it.sourceId.toString() + it.catalog.id }) { row ->
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Text(
                            "${row.catalog.name} · ${row.sourceName}",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        androidx.compose.foundation.lazy.LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(row.items, key = { it.id }) { meta ->
                                DiscoverCard(
                                    title = meta.name,
                                    subtitle = if (type == "movie") "Filme" else "Série",
                                    coverUri = meta.poster,
                                    badge = null,
                                    coverAspectRatio = 2f / 3f,
                                    placeholderIcon = if (type == "movie") Icons.Filled.Movie else Icons.Filled.Tv,
                                    onClick = {
                                        val encodedId = java.net.URLEncoder.encode(meta.id, "UTF-8")
                                        val encodedName = java.net.URLEncoder.encode(meta.name, "UTF-8")
                                        val encodedPoster = java.net.URLEncoder.encode(meta.poster, "UTF-8")
                                        navController.navigate("detail/${row.sourceId}/$type/$encodedId/$encodedName/$encodedPoster")
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Item mínimo exibido num DiscoverShelf (Continuar assistindo/Favoritos em Filmes/Séries). */
private data class DiscoverShelfItem(val id: String, val name: String, val poster: String, val badge: String)

/**
 * Fileira "Continuar assistindo"/"Favoritos" no mesmo estilo de card com
 * selo usado na Música (ver DiscoverCard) — substitui o LibraryShelf antigo
 * (pôster + nome embaixo, sem selo) nas telas de Filmes/Séries.
 */
@Composable
private fun DiscoverShelf(title: String, items: List<DiscoverShelfItem>, onClick: (String) -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp))
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = { it.id }) { item ->
                DiscoverCard(
                    title = item.name,
                    subtitle = title,
                    coverUri = item.poster,
                    badge = item.badge,
                    coverAspectRatio = 2f / 3f,
                    placeholderIcon = Icons.Filled.Movie,
                    onClick = { onClick(item.id) }
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Library screen — Room DB, 3 tabs
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(navController: NavController) {
    var tab by remember { mutableIntStateOf(0) }
    val vm: LibraryViewModel = viewModel()
    val favorites by vm.favorites.collectAsStateWithLifecycle(emptyList())
    val continueWatching by vm.continueWatching.collectAsStateWithLifecycle(emptyList())
    val history by vm.history.collectAsStateWithLifecycle(emptyList())

    Scaffold(
        topBar = {
            Column {
                TopAppBar(title = { Text("Biblioteca") })
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Favoritos") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Continuar") })
                    Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Histórico") })
                }
            }
        },
        bottomBar = { MoonlightBottomBar(navController, "library") }
    ) { padding ->
        val list = when (tab) {
            0 -> favorites
            1 -> continueWatching
            else -> history
        }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    when (tab) {
                        0 -> "Nenhum favorito"
                        1 -> "Nada para continuar"
                        else -> "Histórico vazio"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(contentPadding = padding) {
                items(list, key = { "${it.id}_${it.videoId}" }) { item ->
                    ListItem(
                        headlineContent = {
                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            if (tab == 1 && item.durationMs > 0) {
                                LinearProgressIndicator(
                                    progress = { item.progress.toFloat() },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                )
                            } else {
                                val type = when (item.type) {
                                    "movie" -> "Filme"
                                    "series" -> "Série"
                                    else -> item.type
                                }
                                Text(type, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        leadingContent = {
                            Icon(
                                if (item.isFavorite) Icons.Filled.Favorite else Icons.Filled.PlayCircle,
                                null,
                                tint = if (item.isFavorite) MaterialTheme.colorScheme.primary
                                       else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier.clickable { }
                    )
                    HorizontalDivider(Modifier.padding(start = 72.dp))
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Settings screen
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(navController: NavController) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Configurações") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, "Voltar")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                ListItem(
                    headlineContent = { Text("Minha Conta") },
                    supportingContent = { Text("Perfil, conta Google e dispositivo") },
                    leadingContent = {
                        Box(
                            Modifier.size(36.dp).clip(RoundedCornerShape(50))
                                .background(com.moonlight.android.ui.theme.MoonlightRocketRed),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.AccountCircle, null, Modifier.size(20.dp), tint = androidx.compose.ui.graphics.Color.White)
                        }
                    },
                    trailingContent = { Icon(Icons.Filled.ChevronRight, null) },
                    modifier = Modifier.clickable { navController.navigate("account") }
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Fontes de música") },
                    supportingContent = { Text("Subsonic/Navidrome, Internet Archive, Audius, YouTube") },
                    leadingContent = { Icon(Icons.Filled.LibraryMusic, null) },
                    modifier = Modifier.clickable { navController.navigate("sources") }
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Fontes de catálogo") },
                    supportingContent = { Text("Addons Stremio para filmes e séries") },
                    leadingContent = { Icon(Icons.Filled.Extension, null) },
                    modifier = Modifier.clickable { navController.navigate("addons") }
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Scrobble") },
                    supportingContent = { Text("Last.fm e ListenBrainz") },
                    leadingContent = { Icon(Icons.Filled.Headset, null) },
                    modifier = Modifier.clickable { navController.navigate("scrobble") }
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Sobre") },
                    supportingContent = { Text("Moonlight HB — centro multimídia homebrew") },
                    leadingContent = { Icon(Icons.Filled.Info, null) },
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Player screen — controles reais via PlaybackViewModel
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(navController: NavController) {
    val pbVm: PlaybackViewModel = viewModel()
    val state by pbVm.state.collectAsStateWithLifecycle()
    var showEqualizer by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.title.ifBlank { "Reproduzindo" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, "Voltar")
                    }
                },
                actions = {
                    if (!state.isRadio) {
                        IconButton(onClick = {
                            pbVm.refreshEqualizer()
                            showEqualizer = !showEqualizer
                        }) {
                            Icon(Icons.Filled.Tune, contentDescription = "Equalizador")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(32.dp))

            // Album art / capa
            Box(
                modifier = Modifier
                    .size(240.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (state.albumArtUri != null) {
                    AsyncImage(
                        model = state.albumArtUri,
                        contentDescription = "Capa do álbum",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        if (state.isRadio) Icons.Filled.Radio else Icons.Filled.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(80.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(32.dp))

            // Título e artista
            Text(
                text = state.title.ifBlank { "—" },
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (state.artist.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = state.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(24.dp))

            // Seek bar (apenas para faixas locais, não rádio)
            if (!state.isRadio && state.durationMs > 0) {
                val progress = if (state.durationMs > 0)
                    state.positionMs.toFloat() / state.durationMs.toFloat()
                else 0f

                Slider(
                    value = progress,
                    onValueChange = { p ->
                        pbVm.seekTo((p * state.durationMs).toLong())
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        formatMs(state.positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        formatMs(state.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (state.isRadio) {
                // Rádio: indicador LIVE
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.isPlaying) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (state.isLoading) "Carregando…" else if (state.isPlaying) "AO VIVO" else "Pausado",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.isPlaying) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Spacer(Modifier.height(24.dp))
            }

            Spacer(Modifier.height(16.dp))

            // Controles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Anterior (desabilitado em rádio)
                IconButton(
                    onClick = { pbVm.skipPrev() },
                    enabled = !state.isRadio
                ) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = "Anterior",
                        modifier = Modifier.size(36.dp),
                        tint = if (state.isRadio) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                               else MaterialTheme.colorScheme.onSurface
                    )
                }

                // Voltar 10s (desabilitado em rádio)
                IconButton(
                    onClick = { pbVm.seekBack() },
                    enabled = !state.isRadio
                ) {
                    Icon(
                        Icons.Filled.Replay10,
                        contentDescription = "Voltar 10s",
                        modifier = Modifier.size(32.dp),
                        tint = if (state.isRadio) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                               else MaterialTheme.colorScheme.onSurface
                    )
                }

                // Play / Pause — botão grande central
                FilledIconButton(
                    onClick = { pbVm.togglePause() },
                    modifier = Modifier.size(64.dp)
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 3.dp
                        )
                    } else {
                        Icon(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pausar" else "Reproduzir",
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                // Avançar 10s (desabilitado em rádio)
                IconButton(
                    onClick = { pbVm.seekForward() },
                    enabled = !state.isRadio
                ) {
                    Icon(
                        Icons.Filled.Forward10,
                        contentDescription = "Avançar 10s",
                        modifier = Modifier.size(32.dp),
                        tint = if (state.isRadio) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                               else MaterialTheme.colorScheme.onSurface
                    )
                }

                // Próximo (desabilitado em rádio)
                IconButton(
                    onClick = { pbVm.skipNext() },
                    enabled = !state.isRadio
                ) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = "Próximo",
                        modifier = Modifier.size(36.dp),
                        tint = if (state.isRadio) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                               else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Embaralhar / repetir — recursos nativos do ExoPlayer, não aplicáveis a rádio.
            if (!state.isRadio) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { pbVm.toggleShuffle() }) {
                        Icon(
                            Icons.Filled.Shuffle,
                            contentDescription = "Embaralhar",
                            tint = if (state.shuffleEnabled) MaterialTheme.colorScheme.primary
                                   else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(24.dp))
                    IconButton(onClick = { pbVm.cycleRepeatMode() }) {
                        Icon(
                            if (state.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE)
                                Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            contentDescription = "Repetir",
                            tint = if (state.repeatMode != androidx.media3.common.Player.REPEAT_MODE_OFF)
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            // Equalizador nativo Android — ver data/EqualizerController.kt.
            if (showEqualizer && !state.isRadio) {
                EqualizerSection(pbVm)
                Spacer(Modifier.height(16.dp))
            }

            // Letras sincronizadas (LRCLIB) — não exibido em rádio (sem metadados de faixa fixos).
            if (!state.isRadio && state.title.isNotBlank()) {
                LyricsSection(
                    title = state.title,
                    artist = state.artist,
                    durationMs = state.durationMs,
                    positionMs = state.positionMs
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * Equalizador nativo (android.media.audiofx.Equalizer) — ver
 * data/EqualizerController.kt e docs/MOCHY_MUSIC_COMPARISON.md.
 * Sem persistência entre reinícios do app ainda.
 */
@Composable
private fun EqualizerSection(pbVm: PlaybackViewModel) {
    val bands by pbVm.eqBands.collectAsStateWithLifecycle()
    val enabled by pbVm.eqEnabled.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Equalizador", style = MaterialTheme.typography.titleSmall)
            Switch(
                checked = enabled,
                onCheckedChange = { pbVm.setEqualizerEnabled(it) }
            )
        }
        if (bands.isEmpty()) {
            Text(
                "Equalizador indisponível para esta faixa.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val (minMb, maxMb) = pbVm.eqLevelRangeMb
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                bands.forEach { band ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "${if (band.centerFreqHz >= 1000) "${band.centerFreqHz / 1000}k" else "${band.centerFreqHz}"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        // Slider vertical via rotação (Compose não tem slider vertical nativo).
                        Box(modifier = Modifier.height(120.dp).width(48.dp), contentAlignment = Alignment.Center) {
                            Slider(
                                value = band.levelMb.toFloat(),
                                onValueChange = { pbVm.setEqualizerBand(band.index, it.toInt()) },
                                valueRange = minMb.toFloat()..maxMb.toFloat(),
                                enabled = enabled,
                                modifier = Modifier
                                    .width(120.dp)
                                    .rotate(-90f)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Seção de letras sincronizadas via LRCLIB — ver
 * ui/viewmodel/LyricsViewModel.kt e docs/MOCHY_MUSIC_COMPARISON.md.
 */
@Composable
private fun LyricsSection(title: String, artist: String, durationMs: Long, positionMs: Long) {
    val vm: com.moonlight.android.ui.viewmodel.LyricsViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(title, artist) {
        vm.loadFor(title, artist, durationMs)
    }

    when (val s = state) {
        is com.moonlight.android.ui.viewmodel.LyricsState.Idle -> {}
        is com.moonlight.android.ui.viewmodel.LyricsState.Loading -> {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
        is com.moonlight.android.ui.viewmodel.LyricsState.NotFound -> {
            Text(
                "Letra não encontrada",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        is com.moonlight.android.ui.viewmodel.LyricsState.PlainOnly -> {
            Text(
                s.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            )
        }
        is com.moonlight.android.ui.viewmodel.LyricsState.Synced -> {
            val activeIndex = remember(s.lines, positionMs) {
                com.moonlight.android.data.LrcParser.activeLineIndex(s.lines, positionMs)
            }
            val listState = rememberLazyListState()
            LaunchedEffect(activeIndex) {
                if (activeIndex >= 0) {
                    listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                itemsIndexed(s.lines) { index, line ->
                    val isActive = index == activeIndex
                    Text(
                        text = line.text.ifBlank { "♪" },
                        style = if (isActive) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.bodyMedium,
                        color = if (isActive) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp, horizontal = 16.dp)
                    )
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Shared helpers
// ──────────────────────────────────────────────────────────────

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp)
    )
}

private fun formatMs(ms: Long): String {
    val total = ms / 1000
    val min = total / 60
    val sec = total % 60
    return "%d:%02d".format(min, sec)
}

// ──────────────────────────────────────────────────────────────
// Nova direção visual (a pedido do usuário, a partir de referências de
// mockup estilo app de cursos — busca em pílula, chips coloridos bicolor
// com ícone, cards com selo "Featured" — e de logos/mascotes em estilo
// badge retrô). Aplicado por enquanto ao topo do MusicScreen como primeiro
// exemplo concreto da linguagem antes de levar para Filmes/Séries/Desktop.
// Mantém a base escura/cinematográfica já definida (Fase 1, item 3): o que
// muda é a forma dos componentes, não a paleta de fundo do app inteiro.
// ──────────────────────────────────────────────────────────────

private data class QuickChip(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val color: androidx.compose.ui.graphics.Color, val onClick: () -> Unit)

@Composable
private fun MusicQuickChipsRow(
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onPlaylists: () -> Unit,
    onHistory: () -> Unit
) {
    QuickChipsRow(listOf(
        QuickChip("Tocar tudo", Icons.Filled.PlayArrow, com.moonlight.android.ui.theme.MoonlightRocketRed, onPlayAll),
        QuickChip("Embaralhar", Icons.Filled.Shuffle, com.moonlight.android.ui.theme.MoonlightLilac, onShuffle),
        QuickChip("Playlists", Icons.Filled.QueueMusic, com.moonlight.android.ui.theme.MoonlightStardust, onPlaylists),
        QuickChip("Biblioteca", Icons.Filled.History, com.moonlight.android.ui.theme.MoonlightMidPurple, onHistory)
    ))
}

/**
 * Fileira de chips bicolor (ícone num círculo sólido) — linguagem visual
 * "Discover/My Courses" pedida pelo usuário (ver docs/PRODUCT_REBUILD.md,
 * seção "Pós-Fase-1"). Generalizada a partir do topo da Música para também
 * ser usada em Filmes/Séries (CatalogScreen) sem duplicar a UI dos chips.
 */
@Composable
private fun QuickChipsRow(chips: List<QuickChip>) {
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(chips) { chip ->
            Surface(
                onClick = chip.onClick,
                shape = RoundedCornerShape(20.dp),
                color = chip.color.copy(alpha = 0.16f),
                modifier = Modifier.height(44.dp)
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(22.dp).clip(RoundedCornerShape(50)).background(chip.color),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(chip.icon, null, Modifier.size(14.dp), tint = androidx.compose.ui.graphics.Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(chip.label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun MusicDiscoverCard(
    title: String,
    subtitle: String,
    coverUri: String?,
    badge: String?,
    onClick: () -> Unit
) = DiscoverCard(
    title = title, subtitle = subtitle, coverUri = coverUri, badge = badge,
    coverAspectRatio = 1f, placeholderIcon = Icons.Filled.MusicNote, onClick = onClick
)

/**
 * Card com capa + título/subtítulo + selo no canto — linguagem visual
 * "Discover/My Courses" pedida pelo usuário (ver docs/PRODUCT_REBUILD.md,
 * seção "Pós-Fase-1"). Generalizado a partir do card de música (capa
 * quadrada) para também cobrir pôsteres de Filmes/Séries (2:3), usado em
 * CatalogScreen.
 */
@Composable
private fun DiscoverCard(
    title: String,
    subtitle: String,
    coverUri: String?,
    badge: String?,
    coverAspectRatio: Float,
    placeholderIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .width(150.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Box {
            if (coverUri != null) {
                AsyncImage(
                    model = coverUri,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(coverAspectRatio).clip(RoundedCornerShape(16.dp))
                )
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(coverAspectRatio)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(placeholderIcon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (badge != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = com.moonlight.android.ui.theme.MoonlightRocketRed,
                    modifier = Modifier.padding(8.dp).align(Alignment.TopStart)
                ) {
                    Text(
                        badge,
                        Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color.White
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
