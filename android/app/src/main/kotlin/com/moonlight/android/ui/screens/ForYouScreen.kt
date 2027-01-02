package com.moonlight.android.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.moonlight.android.data.ForYou
import com.moonlight.android.data.Mix
import com.moonlight.android.data.Taste
import com.moonlight.android.data.online.StatsFm
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.viewmodel.toMediaItem
import kotlinx.coroutines.launch

/** Sugestões do dia, playlists montadas do gosto da pessoa e as contas de onde ele vem. */
@Composable
fun ForYouScreen(nav: NavController) {
    val context = LocalContext.current
    val vm = playbackViewModel()
    val scope = rememberCoroutineScope()
    val page by ForYou.page.collectAsStateWithLifecycle()
    val busy by ForYou.busy.collectAsStateWithLifecycle()
    val playback by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { ForYou.load(context) }
    val side = Modifier.padding(horizontal = 16.dp)
    val news = page.mixes.firstOrNull { it.id == ForYou.NEW }
    LazyColumn(Modifier.fillMaxSize().systemBarsPadding(), contentPadding = PaddingValues(bottom = LocalChromeHeight.current)) {
        item { BackHeader("Para você", { nav.popBackStack() }, side) }
        if (busy) item { Waiting("Montando suas playlists...", side) }
        if (!busy && page.mixes.isEmpty()) item {
            EmptyCard("Ainda não sei do que você gosta", "Ouça umas músicas aqui ou ligue uma conta logo abaixo.", "Buscar música", Icons.Filled.Search) { nav.navigate("search") }
        }
        if (page.mixes.isNotEmpty()) {
            item { SectionTitle("Feitas para você", side, if (busy) null else "Outras") { scope.launch { ForYou.load(context, fresh = true) } } }
            item { MixRow(page.mixes, nav) }
        }
        if (news != null) {
            item { SectionTitle("Sugestões de hoje", side.padding(top = 10.dp), "Ver todas") { nav.navigate("mix/${news.id}") } }
            itemsIndexed(news.tunes.take(8), contentType = { _, _ -> "track" }) { i, t ->
                TrackRow(t.title, t.artist, t.cover, playback.uri == t.uri, side.padding(vertical = 4.dp), uri = t.uri, onClick = {
                    vm.setShuffleEnabled(false); vm.playQueue(news.tunes.map { it.track().toMediaItem() }, i); nav.navigate("player")
                })
            }
        }
        if (page.ready.isNotEmpty()) {
            item { SectionTitle("Com seus artistas", side.padding(top = 10.dp)) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(page.ready, key = { it.id }) { p -> DiscoverCard(p.title, p.subtitle.replace(" • ", " · "), p.cover, null) { nav.openCard(p.card()) } }
                }
            }
        }
        item { SectionTitle("De onde vem o seu gosto", side.padding(top = 10.dp)) }
        item { Sources(nav, side) }
    }
}

@Composable
private fun Waiting(text: String, modifier: Modifier) = Row(modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
    Spacer(Modifier.width(12.dp))
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

@Composable
fun MixRow(mixes: List<Mix>, nav: NavController) = LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    items(mixes, key = { it.id }) { m -> DiscoverCard(m.title, m.about, m.covers.firstOrNull(), null) { nav.navigate("mix/${m.id}") } }
}

@Composable
private fun Sources(nav: NavController, modifier: Modifier) {
    val sources by Taste.sources.collectAsStateWithLifecycle()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("O app já aprende com o que você ouve aqui e com suas playlists. Ligue uma conta para ele conhecer você melhor.",
            style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft)
        listOf(
            Triple(Taste.YOUTUBE, "Lê só as músicas que você curtiu", "youtube"),
            Triple(Taste.STATS, "O que você mais ouve no Spotify, sem senha", "statsfm"),
            Triple(Taste.SPOTIFY, "Mais ouvidas e curtidas, exige Premium", "spotify")
        ).forEach { (name, hint, route) ->
            val s = sources.firstOrNull { it.name == name }
            RetroCard(Modifier.fillMaxWidth(), lift = 3.dp, onClick = { nav.navigate(route) }) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconDot(if (name == Taste.YOUTUBE) Icons.Filled.PlayCircle else if (name == Taste.STATS) Icons.Filled.BarChart else Icons.Filled.LibraryMusic, if (name == Taste.YOUTUBE) Pink else Periwinkle)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        Text(s?.problem ?: if (s?.connected == true) "Ligado, ${s.count} músicas lidas" else hint, style = MaterialTheme.typography.bodySmall, color = LocalRetro.current.inkSoft)
                    }
                    Icon(if (s?.connected == true && s.problem == null) Icons.Filled.CheckCircle else Icons.Filled.ChevronRight, null)
                }
            }
        }
    }
}

/** Uma das playlists montadas pelo app. */
@Composable
fun MixScreen(nav: NavController, id: String) {
    val context = LocalContext.current
    val page by ForYou.page.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { ForYou.load(context) }
    page.mixes.firstOrNull { it.id == id }?.let { MixBody(it, nav) }
}

