package com.moonlight.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.moonlight.android.data.AudioFx
import com.moonlight.android.data.EqPreset
import com.moonlight.android.data.ThemeMode
import com.moonlight.android.data.online.SpotifyRepository
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.AccountViewModel
import com.moonlight.android.ui.viewmodel.GoogleLinkState
import com.moonlight.android.ui.viewmodel.PlaylistViewModel
import com.moonlight.android.ui.viewmodel.PlaylistsState
import kotlin.math.roundToInt

private const val GOOGLE_PACKAGE = "com.moonlight.android.debug"
private const val GOOGLE_SHA1 = "E6:10:A1:17:F4:AD:9F:54:33:F0:E7:DF:D9:3A:C4:25:50:00:B6:8E"

/** Aba Conta: conexões, som e aparência num lugar só. */
@Composable
fun AccountHubScreen(navController: NavController) {
    val prefs = prefsViewModel()
    val theme by prefs.theme.collectAsStateWithLifecycle()
    val mix by prefs.autoMix.collectAsStateWithLifecycle()
    val glass by prefs.glass.collectAsStateWithLifecycle()
    val intro by prefs.intro.collectAsStateWithLifecycle()
    val look by prefs.look.collectAsStateWithLifecycle()
    val fx by AudioFx.state.collectAsStateWithLifecycle()
    val google by appViewModel<AccountViewModel>().linkState.collectAsStateWithLifecycle()
    val spotify by onlineViewModel().spotifyAccount.collectAsStateWithLifecycle()
    val playlistsVm: PlaylistViewModel = viewModel()
    val imported by playlistsVm.lastMessage.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = LocalChromeHeight.current),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SpaceHeader("Conta", "Conexões, som e aparência")
        SectionTitle("Conexões")
        HubRow("YouTube Music", (google as? GoogleLinkState.Connected)?.email ?: "Funciona sem login", Icons.Filled.PlayCircle, Pink) { navController.navigate("youtube") }
        HubRow("Spotify", if (spotify.connected) spotify.userName else "Trazer playlists", Icons.Filled.LibraryMusic, Periwinkle) { navController.navigate("spotify") }
        HubRow("Last.fm e ListenBrainz", "Registrar o que você ouve", Icons.Filled.Headset, Yellow) { navController.navigate("scrobble") }
        HubRow("Outras fontes de música", "Navidrome, Audius, Internet Archive", Icons.Filled.Dns, Periwinkle) { navController.navigate("sources") }
        HubRow("Fontes de filmes e séries", "Addons de catálogo", Icons.Filled.Extension, Pink) { navController.navigate("addons") }
        SectionTitle("Som")
        HubRow(
            "Equalizador e transição",
            (if (fx.enabled) "EQ ${fx.preset?.label ?: "personalizado"}" else "EQ desligado") + if (mix) " · transição automática" else " · sem transição",
            Icons.Filled.GraphicEq, Yellow
        ) { navController.navigate("sound") }
        SectionTitle("Aparência")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m ->
                Choice(m.label, theme == m, Modifier.weight(1f)) { prefs.setTheme(m) }
            }
        }
        HubRow("Estilo do player", look.style.label, Icons.Filled.Palette, Pink) { navController.navigate("playerstyle") }
        SwitchRow("Barra de vidro", "Desliga sozinha se pesar no seu celular", Icons.Filled.BlurOn, Periwinkle, glass) { prefs.setGlass(it) }
        SwitchRow("Abertura animada", "Toque nela para pular", Icons.Filled.RocketLaunch, Yellow, intro != false) { prefs.setIntro(it) }
        SectionTitle("Aplicativo")
        UpdateRow()
        SectionTitle("Seus dados")
        HubRow("Biblioteca do Mochy", imported ?: "Trazer suas playlists e curtidas", Icons.Filled.Download, Pink) { playlistsVm.importFromMochy() }
        HubRow("Biblioteca de filmes", "Favoritos e histórico", Icons.Filled.VideoLibrary, Periwinkle) { navController.navigate("library") }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, icon: ImageVector, color: Color, on: Boolean, onChange: (Boolean) -> Unit) {
    RetroCard(Modifier.fillMaxWidth(), lift = 3.dp, onClick = { onChange(!on) }) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconDot(icon, color, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalRetro.current.inkSoft)
            }
            Switch(on, onChange)
        }
    }
}

@Composable
private fun HubRow(title: String, subtitle: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    RetroCard(Modifier.fillMaxWidth(), lift = 3.dp, onClick = onClick) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconDot(icon, color, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalRetro.current.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Filled.ChevronRight, null)
        }
    }
}

