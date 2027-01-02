package com.moonlight.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.moonlight.android.data.addon.AddResult
import com.moonlight.android.data.addon.Stremio
import com.moonlight.android.ui.components.tvField
import com.moonlight.android.ui.components.RetroButton
import com.moonlight.android.ui.viewmodel.AddonInbox
import com.moonlight.android.ui.viewmodel.AddonViewModel

/** Fontes de filmes e séries (addons Stremio). Aceita vários links de uma vez e os que chegam do botão Install dos sites. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddonsScreen(navController: NavController) {
    val vm: AddonViewModel = viewModel()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val inbox by AddonInbox.link.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(inbox) { inbox?.let { vm.paste(it); AddonInbox.link.value = null } }
    val count = remember(vm.draft) { Stremio.linksIn(vm.draft).size }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Fontes de catálogo") }, navigationIcon = {
            if (!com.moonlight.android.ui.components.LocalTv.current) IconButton(onClick = { navController.popBackStack() }) { Icon(Icons.Filled.ArrowBack, "Voltar") }
        })
    }) { padding ->
        LazyColumn(Modifier.padding(padding).imePadding(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Cole quantos links quiser, um por linha. Vale o link do addon ou a página dele. No site, o botão Install também abre o Moonlight.",
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        vm.draft, { vm.draft = it }, Modifier.fillMaxWidth().tvField(), enabled = !ui.adding,
                        label = { Text("Links dos addons") }, minLines = 3, maxLines = 8
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        RetroButton("Colar", { clipboard.getText()?.text?.let(vm::paste) }, icon = Icons.Filled.ContentPaste)
                        RetroButton(
                            when { ui.adding -> "Adicionando..."; count > 1 -> "Adicionar $count"; else -> "Adicionar" },
                            { if (vm.draft.isNotBlank()) vm.addAll() }, icon = Icons.Filled.Add)
                    }
                    if (ui.adding) LinearProgressIndicator(Modifier.fillMaxWidth())
                    val ok = ui.results.count { it.ok }
                    if (ok > 0) Text(if (ok == 1) "${ui.results.first { it.ok }.name} adicionado." else "$ok addons adicionados.", style = MaterialTheme.typography.titleMedium)
                    ui.results.filter { !it.ok }.forEach { Failure(it) }
                }
            }
            if (sources.none { it.manifestUrl == Stremio.CINEMETA }) item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Para começar", style = MaterialTheme.typography.titleMedium)
                    Text("Cinemeta é o catálogo oficial do Stremio: capas, sinopses e episódios. Ele não traz os vídeos.", style = MaterialTheme.typography.bodySmall)
                    RetroButton("Usar Cinemeta", { vm.addAll(Stremio.CINEMETA) }, icon = Icons.Filled.Add)
                }
            }
            if (sources.isNotEmpty()) item {
                Text("Suas fontes (${sources.size})", Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp), style = MaterialTheme.typography.titleLarge)
            }
            items(sources, key = { it.id }) { source ->
                val m = remember(source.manifestJson) { vm.describe(source) }
                ListItem(
                    headlineContent = { Text(source.name.ifBlank { source.manifestUrl }) },
                    supportingContent = { Text((m?.summary ?: source.manifestUrl) + if (m?.p2p == true) ". Usa torrent, que não toca aqui" else "", maxLines = 2) },
                    leadingContent = { Icon(Icons.Filled.Extension, null) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(source.enabled, { vm.setEnabled(source, it) })
                            IconButton(onClick = { vm.remove(source) }) { Icon(Icons.Filled.Delete, "Remover ${source.name}") }
                        }
                    }
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun Failure(r: AddResult) {
    val context = LocalContext.current
    Column {
        Text(r.link, style = MaterialTheme.typography.labelMedium, maxLines = 2)
        Text("Não entrou: ${r.error}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        r.setupUrl?.let { u ->
            TextButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }) { Text("Abrir configuração") }
        }
    }
}