@Composable
private fun MixBody(mix: Mix, nav: NavController) {
    val vm = playbackViewModel()
    val online = onlineViewModel()
    val playback by vm.state.collectAsStateWithLifecycle()
    val side = Modifier.padding(horizontal = 16.dp)
    fun play(i: Int, shuffle: Boolean = false) { vm.setShuffleEnabled(shuffle); vm.playQueue(mix.tunes.map { it.track().toMediaItem() }, i); nav.navigate("player") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalChromeHeight.current)) {
        item {
            CollectionHeader(mix.title, "${mix.tunes.size} músicas", mix.covers.take(4), mix.tunes.isNotEmpty(), { play(0) }, { play(mix.tunes.indices.random(), true) }, mix.about, top = {
                RoundIconButton(Icons.Filled.ArrowBack, "Voltar", { nav.popBackStack() })
                RoundIconButton(Icons.Filled.LibraryAdd, "Salvar nas playlists", { online.saveCollection(mix.title, mix.tunes.map { it.track() }) })
            })
        }
        item { MessageCard(side) }
        itemsIndexed(mix.tunes, contentType = { _, _ -> "track" }) { i, t ->
            SwipeTrack({ vm.enqueue(t.track().toMediaItem()) }, side.padding(vertical = 4.dp)) { TrackRow(t.title, t.artist, t.cover, playback.uri == t.uri, uri = t.uri, onClick = { play(i) }) }
        }
    }
}

/** stats.fm dentro do app: artistas e músicas mais ouvidos no período. */
@Composable
fun StatsFmScreen(nav: NavController) {
    val context = LocalContext.current
    var user by remember { mutableStateOf(StatsFm.user(context)) }
    if (user.isBlank()) StatsFmLink(nav) { user = it } else StatsFmTop(nav, user) { StatsFm.setUser(context, ""); user = "" }
}

@Composable
private fun StatsFmLink(nav: NavController, onLinked: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    Page("stats.fm", nav) {
        Panel("Ligar o seu perfil", "Digite o seu nome de usuário ou cole o link do perfil. Não precisa de senha.") {
            OutlinedTextField(text, { text = it; problem = null }, Modifier.fillMaxWidth(), label = { Text("Usuário do stats.fm") }, singleLine = true, isError = problem != null)
            problem?.let { Text("Não deu: $it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            RetroButton(if (busy) "Conferindo..." else "Ligar", {
                busy = true
                scope.launch {
                    val name = StatsFm.nameIn(text)
                    runCatching { StatsFm.tracks(name, StatsFm.MONTHS) }.onSuccess {
                        StatsFm.setUser(context, name); onLinked(name)
                    }.onFailure { problem = it.message ?: "sem internet" }
                    busy = false
                }
            }, Modifier.fillMaxWidth(), Icons.Filled.Link, enabled = !busy && StatsFm.nameIn(text).length > 1)
        }
        Text("O stats.fm conta o que você ouve no Spotify. O perfil precisa estar público lá.", style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft)
    }
}

@Composable
private fun StatsFmTop(nav: NavController, user: String, onUnlink: () -> Unit) {
    val vm = playbackViewModel()
    val playback by vm.state.collectAsStateWithLifecycle()
    var range by rememberSaveable { mutableStateOf(StatsFm.WEEKS) }
    val (load, retry) = rememberLoad(user, range) { StatsFm.tracks(user, range) to runCatching { StatsFm.artists(user, range) }.getOrDefault(emptyList()) }
    val side = Modifier.padding(horizontal = 16.dp)
    LazyColumn(Modifier.fillMaxSize().systemBarsPadding(), contentPadding = PaddingValues(bottom = LocalChromeHeight.current)) {
        item { BackHeader("Seu stats.fm", { nav.popBackStack() }, side) }
        item {
            Row(side, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(StatsFm.WEEKS to "4 semanas", StatsFm.MONTHS to "6 meses", StatsFm.ALWAYS to "Sempre").forEach { (r, l) -> Choice(l, range == r, Modifier.weight(1f)) { range = r } }
            }
        }
        when (load) {
            is Load.Loading -> item { Waiting("Buscando...", side) }
            is Load.Failed -> item { EmptyCard("Não abriu", load.message, "Tentar de novo", Icons.Filled.Refresh) { retry() } }
            is Load.Ok -> {
                val (tracks, artists) = load.value
                if (artists.isNotEmpty()) {
                    item { SectionTitle("Artistas", side.padding(top = 6.dp)) }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(artists.take(20)) { a ->
                                Column(Modifier.width(92.dp).clickable { nav.openArtist(a.name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Cover(a.photo, a.name, Modifier.size(88.dp).clip(CircleShape), CARD)
                                    Text(a.name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }
                }
                if (tracks.isEmpty()) item { Text("Nada tocado nesse período.", side.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyLarge) }
                else item { SectionTitle("Músicas", side.padding(top = 6.dp)) }
                itemsIndexed(tracks) { i, t ->
                    TrackRow(t.title, t.artist, t.coverUrl, playback.uri == t.uri, side.padding(vertical = 4.dp), uri = t.uri, meta = "${i + 1}º", onClick = {
                        vm.setShuffleEnabled(false); vm.playQueue(tracks.map { it.toMediaItem() }, i); nav.navigate("player")
                    })
                }
            }
        }
        item { TextButton(onUnlink, side.fillMaxWidth().padding(top = 8.dp)) { Text("Desligar $user") } }
    }
}