@Composable
fun Choice(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val r = LocalRetro.current
    RetroCard(modifier, PillShape, if (on) Yellow else r.card, 3.dp, onClick = onClick) {
        Text(
            label, Modifier.align(Alignment.Center).padding(horizontal = 14.dp, vertical = 13.dp),
            style = MaterialTheme.typography.labelLarge, color = if (on) OnColor else r.ink, maxLines = 1
        )
    }
}

@Composable
private fun Page(title: String, navController: NavController, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BackHeader(title, { navController.popBackStack() })
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Panel(title: String, text: String? = null, content: @Composable ColumnScope.() -> Unit) {
    RetroCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft)
            content()
        }
    }
}

@Composable
private fun LinkImporter(hint: String) {
    val vm = onlineViewModel()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var link by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), placeholder = { Text(hint) }, singleLine = true)
    RetroButton("Importar playlist", { vm.importLink(link) }, Modifier.fillMaxWidth(), Icons.Filled.Download, enabled = !busy && vm.isPlaylistLink(link))
}

@Composable
private fun Steps(vararg steps: String) {
    steps.forEachIndexed { i, s ->
        Row {
            Text("${i + 1}.", Modifier.width(24.dp), style = MaterialTheme.typography.titleSmall)
            Text(s, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun CopyLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = LocalRetro.current.inkSoft)
        SelectionContainer { Text(value, style = MaterialTheme.typography.titleSmall) }
    }
}

@Composable
fun YouTubeScreen(navController: NavController) {
    val vm: AccountViewModel = appViewModel()
    val link by vm.linkState.collectAsStateWithLifecycle()
    val playlists by vm.playlistsState.collectAsStateWithLifecycle()
    val note by vm.importMessage.collectAsStateWithLifecycle()
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.handleSignInResult(it.data) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.retryAfterConsent() }

    Page("YouTube Music", navController) {
        MessageCard()
        note?.let { Badge(it, color = Yellow) }
        Panel("Buscar e tocar", "Não precisa de conta. É só procurar na aba Buscar.") {
            RetroButton("Ir para a busca", { navController.navigate("search") }, Modifier.fillMaxWidth(), Icons.Filled.Search)
        }
        Panel("Playlist por link", "Vale para playlists públicas ou não listadas.") { LinkImporter("music.youtube.com/playlist?list=...") }
        Panel("Conta Google", "Só é necessária para trazer playlists privadas.") {
            when (val l = link) {
                is GoogleLinkState.Connected -> {
                    Text(l.email, style = MaterialTheme.typography.titleMedium)
                    RetroButton("Desconectar", { vm.disconnectGoogle() }, Modifier.fillMaxWidth(), Icons.Filled.Logout, Pink)
                }
                GoogleLinkState.Connecting -> CircularProgressIndicator()
                else -> {
                    if (l is GoogleLinkState.Error) Text(l.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    RetroButton("Entrar com Google", { signIn.launch(vm.signInIntent()) }, Modifier.fillMaxWidth(), Icons.Filled.Login)
                    HorizontalDivider()
                    Text("Antes do primeiro login", style = MaterialTheme.typography.titleSmall)
                    Steps(
                        "Em console.cloud.google.com, crie um projeto e ative a YouTube Data API v3.",
                        "Na tela de consentimento, adicione seu e-mail como usuário de teste.",
                        "Crie um ID do cliente OAuth do tipo Android com os dados abaixo."
                    )
                    CopyLine("Nome do pacote", GOOGLE_PACKAGE)
                    CopyLine("SHA-1", GOOGLE_SHA1)
                }
            }
        }
        if (link is GoogleLinkState.Connected) Panel("Suas playlists") {
            when (val p = playlists) {
                PlaylistsState.Idle, PlaylistsState.Loading -> CircularProgressIndicator()
                is PlaylistsState.NeedsConsent -> {
                    Text("Falta liberar a leitura das suas playlists.", style = MaterialTheme.typography.bodyMedium)
                    RetroButton("Liberar", { consent.launch(p.intent) }, Modifier.fillMaxWidth())
                }
                is PlaylistsState.Error -> {
                    Text(p.message, style = MaterialTheme.typography.bodyMedium)
                    RetroButton("Tentar de novo", { vm.retryAfterConsent() }, Modifier.fillMaxWidth(), Icons.Filled.Refresh)
                }
                is PlaylistsState.Loaded -> {
                    if (p.playlists.isEmpty()) Text("Esta conta não tem playlists próprias.", style = MaterialTheme.typography.bodyMedium)
                    p.playlists.forEach { pl ->
                        TrackRow(pl.title, "${pl.itemCount} músicas", pl.thumbnailUrl, false, onClick = { vm.importPlaylist(pl) }) {
                            Icon(Icons.Filled.Download, "Importar", Modifier.padding(12.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SpotifyScreen(navController: NavController) {
    val vm = onlineViewModel()
    val acc by vm.spotifyAccount.collectAsStateWithLifecycle()
    val lists by vm.spotifyPlaylists.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var clientId by rememberSaveable(acc.clientId) { mutableStateOf(acc.clientId) }
    LaunchedEffect(acc.connected) { if (acc.connected && lists.isEmpty()) vm.loadSpotify() }

    Page("Spotify", navController) {
        MessageCard()
        Panel("Playlist por link", "Sem login. Cole o link de uma playlist ou álbum público e toque em importar.") { LinkImporter("open.spotify.com/playlist/...") }
        if (acc.connected) {
            Panel("Conectado", acc.userName) {
                RetroButton("Desconectar", { vm.disconnectSpotify() }, Modifier.fillMaxWidth(), Icons.Filled.Logout, Pink)
            }
            Panel("Suas playlists", "Toque para trazer para o app.") {
                if (busy && lists.isEmpty()) CircularProgressIndicator()
                lists.forEach { pl ->
                    TrackRow(pl.name, "${pl.count} músicas", pl.coverUrl, false, onClick = { if (!busy) vm.importSpotify(pl) }) {
                        Icon(Icons.Filled.Download, "Importar", Modifier.padding(12.dp))
                    }
                }
            }
        } else Panel("Entrar na conta", "Traz as curtidas e as playlists privadas. O Spotify exige Premium e um Client ID seu.") {
            Steps(
                "Em developer.spotify.com/dashboard, toque em Create app e marque Web API.",
                "Em Redirect URIs, cole o endereço abaixo.",
                "Copie o Client ID e cole aqui."
            )
            CopyLine("Redirect URI", SpotifyRepository.REDIRECT)
            OutlinedTextField(clientId, { clientId = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Client ID") }, singleLine = true)
            RetroButton("Entrar com Spotify", {
                vm.spotifyLogin(clientId) { ctx.startActivity(it) }
            }, Modifier.fillMaxWidth(), Icons.Filled.Login, enabled = clientId.length >= 20 && !busy)
            TextButton(onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://developer.spotify.com/dashboard"))) }
            }) { Text("Abrir o painel do Spotify") }
        }
        Text("O Spotify não libera o áudio para outros apps. As músicas importadas tocam pela versão equivalente do YouTube Music.",
            style = MaterialTheme.typography.bodySmall, color = LocalRetro.current.inkSoft)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundScreen(navController: NavController) {
    playbackViewModel()   // garante o serviço de áudio ligado, que é o dono do equalizador
    val prefs = prefsViewModel()
    val mix by prefs.autoMix.collectAsStateWithLifecycle()
    val fx by AudioFx.state.collectAsStateWithLifecycle()
    val r = LocalRetro.current
    val colors = SliderDefaults.colors(thumbColor = r.ink, activeTrackColor = r.ink, inactiveTrackColor = r.ink.copy(alpha = 0.2f))

    Page("Som", navController) {
        Panel("Transição automática", "Nos 2 últimos segundos a música abaixa até sumir. Aí a próxima começa e sobe. Silêncios no fim e no começo são pulados.") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (mix) "Ligada" else "Desligada", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(mix, { prefs.setAutoMix(it) })
            }
        }
        Panel("Equalizador") {
            if (!fx.available) Text("O equalizador deste aparelho ainda não respondeu. Toque uma música e volte aqui.", style = MaterialTheme.typography.bodyMedium)
            else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (fx.enabled) "Ligado" else "Desligado", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(fx.enabled, { AudioFx.setEnabled(it) })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EqPreset.entries.forEach { p -> Choice(p.label, fx.enabled && fx.preset == p) { AudioFx.applyPreset(p) } }
                }
                fx.bands.forEach { b ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (b.centerFreqHz >= 1000) "%.1f kHz".format(b.centerFreqHz / 1000f) else "${b.centerFreqHz} Hz", Modifier.width(66.dp), style = MaterialTheme.typography.labelMedium)
                        Slider(b.levelMb.toFloat(), { AudioFx.setBand(b.index, it.roundToInt()) }, Modifier.weight(1f), fx.enabled, fx.minMb.toFloat()..fx.maxMb.toFloat(), colors = colors)
                        Text("%+d dB".format((b.levelMb / 100f).roundToInt()), Modifier.width(48.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Reforço", Modifier.width(66.dp), style = MaterialTheme.typography.labelMedium)
                    Slider(fx.bass.toFloat(), { AudioFx.setBass(it.roundToInt()) }, Modifier.weight(1f), fx.enabled, 0f..1000f, colors = colors)
                    Text("${fx.bass / 10}%", Modifier.width(48.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
