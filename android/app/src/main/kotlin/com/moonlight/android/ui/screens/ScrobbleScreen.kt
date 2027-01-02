package com.moonlight.android.ui.screens

import com.moonlight.android.ui.components.Spinner
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.moonlight.android.ui.viewmodel.ScrobbleViewModel

/**
 * Tela de configuração de scrobble (Last.fm + ListenBrainz) — ver
 * data/LastFmApi.kt, data/ListenBrainzApi.kt, data/ScrobbleSettings.kt e
 * docs/MOCHY_MUSIC_COMPARISON.md.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScrobbleScreen(navController: NavController) {
    val vm: ScrobbleViewModel = viewModel()
    val config by vm.config.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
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
                title = { Text("Scrobble") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, "Voltar")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            contentPadding = padding,
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            item { Spacer(Modifier.height(8.dp)) }

            // ── Last.fm ──────────────────────────────────────────
            item {
                Text("Last.fm", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Requer uma chave de API própria (gratuita, sua conta Last.fm → " +
                        "last.fm/api/account/create). A senha é usada só no login, nunca é salva.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
            }

            if (config.lastfmSessionKey != null) {
                item {
                    ListItem(
                        headlineContent = { Text("Conectado como ${config.lastfmUsername}") },
                        leadingContent = { Icon(Icons.Filled.CheckCircle, null) },
                        trailingContent = {
                            Switch(
                                checked = config.lastfmEnabled,
                                onCheckedChange = { vm.setLastFmEnabled(it) }
                            )
                        }
                    )
                    TextButton(onClick = { vm.logoutLastFm() }) { Text("Desconectar Last.fm") }
                    HorizontalDivider(Modifier.padding(vertical = 16.dp))
                }
            } else {
                item {
                    var apiKey by remember { mutableStateOf(config.lastfmApiKey) }
                    var apiSecret by remember { mutableStateOf(config.lastfmApiSecret) }
                    var username by remember { mutableStateOf("") }
                    var password by remember { mutableStateOf("") }

                    OutlinedTextField(
                        value = apiKey, onValueChange = { apiKey = it },
                        label = { Text("API Key") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = apiSecret, onValueChange = { apiSecret = it },
                        label = { Text("API Secret") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = username, onValueChange = { username = it },
                        label = { Text("Usuário Last.fm") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        label = { Text("Senha") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { vm.loginLastFm(apiKey.trim(), apiSecret.trim(), username.trim(), password) },
                        enabled = !ui.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (ui.busy) Spinner(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text("Conectar ao Last.fm")
                    }
                    HorizontalDivider(Modifier.padding(vertical = 16.dp))
                }
            }

            // ── ListenBrainz ─────────────────────────────────────
            item {
                Text("ListenBrainz", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Use o seu User Token pessoal, em listenbrainz.org/profile/.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
            }

            if (!config.listenBrainzToken.isNullOrBlank()) {
                item {
                    ListItem(
                        headlineContent = { Text("ListenBrainz conectado") },
                        leadingContent = { Icon(Icons.Filled.CheckCircle, null) },
                        trailingContent = {
                            Switch(
                                checked = config.listenBrainzEnabled,
                                onCheckedChange = { vm.setListenBrainzEnabled(it) }
                            )
                        }
                    )
                    TextButton(onClick = { vm.logoutListenBrainz() }) { Text("Desconectar ListenBrainz") }
                }
            } else {
                item {
                    var token by remember { mutableStateOf("") }
                    OutlinedTextField(
                        value = token, onValueChange = { token = it },
                        label = { Text("User Token") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { vm.saveListenBrainzToken(token.trim()) },
                        enabled = !ui.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (ui.busy) Spinner(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text("Conectar ao ListenBrainz")
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
