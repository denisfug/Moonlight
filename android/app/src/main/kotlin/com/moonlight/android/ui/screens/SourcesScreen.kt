package com.moonlight.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.moonlight.android.data.SourceType
import com.moonlight.android.data.StreamSource
import com.moonlight.android.ui.viewmodel.SourcesViewModel

// ──────────────────────────────────────────────────────────────
// Fontes de streaming — tela real (antes era um botão sem ação).
// Cada fonte é testada de verdade (requisição de rede real) antes de
// ser considerada "conectada".
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesScreen(navController: NavController) {
    val vm: SourcesViewModel = viewModel()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    var showAddSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(ui.lastMessage) {
        ui.lastMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Fontes de streaming") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, "Voltar")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddSheet = true }) {
                Icon(Icons.Filled.Add, "Adicionar fonte")
            }
        }
    ) { padding ->
        if (sources.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Filled.Extension, null, Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("Nenhuma fonte configurada")
                Text(
                    "Toque em + para adicionar Subsonic/Navidrome, Internet Archive, Audius ou YouTube",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(contentPadding = padding) {
                items(sources, key = { it.id }) { source ->
                    SourceRow(
                        source = source,
                        busy = ui.busyIds.contains(source.id),
                        onRetest = { vm.retest(source) },
                        onRemove = { vm.remove(source) }
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    if (showAddSheet) {
        AddSourceSheet(
            onDismiss = { showAddSheet = false },
            onAddSubsonic = { label, url, user, pass ->
                vm.addSubsonic(label, url, user, pass)
                showAddSheet = false
            },
            onAddSimple = { type, label ->
                vm.addSimple(type, label)
                showAddSheet = false
            },
            onAddYouTube = { label, key ->
                vm.addYouTube(label, key)
                showAddSheet = false
            }
        )
    }
}

@Composable
private fun SourceRow(
    source: StreamSource,
    busy: Boolean,
    onRetest: () -> Unit,
    onRemove: () -> Unit
) {
    ListItem(
        headlineContent = { Text(source.label.ifBlank { labelFor(source.type) }) },
        supportingContent = {
            Text(
                when {
                    busy -> "Testando conexão..."
                    source.lastTestOk == true -> "✓ ${source.lastTestMessage}"
                    source.lastTestOk == false -> "✗ ${source.lastTestMessage}"
                    else -> "Ainda não testado"
                }
            )
        },
        leadingContent = { Icon(iconFor(source.type), null) },
        trailingContent = {
            Row {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = onRetest) { Icon(Icons.Filled.Refresh, "Testar novamente") }
                    IconButton(onClick = onRemove) { Icon(Icons.Filled.Delete, "Remover") }
                }
            }
        }
    )
}

private fun labelFor(type: SourceType) = when (type) {
    SourceType.SUBSONIC -> "Subsonic/Navidrome"
    SourceType.INTERNET_ARCHIVE -> "Internet Archive"
    SourceType.AUDIUS -> "Audius"
    SourceType.YOUTUBE -> "YouTube (metadados)"
}

private fun iconFor(type: SourceType) = when (type) {
    SourceType.SUBSONIC -> Icons.Filled.Dns
    SourceType.INTERNET_ARCHIVE -> Icons.Filled.Archive
    SourceType.AUDIUS -> Icons.Filled.GraphicEq
    SourceType.YOUTUBE -> Icons.Filled.SmartDisplay
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSourceSheet(
    onDismiss: () -> Unit,
    onAddSubsonic: (label: String, url: String, user: String, pass: String) -> Unit,
    onAddSimple: (SourceType, label: String) -> Unit,
    onAddYouTube: (label: String, apiKey: String) -> Unit
) {
    var selected by remember { mutableStateOf<SourceType?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(16.dp).padding(bottom = 32.dp)) {
            if (selected == null) {
                Text("Adicionar fonte", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SourceType.entries.forEach { type ->
                    ListItem(
                        headlineContent = { Text(labelFor(type)) },
                        leadingContent = { Icon(iconFor(type), null) },
                        modifier = Modifier.clickableRow { selected = type }
                    )
                }
            } else {
                when (selected) {
                    SourceType.SUBSONIC -> SubsonicForm(onAdd = onAddSubsonic, onBack = { selected = null })
                    SourceType.YOUTUBE -> YouTubeForm(onAdd = onAddYouTube, onBack = { selected = null })
                    SourceType.INTERNET_ARCHIVE, SourceType.AUDIUS -> {
                        Text("Adicionar ${labelFor(selected!!)}?", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Esta fonte usa API pública, sem necessidade de login ou chave.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { onAddSimple(selected!!, labelFor(selected!!)) }) {
                            Text("Adicionar e testar")
                        }
                    }
                    null -> {}
                }
            }
        }
    }
}

@Composable
private fun SubsonicForm(
    onAdd: (label: String, url: String, user: String, pass: String) -> Unit,
    onBack: () -> Unit
) {
    var url by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }

    Text("Servidor Subsonic/Navidrome", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(url, { url = it }, label = { Text("URL (https://meuservidor.com)") }, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(user, { user = it }, label = { Text("Usuário") }, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(pass, { pass = it }, label = { Text("Senha") }, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(16.dp))
    Row {
        TextButton(onClick = onBack) { Text("Voltar") }
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = { onAdd(url, url, user, pass) },
            enabled = url.isNotBlank() && user.isNotBlank()
        ) { Text("Adicionar e testar") }
    }
}

@Composable
private fun YouTubeForm(
    onAdd: (label: String, apiKey: String) -> Unit,
    onBack: () -> Unit
) {
    var apiKey by remember { mutableStateOf("") }

    Text("YouTube — chave de API", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Text(
        "Busca metadados (título, capa, duração) via YouTube Data API v3 oficial. " +
            "Não reproduz áudio do YouTube — apenas identifica músicas para cruzar com outras fontes.",
        style = MaterialTheme.typography.bodySmall
    )
    Spacer(Modifier.height(8.dp))
    Text(
        "Obtenha uma chave gratuita em console.cloud.google.com (ative \"YouTube Data API v3\")",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(apiKey, { apiKey = it }, label = { Text("Chave de API") }, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(16.dp))
    Row {
        TextButton(onClick = onBack) { Text("Voltar") }
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = { onAdd("YouTube", apiKey) },
            enabled = apiKey.isNotBlank()
        ) { Text("Adicionar e testar") }
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit): Modifier =
    this.clickable(onClick = onClick)
