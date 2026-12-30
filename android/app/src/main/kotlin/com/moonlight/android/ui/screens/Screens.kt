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
import com.moonlight.android.ui.theme.LocalRetro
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
    // Um cartão por título: vários episódios começados da mesma série contam como um.
    val typedFavorites = remember(favorites) { favorites.filter { it.type == type }.distinctBy { it.id } }
    val typedContinuing = remember(continuing) { continuing.filter { it.type == type }.distinctBy { it.id } }

    // Busca local por título — mesmo tratamento da Música (ver MusicScreen).
    var searchQuery by remember { mutableStateOf("") }
    // Prateleira que o addon devolveu vazia sai da lista; as que ainda não carregaram guardam o lugar.
    val shelves by remember(state.shelves) { derivedStateOf { state.shelves.filter { it.items?.isEmpty() != true } } }
    val searching = searchQuery.trim().length >= 2
    LaunchedEffect(searchQuery) { vm.search(searchQuery) }
    val filteredContinuing = remember(typedContinuing, searchQuery) {
        if (searchQuery.isBlank()) typedContinuing else typedContinuing.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }
    val filteredFavorites = remember(typedFavorites, searchQuery) {
        if (searchQuery.isBlank()) typedFavorites else typedFavorites.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }

    fun navigateToLibraryItem(item: com.moonlight.android.data.LibraryItem) {
        navController.navigate("detail/0/$type/${navArg(item.id)}/${navArg(item.name)}/${navArg(item.poster)}")
    }

    val movies = type == "movie"
    val nothing = state.shelves.isEmpty() && typedFavorites.isEmpty() && typedContinuing.isEmpty()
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
                            Text("Escolha na loja, de graça, e os pôsteres aparecem aqui.",
                                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(16.dp))
                            RetroButton("Abrir a loja", { navController.navigate("store") }, icon = Icons.Filled.Storefront)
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
                        add(QuickChip("Loja", Icons.Filled.Storefront, Periwinkle) { navController.navigate("store") })
                        add(QuickChip("TV ao vivo", Icons.Filled.LiveTv, Yellow) { navController.navigate("tv") })
                        add(QuickChip("Baixados", Icons.Filled.Download, Pink) { navController.navigate("downloads") })
                        add(QuickChip("Atualizar", Icons.Filled.Refresh, Yellow) { vm.reload(fresh = true) })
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
                if (searchQuery.isBlank()) state.picks.forEach { pick ->
                    item(key = "dica/${pick.title}") {
                        DiscoverShelf(pick.title, pick.items.map { m -> DiscoverShelfItem(m.id, m.name, m.poster, m.imdbRating.takeIf { it.isNotBlank() }?.let { "★ $it" }, m.genres.take(2).joinToString(", ")) }) { id ->
                            pick.items.firstOrNull { it.id == id }?.let { navController.navigate("detail/0/$type/${navArg(it.id)}/${navArg(it.name)}/${navArg(it.poster)}") }
                        }
                    }
                }
                if (filteredFavorites.isNotEmpty()) item {
                    DiscoverShelf(
                        title = "Favoritos",
                        items = filteredFavorites.map { DiscoverShelfItem(it.id, it.name, it.poster, "Favorito") },
                        onClick = { id -> filteredFavorites.firstOrNull { it.id == id }?.let { navigateToLibraryItem(it) } }
                    )
                }
                if (searching && state.searching) item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                if (!state.loading && !nothing && !searching && shelves.isEmpty()) item {
                    Text("Suas fontes não responderam. Toque em Atualizar para tentar de novo.",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
                }
                if (searching && !state.searching && state.found?.isEmpty() == true && filteredContinuing.isEmpty() && filteredFavorites.isEmpty()) item {
                    Text("Nada encontrado para \"$searchQuery\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp))
                }
                items(if (searching) state.found.orEmpty() else shelves, key = { it.key }, contentType = { "row" }) { shelf ->
                    ShelfRow(shelf, vm::want) { meta ->
                        navController.navigate("detail/${shelf.source.id}/$type/${navArg(meta.id)}/${navArg(meta.name)}/${navArg(meta.poster)}")
                    }
                }
            }
    }
}

@Composable
private fun ShelfRow(shelf: CatalogShelf, want: (CatalogShelf) -> Unit, onOpen: (com.moonlight.android.data.addon.Stremio.MetaPreview) -> Unit) {
    LaunchedEffect(shelf) { want(shelf) }
    val items = shelf.items
    Column(Modifier.padding(vertical = 8.dp)) {
        SectionTitle(shelf.catalog.name, Modifier.padding(horizontal = 16.dp))
        // Altura fixa: carregando ou pronta, a prateleira ocupa o mesmo espaço.
        Box(Modifier.fillMaxWidth().height(POSTER_ROW)) {
            if (items == null) Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(3) { Box(Modifier.width(132.dp).fillMaxHeight().padding(end = 4.dp, bottom = 4.dp).background(LocalRetro.current.ink.copy(alpha = 0.08f), CardShape)) }
            } else androidx.compose.foundation.lazy.LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { it.id }, contentType = { "poster" }) { meta ->
                    DiscoverCard(meta.name, shelf.source.name, meta.poster, null, aspect = 2f / 3f, width = 132.dp, onClick = { onOpen(meta) })
                }
            }
        }
    }
}

private val POSTER_ROW = 262.dp

/** Item mínimo exibido num DiscoverShelf (Continuar assistindo/Favoritos em Filmes/Séries). */
private data class DiscoverShelfItem(val id: String, val name: String, val poster: String, val badge: String?, val note: String? = null)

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
                    subtitle = item.note ?: title,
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
                items(list, key = { it.rowId }) { item ->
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


/** Texto como argumento de rota. Vazio quebraria a rota, por isso vira "-". */
internal fun navArg(s: String): String = java.net.URLEncoder.encode(s.ifBlank { "-" }, "UTF-8")
