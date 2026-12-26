package com.moonlight.android.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.moonlight.android.data.SourceType
import com.moonlight.android.data.StreamSource
import com.moonlight.android.data.addon.FreeCinema
import com.moonlight.android.data.addon.Stremio
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.AddonViewModel
import com.moonlight.android.ui.viewmodel.SourcesViewModel

/** O que a fonte entrega, dito antes de adicionar. */
private enum class Gives(val label: String, val color: Color) {
    PLAYS("Toca aqui", Yellow), POSTERS("Só capas e sinopses", Periwinkle), OUTSIDE("Abre no app oficial", Pink)
}

private class StoreAddon(val name: String, val about: String, val manifest: String, val gives: Gives, val icon: ImageVector)
private class StoreMusic(val name: String, val about: String, val type: SourceType, val icon: ImageVector)

private val films = listOf(
    StoreAddon("Cinema livre", "Clássicos, terror, comédia, noir e cinema mudo do Internet Archive.", FreeCinema.MANIFEST, Gives.PLAYS, Icons.Filled.LocalMovies),
    StoreAddon("Cinemeta", "Quase todos os filmes e séries, com sinopse, elenco e episódios.", Stremio.CINEMETA, Gives.POSTERS, Icons.Filled.Movie),
    StoreAddon("WatchHub", "Mostra em qual serviço o título está e abre o app dele. Use com o Cinemeta.", "https://watchhub.strem.io/manifest.json", Gives.OUTSIDE, Icons.Filled.OpenInNew),
    StoreAddon("Streaming Catalogs", "O que está em cada serviço, como Netflix, Disney+ e Prime Video.", "https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club/manifest.json", Gives.POSTERS, Icons.Filled.Tv),
    StoreAddon("IMDb Catalogs", "Listas dos mais populares e mais bem avaliados.", "https://1fe84bc728af-imdb-catalogs.baby-beamup.club/manifest.json", Gives.POSTERS, Icons.Filled.Star)
)
private val music = listOf(
    StoreMusic("Audius", "Artistas independentes que publicam direto na rede deles.", SourceType.AUDIUS, Icons.Filled.GraphicEq),
    StoreMusic("Rádios ao vivo", "Milhares de rádios do Brasil e do mundo.", SourceType.RADIO, Icons.Filled.Radio),
    StoreMusic("Internet Archive", "Álbuns de selos que liberam a música de graça.", SourceType.INTERNET_ARCHIVE, Icons.Filled.Archive)
)

/** Loja de fontes: tudo de graça, um toque para adicionar. */
@Composable
fun StoreScreen(navController: NavController, startWithMusic: Boolean) {
    var showMusic by rememberSaveable { mutableStateOf(startWithMusic) }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BackHeader("Loja de fontes", { navController.popBackStack() })
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Choice("Filmes e séries", !showMusic, Modifier.weight(1f)) { showMusic = false }
            Choice("Música", showMusic, Modifier.weight(1f)) { showMusic = true }
        }
        Text("Tudo grátis. Toque em Adicionar e pronto.", style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft)
        if (showMusic) MusicStore() else FilmStore(navController)
    }
}

@Composable
private fun FilmStore(navController: NavController) {
    val vm: AddonViewModel = viewModel()
    val mine by vm.sources.collectAsStateWithLifecycle()
    films.forEach { a ->
        val have = mine.firstOrNull { it.manifestUrl == a.manifest || it.name == a.name }
        StoreCard(a.name, a.about, a.icon, a.gives, have != null, vm.storeBusy == a.manifest, vm.storeProblem?.takeIf { it.first == a.manifest }?.second,
            { vm.install(a.manifest) }, { have?.let(vm::remove) })
    }
    val others = mine.count { s -> films.none { it.manifest == s.manifestUrl || it.name == s.name } }
    SectionTitle("De fora da loja")
    Text("Tem o link de outro addon? Dá para colar.", style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft)
    RetroButton(if (others > 0) "Meus links ($others)" else "Colar link", { navController.navigate("addons") }, Modifier.fillMaxWidth(), Icons.Filled.Link, Periwinkle)
}

@Composable
private fun MusicStore() {
    val vm: SourcesViewModel = viewModel()
    val mine by vm.sources.collectAsStateWithLifecycle()
    StoreCard("YouTube Music", "Já vem no app e não precisa de conta.", Icons.Filled.PlayCircle, Gives.PLAYS, true, false, null, {}, null)
    music.forEach { m ->
        StoreCard(m.name, m.about, m.icon, Gives.PLAYS, mine.any { it.type == m.type }, vm.busy == m.type, vm.problem?.takeIf { it.first == m.type }?.second,
            { vm.add(StreamSource(type = m.type, label = m.name)) }, { vm.remove(m.type) })
    }
    var form by rememberSaveable { mutableStateOf(false) }
    val server = mine.any { it.type == SourceType.SUBSONIC }
    StoreCard("Navidrome", "Para quem tem as próprias músicas num servidor em casa.", Icons.Filled.Dns, Gives.PLAYS, server, vm.busy == SourceType.SUBSONIC, null,
        { form = !form }, { vm.remove(SourceType.SUBSONIC) })
    if (form && !server) ServerForm(vm) { form = false }
    Text("O que você adicionar aparece na aba Buscar, junto com o YouTube Music.", style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft)
}

@Composable
private fun ServerForm(vm: SourcesViewModel, onDone: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Endereço (https://...)") }, singleLine = true)
    OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Usuário") }, singleLine = true)
    OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("Senha") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
    vm.problem?.takeIf { it.first == SourceType.SUBSONIC }?.let { Text(it.second, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    RetroButton(if (vm.busy != null) "Conectando..." else "Conectar", {
        val u = url.trim().let { if ("://" in it) it else "https://$it" }.trimEnd('/')
        vm.add(StreamSource(type = SourceType.SUBSONIC, label = "Navidrome", baseUrl = u, username = user.trim(), password = pass), onDone)
    }, Modifier.fillMaxWidth(), enabled = url.isNotBlank() && user.isNotBlank() && vm.busy == null)
}

@Composable
private fun StoreCard(
    name: String, about: String, icon: ImageVector, gives: Gives, have: Boolean, busy: Boolean, problem: String?,
    onAdd: () -> Unit, onRemove: (() -> Unit)?
) = RetroCard(Modifier.fillMaxWidth(), lift = 4.dp) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconDot(icon, gives.color, 46.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(about, style = MaterialTheme.typography.bodySmall, color = LocalRetro.current.inkSoft)
            }
        }
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Badge(gives.label, color = gives.color)
            Spacer(Modifier.weight(1f))
            when {
                busy -> CircularProgressIndicator(Modifier.size(28.dp))
                have -> {
                    Icon(Icons.Filled.Check, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp))
                    Text("No app", style = MaterialTheme.typography.labelLarge)
                    if (onRemove != null) IconButton(onRemove) { Icon(Icons.Filled.Delete, "Remover $name") }
                }
                else -> RetroButton("Adicionar", onAdd, icon = Icons.Filled.Add)
            }
        }
        if (problem != null) Text("Não entrou: $problem", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}
