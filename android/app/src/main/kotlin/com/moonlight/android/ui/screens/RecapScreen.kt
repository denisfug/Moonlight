package com.moonlight.android.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.RecapSeason
import com.moonlight.android.data.TopArtist
import com.moonlight.android.data.TopSong
import com.moonlight.android.data.Totals
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.playableItem

private class Recap(val totals: Totals, val songs: List<TopSong>, val artists: List<TopArtist>)
private fun java.time.LocalDate.ms() = atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun time(ms: Long): String { val min = ms / 60_000; return if (min < 120) "$min min" else "${min / 60} horas" }
private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"
private fun times(n: Int) = if (n == 1) "1 vez" else "$n vezes"

/** O que mais tocou, contado aqui no aparelho. Vale para tudo que toca no app, venha de onde vier. */
@Composable
fun RecapScreen(navController: NavController) {
    val context = LocalContext.current
    val dao = remember { MoonlightDatabase.get(context).musicHistoryDao() }
    val spans = remember { RecapSeason.now() }
    var pick by rememberSaveable { mutableIntStateOf(0) }
    val span = spans.getOrNull(pick)
    val recap by produceState<Recap?>(null, span) { value = span?.let { s -> val a = s.from.ms(); val b = s.until.ms(); Recap(dao.totals(a, b), dao.topSongs(a, b), dao.topArtists(a, b)) } }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BackHeader(if (span == null) "Retrospectiva" else "Retrospectiva de ${span.name}", { navController.popBackStack() })
        if (span == null) { EmptyCard("Volta no fim do mês", "A retrospectiva aparece nos últimos dias de cada mês. Na virada do ano vem a do ano inteiro.", "Voltar", Icons.Filled.ArrowBack) { navController.popBackStack() } }
        if (spans.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { spans.forEachIndexed { i, s -> Choice(s.label, pick == i, Modifier.weight(1f)) { pick = i } } }
        // Sem "return@Column": sair do meio de um Column desmonta a árvore do Compose e fecha o app.
        val r = recap
        if (span != null && r != null) RecapBody(r, span.name, navController)
    }
}

@Composable
private fun RecapBody(r: Recap, name: String, navController: NavController) {
    val context = LocalContext.current
    val pbVm = playbackViewModel()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (r.totals.plays == 0) {
            EmptyCard("Ainda não tem nada aqui", "Ouça algumas músicas e elas aparecem nesta tela.", "Buscar música", Icons.Filled.Search) { navController.navigate("search") }
        } else {
        RetroCard(Modifier.fillMaxWidth(), fill = Yellow) {
            Column(Modifier.padding(20.dp)) {
                Text(time(r.totals.ms), style = MaterialTheme.typography.displaySmall, color = OnColor)
                Text("${count(r.totals.songs, "música")} de ${count(r.totals.artists, "artista")}", style = MaterialTheme.typography.titleMedium, color = OnColor)
            }
        }
        if (r.artists.isNotEmpty()) {
            SectionTitle("Artistas")
            r.artists.forEachIndexed { i, a ->
                RetroCard(Modifier.fillMaxWidth(), fill = if (i == 0) Pink else LocalRetro.current.card, lift = 3.dp) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        val ink = if (i == 0) OnColor else LocalRetro.current.ink
                        Text("${i + 1}", Modifier.width(32.dp), style = MaterialTheme.typography.titleMedium, color = ink)
                        Text(a.artist, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 1)
                        Text(times(a.plays), style = MaterialTheme.typography.bodyMedium, color = ink)
                    }
                }
            }
        }
        SectionTitle("Músicas")
        r.songs.forEachIndexed { i, t ->
            TrackRow(t.title, t.artist, t.cover, active = false, meta = times(t.plays), modifier = Modifier, onClick = {
                pbVm.playQueue(r.songs.map { playableItem(it.uri, it.title, it.artist, it.cover) }, i); navController.navigate("player")
            }) {}
        }
        Spacer(Modifier.height(4.dp))
        RetroButton("Compartilhar", {
            val text = buildString {
                appendLine("Minha retrospectiva de $name no Moonlight"); appendLine("${time(r.totals.ms)} de música")
                r.songs.take(5).forEachIndexed { i, t -> appendLine("${i + 1}. ${t.title}, ${t.artist}") }
            }
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
        }, Modifier.fillMaxWidth(), Icons.Filled.Share, Periwinkle)
        }
    }
}
