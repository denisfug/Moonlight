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
import kotlinx.coroutines.launch
import java.util.Calendar

private class Recap(val totals: Totals, val songs: List<TopSong>, val artists: List<TopArtist>)
private enum class Span(val label: String) { MONTH("Este mês"), YEAR("Este ano"), ALL("Sempre") }

private fun Span.since(): Long = if (this == Span.ALL) 0 else Calendar.getInstance().apply {
    if (this@since == Span.YEAR) set(Calendar.MONTH, 0)
    set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
}.timeInMillis

private fun time(ms: Long): String { val min = ms / 60_000; return if (min < 120) "$min min" else "${min / 60} horas" }
private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"
private fun times(n: Int) = if (n == 1) "1 vez" else "$n vezes"

/** O que mais tocou, contado aqui no aparelho. Vale para tudo que toca no app, venha de onde vier. */
@Composable
fun RecapScreen(navController: NavController) {
    val context = LocalContext.current
    val dao = remember { MoonlightDatabase.get(context).musicHistoryDao() }
    val scope = rememberCoroutineScope()
    val pbVm = playbackViewModel()
    var span by rememberSaveable { mutableStateOf(Span.YEAR) }
    var turn by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf(false) }
    val recap by produceState<Recap?>(null, span, turn) { val s = span.since(); value = Recap(dao.totals(s), dao.topSongs(s), dao.topArtists(s)) }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BackHeader("Retrospectiva", { navController.popBackStack() })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Span.entries.forEach { s -> Choice(s.label, span == s, Modifier.weight(1f)) { span = s } } }
        val r = recap ?: return@Column
        if (r.totals.plays == 0) {
            EmptyCard("Ainda não tem nada aqui", "Ouça algumas músicas e elas aparecem nesta tela.", "Buscar música", Icons.Filled.Search) { navController.navigate("search") }
            return@Column
        }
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
                appendLine("Minha retrospectiva no Moonlight (${span.label.lowercase()})"); appendLine("${time(r.totals.ms)} de música")
                r.songs.take(5).forEachIndexed { i, t -> appendLine("${i + 1}. ${t.title}, ${t.artist}") }
            }
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
        }, Modifier.fillMaxWidth(), Icons.Filled.Share, Periwinkle)
        TextButton({ asking = true }, Modifier.fillMaxWidth()) { Text("Apagar histórico") }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false }, title = { Text("Apagar o histórico?") }, text = { Text("A retrospectiva volta para o zero. Não dá para desfazer.") },
        confirmButton = { TextButton({ asking = false; scope.launch { dao.clear(); turn++ } }) { Text("Apagar") } },
        dismissButton = { TextButton({ asking = false }) { Text("Cancelar") } }
    )
}
