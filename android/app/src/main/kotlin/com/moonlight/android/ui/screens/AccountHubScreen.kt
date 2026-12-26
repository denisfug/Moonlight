package com.moonlight.android.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import com.moonlight.android.data.BarGlass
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Lida do próprio app instalado: é o que o Google confere, e muda se a chave de assinatura mudar. */
@Suppress("DEPRECATION")
private fun signatureSha1(context: android.content.Context): String = runCatching {
    val pm = context.packageManager
    val cert = if (android.os.Build.VERSION.SDK_INT >= 28)
        pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES).signingInfo.apkContentsSigners[0]
    else pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNATURES).signatures[0]
    java.security.MessageDigest.getInstance("SHA-1").digest(cert.toByteArray()).joinToString(":") { "%02X".format(it) }
}.getOrDefault("")

/** Aba Conta: tudo em quatro grupos, cada um num cartão só. */
@Composable
fun AccountHubScreen(navController: NavController) {
    val prefs = prefsViewModel()
    val mix by prefs.autoMix.collectAsStateWithLifecycle()
    val theme by prefs.theme.collectAsStateWithLifecycle()
    val glass by prefs.glass.collectAsStateWithLifecycle()
    val look by prefs.look.collectAsStateWithLifecycle()
    val fx by AudioFx.state.collectAsStateWithLifecycle()
    val google by appViewModel<AccountViewModel>().linkState.collectAsStateWithLifecycle()
    val spotify by onlineViewModel().spotifyAccount.collectAsStateWithLifecycle()
    val playlistsVm: PlaylistViewModel = viewModel()
    val imported by playlistsVm.lastMessage.collectAsStateWithLifecycle()
    fun go(route: String): () -> Unit = { navController.navigate(route) }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = LocalChromeHeight.current),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SpaceHeader("Conta", "Do seu jeito")
        SectionTitle("Aparência")
        Group {
            Line("Tema, barra e abertura", "${theme?.label ?: ""} · barra ${glass.label.lowercase()}", Icons.Filled.Palette, Pink, go("look"))
            Line("Estilo do player", look.style.label, Icons.Filled.Album, Periwinkle, go("playerstyle"))
        }
        SectionTitle("Música")
        Group {
            Line("YouTube Music", (google as? GoogleLinkState.Connected)?.email ?: "Funciona sem login", Icons.Filled.PlayCircle, Pink, go("youtube"))
            Line("Spotify", if (spotify.connected) spotify.userName else "Trazer playlists", Icons.Filled.LibraryMusic, Periwinkle, go("spotify"))
            Line(
                "Equalizador e transição",
                (if (fx.enabled) "EQ ${fx.preset?.label ?: "personalizado"}" else "EQ desligado") + if (mix) " · transição ligada" else " · sem transição",
                Icons.Filled.GraphicEq, Yellow, go("sound")
            )
            Line("Retrospectiva", "O que você mais ouviu", Icons.Filled.AutoAwesome, Yellow, go("recap"))
            Line("Last.fm e ListenBrainz", "Registrar o que você ouve", Icons.Filled.Headset, Pink, go("scrobble"))
            Line("Mais fontes de música", "Audius, rádios ao vivo, Navidrome", Icons.Filled.Storefront, Periwinkle, go("sources"))
            Line("Biblioteca do Mochy", imported ?: "Trazer playlists e curtidas", Icons.Filled.Download, Yellow) { playlistsVm.importFromMochy() }
        }
        SectionTitle("Filmes e séries")
        Group {
            Line("Loja de fontes", "Escolha de onde vêm os filmes", Icons.Filled.Storefront, Yellow, go("store"))
            Line("TV ao vivo", "Canais abertos de graça", Icons.Filled.LiveTv, Pink, go("tv"))
            Line("Baixados", "Filmes no aparelho, até 3 GB", Icons.Filled.Download, Periwinkle, go("downloads"))
            Line("Favoritos e histórico", "O que você salvou e já viu", Icons.Filled.VideoLibrary, Pink, go("library"))
        }
        SectionTitle("Aplicativo")
        BackupLines()
        Spacer(Modifier.height(4.dp))
        UpdateRow()
        Spacer(Modifier.height(8.dp))
    }
}

/** Guarda e traz de volta as playlists, para trocar de celular ou reinstalar sem perder nada. */
@Composable
private fun BackupLines() {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var said by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun work(block: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            said = runCatching { withContext(Dispatchers.IO) { block() } }.getOrDefault("Não deu certo. Tente de novo.")
            busy = false
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) work {
            val text = com.moonlight.android.data.Backup.export(context)
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
            "Cópia salva"
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work { com.moonlight.android.data.Backup.restore(context, context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }) }
    }
    Group {
        Line("Salvar cópia", if (busy) "Um instante..." else said ?: "Playlists, favoritos e fontes num arquivo", Icons.Filled.Save, Periwinkle) { runCatching { save.launch("moonlight-copia.json") } }
        Line("Restaurar cópia", "Traz de volta sem apagar o que já tem", Icons.Filled.Restore, Pink) { runCatching { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) } }
    }
}

