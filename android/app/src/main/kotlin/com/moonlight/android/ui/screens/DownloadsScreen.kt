package com.moonlight.android.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.moonlight.android.data.Film
import com.moonlight.android.data.FilmFolder
import com.moonlight.android.data.Films
import com.moonlight.android.data.addon.Stremio
import com.moonlight.android.ui.components.*
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Yellow
import kotlinx.coroutines.launch

@Composable
fun rememberFilms(): State<List<Film>?> {
    val context = LocalContext.current.applicationContext
    return remember { Films.watch(context) }.collectAsStateWithLifecycle(null)
}

/** Abre um filme baixado (ou ainda baixando) no player. */
suspend fun playSaved(context: android.content.Context, navController: NavController, f: Film) {
    val s = f.saved
    PlayTarget.stream = Stremio.Stream(Stremio.StreamKind.URL, f.url, s.name, "", emptyList(), "", s.headers)
    PlayTarget.file = f.file
    PlayTarget.saved = if (f.inFolder) null else Films.request(context, s.key)
    navController.navigate("videoplayer/${s.type}/${navArg(s.itemId)}/${s.season}/${s.episode}/-/${navArg(s.name)}/${navArg(s.poster)}")
}

/** Filmes no aparelho, quanto ocupam e as regras da limpeza. */
@Composable
fun DownloadsScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val films by rememberFilms()
    var wifi by remember { mutableStateOf(Films.wifiOnly(context)) }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BackHeader("Baixados", { navController.popBackStack() })
        films?.let { DownloadsBody(it, wifi, navController) { w -> wifi = w } }
    }
}

@Composable
private fun DownloadsBody(list: List<Film>, wifi: Boolean, navController: NavController, onWifi: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val used = list.sumOf { it.bytes }
        RetroCard(Modifier.fillMaxWidth(), fill = Yellow) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (FilmFolder.works) {
                    Text("Pasta Downloads/Moonlight", style = MaterialTheme.typography.titleLarge, color = OnColor)
                    Text("${Films.gb(used)} em vídeos. Terminou de baixar, o arquivo vai para lá e só sai quando você apagar.", style = MaterialTheme.typography.bodyMedium, color = OnColor)
                } else {
                    Text("${Films.gb(used)} de 3 GB", style = MaterialTheme.typography.titleLarge, color = OnColor)
                    LinearProgressIndicator({ (used.toFloat() / Films.LIMIT).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)), color = OnColor, trackColor = OnColor.copy(alpha = 0.2f))
                    Text("Apaga sozinho 1 dia depois que você termina, ou com 7 dias parado.", style = MaterialTheme.typography.bodyMedium, color = OnColor)
                }
            }
        }
        if (FilmFolder.works && list.any { it.inFolder }) RetroButton("Abrir a pasta Downloads", {
            runCatching { context.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)) }
        }, Modifier.fillMaxWidth(), Icons.Filled.Folder, Periwinkle)
        if (list.isEmpty()) Text("Nenhum filme baixado. Abra um filme e toque em Baixar.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
        list.forEach { f ->
            FilmCard(f, waitingWifi = wifi, onPlay = { scope.launch { playSaved(context, navController, f) } },
                onRetry = { scope.launch { Films.retry(context, f.saved.key) } }, onDelete = { scope.launch { Films.remove(context, f.saved.key) } })
        }
        SectionTitle("Ajustes")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Baixar só no Wi-Fi", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(wifi, { onWifi(it); Films.setWifiOnly(context, it) })
        }
        RetroButton("Economia de energia do celular", {
            runCatching { context.startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
        }, Modifier.fillMaxWidth(), Icons.Filled.BatterySaver, Periwinkle)
        Text("Melhor ligar depois que o filme terminar de baixar: ela pode pausar o download.", style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft)
    }
}

@Composable
private fun FilmCard(f: Film, waitingWifi: Boolean, onPlay: () -> Unit, onRetry: () -> Unit, onDelete: () -> Unit) = RetroCard(Modifier.fillMaxWidth(), lift = 4.dp) {
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(f.saved.poster, null, Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(f.saved.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                when (f.state) {
                    Film.State.READY -> Films.gb(f.bytes) + when { f.inFolder -> ", na pasta Moonlight"; f.appOnly && FilmFolder.works -> ". Este só toca aqui no app"; f.appOnly -> ", pronto"; else -> ". Copiando para a pasta..." }
                    Film.State.DOWNLOADING -> "Baixando ${f.percent}%" + if (f.total > 0) " de ${Films.gb(f.total)}" else ""
                    Film.State.WAITING -> if (waitingWifi) "Na fila ou esperando o Wi-Fi" else "Na fila"
                    Film.State.FAILED -> "O link parou de responder"
                }, style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft
            )
            if (f.state == Film.State.DOWNLOADING) LinearProgressIndicator({ f.percent / 100f }, Modifier.fillMaxWidth())
        }
        if (f.state == Film.State.FAILED) IconButton(onRetry) { Icon(Icons.Filled.Refresh, "Tentar de novo") }
        else IconButton(onPlay) { Icon(Icons.Filled.PlayArrow, "Assistir ${f.saved.name}") }
        IconButton(onDelete) { Icon(Icons.Filled.Delete, "Apagar ${f.saved.name}") }
    }
}
