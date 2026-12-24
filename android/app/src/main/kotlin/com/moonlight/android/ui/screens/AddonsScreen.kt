package com.moonlight.android.ui.screens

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
import androidx.compose.ui.text.style.TextAlign
import com.moonlight.android.data.addon.Stremio
import com.moonlight.android.ui.components.RetroButton
import com.moonlight.android.ui.viewmodel.AddonViewModel

// ──────────────────────────────────────────────────────────────
// Fontes de catálogo (addons Stremio) — tela real.
// Adicionar uma fonte busca e valida o manifest.json de verdade antes
// de aceitar; nenhuma fonte vem pré-configurada.
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddonsScreen(navController: NavController) {
    val vm: AddonViewModel = viewModel()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(ui.error) {
        ui.error?.let {
            snackbarHostState.showSnackbar("Falha ao adicionar: $it")
            vm.consumeError()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Fontes de catálogo") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, "Voltar")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Filled.Add, "Adicionar addon")
            }
        }
    ) { padding ->
        if (sources.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Filled.Extension, null, Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("Nenhum addon de catálogo configurado", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Addons Stremio fornecem catálogos de filmes e séries de fontes que você escolhe. " +
                        "Toque em + e cole a URL do manifest.json do addon.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                RetroButton(if (ui.adding) "Adicionando..." else "Usar Cinemeta", { if (!ui.adding) vm.addByManifestUrl(Stremio.CINEMETA) }, icon = Icons.Filled.Add)
                Spacer(Modifier.height(8.dp))
                Text(
                    "É o catálogo oficial do Stremio: capas, sinopses e episódios. Ele não traz os vídeos.",
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(contentPadding = padding) {
                items(sources, key = { it.id }) { source ->
                    ListItem(
                        headlineContent = { Text(source.name.ifBlank { source.manifestUrl }) },
                        supportingContent = {
                            Text(
                                if (source.lastError.isNotBlank()) "Erro: ${source.lastError}"
                                else source.manifestUrl,
                                maxLines = 1
                            )
                        },
                        leadingContent = { Icon(Icons.Filled.Extension, null) },
                        trailingContent = {
                            Row {
                                Switch(
                                    checked = source.enabled,
                                    onCheckedChange = { vm.setEnabled(source, it) }
                                )
                                IconButton(onClick = { vm.remove(source) }) {
                                    Icon(Icons.Filled.Delete, "Remover")
                                }
                            }
                        }
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    if (showAddDialog) {
        AddAddonDialog(
            adding = ui.adding,
            onDismiss = { showAddDialog = false },
            onConfirm = { url ->
                vm.addByManifestUrl(url)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun AddAddonDialog(
    adding: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adicionar addon Stremio") },
        text = {
            Column {
                Text(
                    "Cole a URL do manifest.json do addon. Ela será buscada e validada antes de ser adicionada.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("https://addon.exemplo.com/manifest.json") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(url) }, enabled = url.isNotBlank() && !adding) {
                if (adding) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("Adicionar")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