/** Tema, material da barra e abertura. A barra continua na tela para ver o resultado na hora. */
@Composable
fun LookScreen(navController: NavController) {
    val prefs = prefsViewModel()
    val theme by prefs.theme.collectAsStateWithLifecycle()
    val glass by prefs.glass.collectAsStateWithLifecycle()
    val intro by prefs.intro.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(bottom = LocalChromeHeight.current),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BackHeader("Aparência", { navController.popBackStack() })
        SectionTitle("Tema")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m -> Choice(m.label, theme == m, Modifier.weight(1f)) { prefs.setTheme(m) } }
        }
        SectionTitle("Barra de baixo")
        Text("Escolha e veja mudar aqui embaixo.", style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft)
        BarGlass.entries.forEach { g -> GlassOption(g, glass == g, android.os.Build.VERSION.SDK_INT >= g.minSdk) { prefs.setGlass(g) } }
        SectionTitle("Abertura")
        Group {
            Row(Modifier.clickable { prefs.setIntro(intro == false) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconDot(Icons.Filled.RocketLaunch, Yellow, 40.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Abertura animada", style = MaterialTheme.typography.titleMedium)
                    Text("Toque nela para pular", style = MaterialTheme.typography.bodySmall, color = LocalRetro.current.inkSoft)
                }
                Switch(intro != false, { prefs.setIntro(it) })
            }
        }
    }
}

/** Amostra desenhada: listras coloridas passando por trás de uma barrinha de cada material. */
@Composable
private fun GlassOption(g: BarGlass, on: Boolean, supported: Boolean, onPick: () -> Unit) {
    val r = LocalRetro.current
    RetroCard(Modifier.fillMaxWidth(), fill = if (on) Yellow else r.card, lift = 3.dp, onClick = if (supported) onPick else null) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(width = 104.dp, height = 60.dp).clip(RoundedCornerShape(12.dp)).border(2.dp, OnColor, RoundedCornerShape(12.dp))) {
                val stripes = listOf(Periwinkle, Pink, Color(0xFFFDF0D5), Yellow, OnColor)
                val step = size.width / 7
                fun bars(shift: Float, alpha: Float) = repeat(9) { i ->
                    val x = (i - 1) * step + shift
                    drawPath(Path().apply { moveTo(x, 0f); lineTo(x + step, 0f); lineTo(x + step * 0.4f, size.height); lineTo(x - step * 0.6f, size.height); close() }, stripes[i % 5], alpha)
                }
                bars(0f, 1f)
                val pill = Rect(size.width * 0.1f, size.height * 0.42f, size.width * 0.9f, size.height * 0.84f)
                val path = Path().apply { addRoundRect(RoundRect(pill, CornerRadius(pill.height / 2))) }
                clipPath(path) {
                    when (g) {
                        BarGlass.SOLID -> drawRect(Color(0xFFFFFBF1))
                        BarGlass.BLUR -> { drawRect(Brush.horizontalGradient(stripes)); drawRect(Color(0xFFFFFBF1), alpha = 0.55f) }
                        BarGlass.LIQUID -> { bars(step * 0.55f, 1f); drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.7f), Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.4f)), pill.top, pill.bottom)) }
                    }
                }
                drawPath(path, if (g == BarGlass.LIQUID) Color.White else OnColor, style = Stroke(2.dp.toPx()))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(g.label, style = MaterialTheme.typography.titleMedium, color = if (on) OnColor else r.ink)
                Text(if (supported) g.hint else "Precisa do Android ${if (g == BarGlass.LIQUID) "13" else "12"}", style = MaterialTheme.typography.bodySmall, color = if (on) OnColor else r.inkSoft)
            }
            if (on) Icon(Icons.Filled.Check, "Em uso", tint = OnColor)
        }
    }
}

/** Um cartão com várias linhas dentro. */
@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) = RetroCard(Modifier.fillMaxWidth(), lift = 4.dp, clip = true) { Column(content = content) }

@Composable
private fun Line(title: String, subtitle: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    val r = LocalRetro.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDot(icon, color, 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = r.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = r.inkSoft)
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
                    val context = androidx.compose.ui.platform.LocalContext.current
                    CopyLine("Nome do pacote", context.packageName)
                    CopyLine("SHA-1", remember { signatureSha1(context) })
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
