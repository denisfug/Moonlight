package com.moonlight.android.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.moonlight.android.data.addon.AddonSourceManager
import com.moonlight.android.data.addon.Stremio
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

private class Channel(val name: String, val about: String, val url: String)

/** Emissoras públicas, cada uma no endereço da própria emissora. Nada de lista de terceiros. */
private val here = listOf(
    Channel("TV Brasil", "Filmes, jornal e infantil", "https://tvbrasil-stream.ebc.com.br/index.m3u8"),
    Channel("TV Cultura", "Desenhos, música e entrevistas", "https://player-tvcultura.stream.uol.com.br/live/tvcultura.m3u8"),
    Channel("Canal Educação", "Aulas e documentários", "https://canaleducacao-stream.ebc.com.br/index.m3u8"),
    Channel("Canal Gov", "Notícias do governo federal", "https://canalgov-stream.ebc.com.br/index.m3u8"),
    Channel("TV Câmara", "Sessões e debates", "https://stream3.camara.gov.br/tv1/manifest.m3u8"),
    Channel("TVE RS", "Rio Grande do Sul", "https://streaming.procergs.com.br:8443/tve/stve/playlist.m3u8")
)
/** As comerciais só liberam o ao vivo no site ou app delas. */
private val outside = listOf(
    Channel("Globo", "No Globoplay", "https://globoplay.globo.com/agora-na-tv/"),
    Channel("SBT", "No +SBT", "https://mais.sbt.com.br/"),
    Channel("Record", "No RecordPlus", "https://www.recordplus.com/"),
    Channel("Band", "No Bandplay", "https://bandplay.com/"),
    Channel("RedeTV!", "No site da emissora", "https://www.redetv.uol.com.br/"),
    Channel("TV Senado", "No site do Senado", "https://www12.senado.leg.br/tv"),
    Channel("Pluto TV", "Vários canais de filmes e séries", "https://pluto.tv/")
)

private fun stream(c: Channel) = Stremio.Stream(Stremio.StreamKind.URL, c.url, c.name, "", emptyList(), "", emptyMap())

/** TV ao vivo. Cada canal é testado ao abrir a tela, e só aparece o que está no ar. */
@Composable
fun TvScreen(navController: NavController) {
    val context = LocalContext.current
    var turn by remember { mutableIntStateOf(0) }
    val live by produceState<List<Channel>?>(null, turn) {
        value = null
        value = withContext(Dispatchers.IO) { coroutineScope { here.map { c -> async { c.takeIf { AddonSourceManager.works(stream(it)) } } }.awaitAll().filterNotNull() } }
    }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BackHeader("TV ao vivo", { navController.popBackStack() })
        SectionTitle("Passa aqui")
        val on = live
        when {
            on == null -> Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp)); Spacer(Modifier.width(14.dp)); Text("Vendo quais canais estão no ar...")
            }
            on.isEmpty() -> {
                Text("Nenhum canal respondeu agora. Confira a internet.", style = MaterialTheme.typography.bodyLarge)
                RetroButton("Tentar de novo", { turn++ }, icon = Icons.Filled.Refresh)
            }
            else -> on.forEachIndexed { i, c ->
                ChannelRow(c, listOf(Yellow, Pink, Periwinkle)[i % 3], Icons.Filled.LiveTv) {
                    PlayTarget.saved = null; PlayTarget.file = null
                    PlayTarget.stream = stream(c)
                    navController.navigate("videoplayer/tv/${navArg(c.name)}/0/0/-/${navArg(c.name)}/${navArg("")}")
                }
            }
        }
        // Televisão não tem navegador para abrir o site delas.
        if (!com.moonlight.android.ui.components.LocalTv.current) {
        SectionTitle("Abre na emissora")
        Text("Essas são de graça, mas só passam no app ou site delas. Algumas pedem cadastro.", style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft)
        outside.forEachIndexed { i, c ->
            ChannelRow(c, listOf(Periwinkle, Yellow, Pink)[i % 3], Icons.Filled.OpenInNew) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.url))) }
                    .onFailure { Toast.makeText(context, "Não achei um app para abrir este site", Toast.LENGTH_SHORT).show() }
            }
        }
        }
    }
}

@Composable
private fun ChannelRow(c: Channel, color: Color, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) =
    RetroCard(Modifier.fillMaxWidth(), lift = 3.dp, onClick = onClick) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconDot(icon, color, 44.dp)
            Column(Modifier.padding(start = 14.dp)) {
                Text(c.name, style = MaterialTheme.typography.titleMedium)
                Text(c.about, style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft)
            }
        }
    }
