package com.moonlight.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.moonlight.android.ui.viewmodel.AccountViewModel
import com.moonlight.android.ui.viewmodel.GoogleLinkState
import com.moonlight.android.ui.viewmodel.PlaylistsState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ──────────────────────────────────────────────────────────────
// Minha Conta — reflete SOMENTE estado real deste dispositivo.
// Não existe indicador de "sincronizando" porque não há sincronização
// entre aparelhos ainda (depende da decisão de backend).
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(navController: NavController) {
    val vm: AccountViewModel = viewModel()
    val account by vm.account.collectAsStateWithLifecycle()
    val linkState by vm.linkState.collectAsStateWithLifecycle()
    val playlistsState by vm.playlistsState.collectAsStateWithLifecycle()

    val signInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        vm.handleSignInResult(result.data)
    }

    // Auditoria YouTube Music (achado real): não existia NENHUM launcher para o
    // Intent de UserRecoverableAuthException — a tela de consentimento do escopo
    // YouTube nunca era mostrada ao usuário. O resultado em si não importa aqui
    // (sucesso ou recusa), só precisamos tentar de novo depois que a tela fechar.
    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        vm.retryAfterConsent()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Minha Conta") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, "Voltar")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(contentPadding = padding, modifier = Modifier.padding(horizontal = 16.dp)) {
            item {
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(56.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Person, null)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            account?.displayName?.ifBlank { "Dispositivo Moonlight" } ?: "Dispositivo Moonlight",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            account?.deviceName ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }

            // Card de conexão Google em destaque — antes era uma linha de lista
            // igual às outras, fácil de passar batido ("não tem onde conectar").
            // Mesma linguagem visual "Discover" (ícone num círculo colorido,
            // card com fundo próprio) já usada na Música/Filmes/Séries.
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(44.dp).clip(CircleShape)
                                    .background(com.moonlight.android.ui.theme.MoonlightRocketRed),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.AccountCircle, null, tint = androidx.compose.ui.graphics.Color.White)
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Conta Google", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    when (val state = linkState) {
                                        is GoogleLinkState.Connected -> state.email
                                        is GoogleLinkState.Connecting -> "Conectando..."
                                        is GoogleLinkState.Error -> state.message
                                        GoogleLinkState.Disconnected -> "Não conectada"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        when (linkState) {
                            is GoogleLinkState.Connected -> OutlinedButton(
                                onClick = { vm.disconnectGoogle() },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Desconectar") }
                            is GoogleLinkState.Connecting -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp))
                            }
                            else -> Button(
                                onClick = { signInLauncher.launch(vm.signInIntent()) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Login, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Conectar com o Google")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // Capacidade separada da conta Google (brief "auditoria YouTube Music"):
            // só aparece quando há uma conta Google conectada, e nunca diz "YouTube
            // Music conectado" — é só leitura de playlists públicas/próprias via
            // YouTube Data API v3, nunca a biblioteca do YouTube Music em si (que
            // não tem API pública).
            if (linkState is GoogleLinkState.Connected) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text("Playlists do YouTube (YouTube Data API v3)", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                }
                when (val ps = playlistsState) {
                    PlaylistsState.Idle, PlaylistsState.Loading -> item {
                        ListItem(
                            headlineContent = { Text("Carregando playlists...") },
                            leadingContent = { CircularProgressIndicator(Modifier.size(20.dp)) }
                        )
                    }
                    is PlaylistsState.NeedsConsent -> item {
                        ListItem(
                            headlineContent = { Text("Playlists indisponíveis") },
                            supportingContent = {
                                Text("Falta autorizar o acesso de leitura às suas playlists do YouTube.")
                            },
                            leadingContent = { Icon(Icons.Filled.Lock, null) },
                            trailingContent = {
                                Button(onClick = { consentLauncher.launch(ps.intent) }) {
                                    Text("Conceder acesso")
                                }
                            }
                        )
                    }
                    is PlaylistsState.Error -> item {
                        ListItem(
                            headlineContent = { Text("Não foi possível carregar as playlists") },
                            supportingContent = { Text(ps.message) },
                            leadingContent = { Icon(Icons.Filled.ErrorOutline, null) },
                            trailingContent = {
                                OutlinedButton(onClick = { vm.retryAfterConsent() }) { Text("Tentar de novo") }
                            }
                        )
                    }
                    is PlaylistsState.Loaded -> {
                        if (ps.playlists.isEmpty()) {
                            item {
                                ListItem(
                                    headlineContent = { Text("Nenhuma playlist encontrada") },
                                    supportingContent = { Text("Sua conta do YouTube não tem playlists próprias.") },
                                    leadingContent = { Icon(Icons.Filled.PlaylistPlay, null) }
                                )
                            }
                        } else {
                            items(ps.playlists, key = { it.id }) { pl ->
                                ListItem(
                                    headlineContent = { Text(pl.title) },
                                    supportingContent = { Text("${pl.itemCount} itens — somente metadados, sem reprodução") },
                                    leadingContent = { Icon(Icons.Filled.PlaylistPlay, null) }
                                )
                            }
                            item {
                                val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
                                Text(
                                    "Última sincronização: ${fmt.format(Date(ps.lastSyncAtMillis))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }
                item {
                    ListItem(
                        headlineContent = { Text("Reprodução externa") },
                        supportingContent = {
                            Text(
                                "O Moonlight não reproduz áudio do YouTube/YouTube Music " +
                                    "diretamente — não existe API oficial pública para isso. " +
                                    "Apenas metadados (títulos, capas, contagem de itens) são lidos."
                            )
                        },
                        leadingContent = { Icon(Icons.Filled.Info, null) }
                    )
                }
                item { HorizontalDivider() }
            }

            item {
                ListItem(
                    headlineContent = { Text("Fontes de streaming") },
                    supportingContent = { Text("Gerenciar servidores e integrações conectadas") },
                    leadingContent = { Icon(Icons.Filled.Extension, null) },
                    modifier = Modifier.clickableNav { navController.navigate("sources") }
                )
                HorizontalDivider()
            }

            item {
                ListItem(
                    headlineContent = { Text("Sincronização entre dispositivos") },
                    supportingContent = {
                        Text(
                            "Ainda não disponível nesta versão — biblioteca e favoritos ficam " +
                                "somente neste aparelho. Exportação/importação manual disponível " +
                                "em Configurações."
                        )
                    },
                    leadingContent = { Icon(Icons.Filled.SyncDisabled, null) }
                )
            }
        }
    }
}

private fun Modifier.clickableNav(onClick: () -> Unit): Modifier =
    this.clickable(onClick = onClick)
