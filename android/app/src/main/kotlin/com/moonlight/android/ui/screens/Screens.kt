package com.moonlight.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController

// ──────────────────────────────────────────────────────────────
// Shared bottom navigation
// ──────────────────────────────────────────────────────────────

private data class NavItem(val label: String, val icon: ImageVector, val route: String)

private val navItems = listOf(
    NavItem("Início",     Icons.Filled.Home,        "home"),
    NavItem("Música",     Icons.Filled.MusicNote,   "music"),
    NavItem("Rádio",      Icons.Filled.Radio,       "radio"),
    NavItem("Filmes",     Icons.Filled.Movie,       "movies"),
    NavItem("Séries",     Icons.Filled.Tv,          "series"),
    NavItem("Biblioteca", Icons.Filled.Bookmarks,   "library"),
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
    Scaffold(
        topBar = { TopAppBar(title = { Text("Moonlight HB") }) },
        bottomBar = { MoonlightBottomBar(navController, "home") }
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                SectionHeader("Continuar assistindo")
                Text("Nenhum item ainda", Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                SectionHeader("Favoritos")
                Text("Nenhum favorito", Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Music screen
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(navController: NavController) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Música") }) },
        bottomBar = { MoonlightBottomBar(navController, "music") }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text("Biblioteca MP3 — em desenvolvimento",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Radio screen
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioScreen(navController: NavController) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Rádio") }) },
        bottomBar = { MoonlightBottomBar(navController, "radio") }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text("Radio Browser — em desenvolvimento",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Catalog screen (movies / series)
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(navController: NavController, type: String) {
    val title = if (type == "movie") "Filmes" else "Séries"
    val route = if (type == "movie") "movies" else "series"
    Scaffold(
        topBar = { TopAppBar(title = { Text(title) }) },
        bottomBar = { MoonlightBottomBar(navController, route) }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text("Fontes Stremio — em desenvolvimento",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Library screen
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(navController: NavController) {
    var tab by remember { mutableIntStateOf(0) }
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
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text("Biblioteca — em desenvolvimento",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    headlineContent = { Text("Sincronizar com TV") },
                    supportingContent = { Text("Exportar/importar biblioteca via controle remoto") },
                    leadingContent = { Icon(Icons.Filled.Sync, null) },
                    modifier = Modifier.clickable { /* TODO: sync screen */ }
                )
                HorizontalDivider()
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Player screen (ExoPlayer via MediaController)
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(navController: NavController, uri: String) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reproduzindo", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, "Voltar")
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text("Player ExoPlayer — em desenvolvimento\n$uri",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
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
