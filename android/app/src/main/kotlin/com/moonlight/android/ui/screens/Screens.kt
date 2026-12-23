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
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.*
import kotlinx.coroutines.launch

// ──────────────────────────────────────────────────────────────
// Catalog screen (movies / series) — Stremio sources placeholder
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(navController: NavController, type: String) {
    val title = if (type == "movie") "Filmes" else "Séries"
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

    val movies = type == "movie"
    val nothing = state.rows.isEmpty() && typedFavorites.isEmpty() && typedContinuing.isEmpty()
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
            LazyColumn(contentPadding = PaddingValues(top = 12.dp, bottom = LocalChromeHeight.current)) {
                item {
                    SpaceHeader(title, if (movies) "O que vamos ver hoje?" else "Continue de onde parou", Modifier.padding(horizontal = 16.dp))
                }
                if (state.loading) item {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                if (!state.loading && nothing) item {
                    RetroCard(Modifier.fillMaxWidth().padding(16.dp)) {
                        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            PlanetArt(title, Modifier.size(110.dp).clip(RoundedCornerShape(24.dp)))
                            Spacer(Modifier.height(16.dp))
                            Text("Falta uma fonte de catálogo", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(6.dp))
                            Text("Cole o link manifest.json de um addon e os pôsteres aparecem aqui.",
                                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(16.dp))
                            RetroButton("Adicionar fonte", { navController.navigate("addons") }, icon = Icons.Filled.Add)
                        }
                    }
                }
                if (!state.loading && !nothing) item {
                    RetroSearch(searchQuery, { searchQuery = it }, "Buscar em $title", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                if (!nothing && searchQuery.isBlank()) item {
                    val chips = buildList {
                        typedContinuing.firstOrNull()?.let { add(QuickChip("Continuar", Icons.Filled.PlayArrow, Yellow) { navigateToLibraryItem(it) }) }
                        typedFavorites.firstOrNull()?.let { add(QuickChip("Favorito", Icons.Filled.Favorite, Pink) { navigateToLibraryItem(it) }) }
                        add(QuickChip("Fontes", Icons.Filled.Extension, Periwinkle) { navController.navigate("addons") })
                        add(QuickChip("Atualizar", Icons.Filled.Refresh, Yellow) { vm.reload() })
                    }
                    QuickChipsGrid(chips, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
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
                if (searchQuery.isNotBlank() && filteredRows.isEmpty()) item {
                    Text("Nada encontrado para \"$searchQuery\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp))
                }
                items(filteredRows, key = { it.sourceId.toString() + it.catalog.id }) { row ->
                    Column(Modifier.padding(vertical = 8.dp)) {
                        SectionTitle(row.catalog.name, Modifier.padding(horizontal = 16.dp))
                        androidx.compose.foundation.lazy.LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(row.items, key = { it.id }) { meta ->
                                DiscoverCard(
                                    title = meta.name,
                                    subtitle = row.sourceName,
                                    coverUri = meta.poster,
                                    badge = null,
                                    aspect = 2f / 3f, width = 132.dp,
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
        SectionTitle(title, Modifier.padding(horizontal = 16.dp))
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
                    aspect = 2f / 3f, width = 132.dp,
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
                TopAppBar(title = { Text("Biblioteca") }, navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) { Icon(Icons.Filled.ArrowBack, "Voltar") }
                })
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Favoritos") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Continuar") })
                    Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Histórico") })
                }
            }
        },
        bottomBar = { ChromeSpacer() }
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

