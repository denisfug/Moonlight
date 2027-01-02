package com.moonlight.android.ui.screens

import com.moonlight.android.ui.components.Spinner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.moonlight.android.data.addon.Stremio
import com.moonlight.android.ui.viewmodel.MetaDetailViewModel
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.moonlight.android.ui.components.RetroButton
import com.moonlight.android.ui.viewmodel.Picking
import android.widget.Toast
import com.moonlight.android.data.Film
import com.moonlight.android.data.FilmFolder
import com.moonlight.android.data.Films
import com.moonlight.android.data.SavedFilm
import com.moonlight.android.ui.theme.Periwinkle
import kotlinx.coroutines.launch

/**
 * Tela de detalhe de filme/série (Fase 1, item 5) — antes desta mudança não
 * existia: tocar num pôster do CatalogScreen não fazia nada. Mostra sinopse,
 * elenco, diretor, ano, gênero, avaliação (quando o addon fornece), temporadas
 * e episódios (para séries), favoritar de verdade (grava no Room via
 * LibraryRepository) e um botão "Assistir" que verifica honestamente se há
 * stream reproduzível antes de abrir o player — nunca finge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetaDetailScreen(
    navController: NavController,
    sourceId: Long,
    type: String,
    itemId: String,
    fallbackName: String,
    fallbackPoster: String
) {
    val context = LocalContext.current
    val application = context.applicationContext as android.app.Application
    val vm: MetaDetailViewModel = viewModel(
        key = "detail_${sourceId}_${type}_$itemId",
        factory = MetaDetailViewModel.Factory(application, sourceId, type, itemId, fallbackName, fallbackPoster)
    )
    val state by vm.state.collectAsStateWithLifecycle()
    var selectedSeason by remember { mutableStateOf<Int?>(null) }

    val films by rememberFilms()
    val scope = rememberCoroutineScope()
    /** O download deste filme ou episódio, se houver um que ainda sirva. */
    fun saved(season: Int, episode: Int) = films?.firstOrNull { it.saved.itemId == itemId && it.saved.season == season && it.saved.episode == episode && it.state != Film.State.FAILED }
    fun open(p: Picking) {
        val f = saved(p.season, p.episode)
        when {
            f == null -> vm.pick(p)
            p.save -> navController.navigate("downloads")
            else -> scope.launch { playSaved(context, navController, f) }
        }
    }

    state.picking?.let { p ->
        StreamPicker(p, vm::closePicker, onPlay = { s ->
            vm.closePicker()
            if (p.save) {
                Toast.makeText(application, "Preparando o download...", Toast.LENGTH_SHORT).show()
                scope.launch {
                    val film = SavedFilm(type, itemId, p.season, p.episode, p.title, p.poster, s.requestHeaders)
                    val why = runCatching { Films.add(application, film, s) }.getOrElse { "Não consegui baixar este link. Escolha outra opção." }
                    Toast.makeText(application, why ?: if (FilmFolder.works) "Baixando. Depois vai para Downloads/Moonlight." else "Baixando. Já dá para assistir.", Toast.LENGTH_LONG).show()
                }
                return@StreamPicker
            }
            PlayTarget.saved = null; PlayTarget.file = null
            PlayTarget.stream = s
            navController.navigate("videoplayer/$type/${navArg(itemId)}/${p.season}/${p.episode}/-/${navArg(p.title)}/${navArg(p.poster)}")
        }, onSources = { vm.closePicker(); navController.navigate("store") })
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.meta?.preview?.name ?: fallbackName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (!com.moonlight.android.ui.components.LocalTv.current) IconButton(onClick = { navController.popBackStack() }) { Icon(Icons.Filled.ArrowBack, "Voltar") }
                },
                actions = {
                    // Na TV o coração no alto prendia o controle; lá ele é um botão junto dos outros.
                    if (!com.moonlight.android.ui.components.LocalTv.current) IconButton(onClick = { vm.toggleFavorite() }) {
                        Icon(
                            if (state.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            "Favoritar",
                            tint = if (state.isFavorite) MaterialTheme.colorScheme.primary else LocalContentColor.current
                        )
                    }
                }
            )
        }
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Spinner()
            }
            state.meta == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.ErrorOutline, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    Text(state.error ?: "Não foi possível carregar os detalhes", style = MaterialTheme.typography.bodyMedium)
                }
            }
            else -> {
                val meta = state.meta!!
                LazyColumn(contentPadding = padding, modifier = Modifier.fillMaxSize()) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(16.dp)) {
                            AsyncImage(
                                model = meta.preview.poster.ifBlank { fallbackPoster },
                                contentDescription = meta.preview.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.width(140.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))
                            )
                            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                                Text(meta.preview.name, style = MaterialTheme.typography.titleLarge)
                                val meta1 = listOfNotNull(
                                    meta.preview.releaseInfo.ifBlank { null },
                                    meta.runtime.ifBlank { null },
                                    meta.preview.imdbRating.ifBlank { null }?.let { "★ $it" }
                                ).joinToString("  ·  ")
                                if (meta1.isNotBlank()) Text(meta1, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (meta.preview.genres.isNotEmpty())
                                    Text(meta.preview.genres.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(12.dp))
                                if (type == "movie" || meta.videos.isEmpty()) {
                                    val p = Picking(itemId, meta.preview.name, 0, 0, meta.preview.poster.ifBlank { fallbackPoster })
                                    val f = saved(0, 0)
                                    RetroButton("Assistir", { open(p) }, icon = Icons.Filled.PlayArrow)
                                    Spacer(Modifier.height(10.dp))
                                    RetroButton(
                                        when (f?.state) { null -> "Baixar"; Film.State.READY -> "Baixado"; Film.State.DOWNLOADING -> "Baixando ${f.percent}%"; else -> "Na fila" },
                                        { open(p.copy(save = true)) }, icon = if (f?.state == Film.State.READY) Icons.Filled.DownloadDone else Icons.Filled.Download, fill = Periwinkle
                                    )
                                }
                                if (com.moonlight.android.ui.components.LocalTv.current) {
                                    Spacer(Modifier.height(10.dp))
                                    RetroButton(if (state.isFavorite) "Nos favoritos" else "Favoritar", { vm.toggleFavorite() },
                                        icon = if (state.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, fill = Periwinkle)
                                }
                            }
                        }
                    }
                    if (meta.preview.description.isNotBlank()) item {
                        Text(meta.preview.description, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (meta.cast.isNotEmpty()) item {
                        Text("Elenco: " + meta.cast.joinToString(", "), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                    }
                    if (meta.directors.isNotEmpty()) item {
                        Text("Direção: " + meta.directors.joinToString(", "), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                    }
                    if (type != "movie" && meta.videos.isNotEmpty()) {
                        val seasons = meta.seasons
                        if (selectedSeason == null) selectedSeason = seasons.firstOrNull()
                        item {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                seasons.forEach { s ->
                                    FilterChip(
                                        selected = s == selectedSeason,
                                        onClick = { selectedSeason = s },
                                        label = { Text(if (s == 0) "Especiais" else "Temporada $s") }
                                    )
                                }
                            }
                        }
                        val episodes = meta.videos.filter { it.season == selectedSeason }
                        items(episodes.distinctBy { it.id }, key = { it.id }) { ep ->
                            val t = ep.title.ifBlank { "Episódio ${ep.episode}" }
                            val p = Picking(ep.id, "${meta.preview.name} - $t", ep.season, ep.episode, ep.thumbnail.ifBlank { meta.preview.poster })
                            EpisodeRow(ep, saved(ep.season, ep.episode), onPlay = { open(p) }, onSave = { open(p.copy(save = true)) })
                        }
                    }
                }
            }
        }
    }
}

/** Lista tudo que os addons acharam: o que toca aqui e o que abre em outro app ou site. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamPicker(p: Picking, onClose: () -> Unit, onPlay: (Stremio.Stream) -> Unit, onSources: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onClose) {
        Text(p.title, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (p.save) Text("Qual opção você quer baixar?", Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        val r = p.result
        if (r?.done != true) Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Spinner(Modifier.size(24.dp)); Spacer(Modifier.width(14.dp))
            Text(if ((r?.testing ?: 0) > 0) "Testando os links..." else "Procurando nas suas fontes...")
        }
        if (r != null) {
            if (r.done && r.streams.none { it.playableHere }) Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    when {
                        r.asked == 0 -> "Nenhuma das suas fontes tem vídeo para este título. Na loja tem outras, de graça."
                        r.torrents > 0 -> "Suas fontes só têm torrent para este título, e torrent não toca aqui. Na loja tem outras, de graça."
                        else -> "Testei suas fontes e nenhum link funcionou para este título. Na loja tem outras, de graça."
                    })
                RetroButton("Abrir a loja", onSources, icon = Icons.Filled.Storefront)
            }
            val shown = if (p.save) r.streams.filter { it.playableHere } else r.streams
            if (shown.isNotEmpty()) LazyColumn {
                items(shown) { s ->
                    ListItem(
                        headlineContent = { Text(s.name.replace("\n", " · "), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(listOf(if (s.playableHere) "" else "Abre fora do app", s.description).filter { it.isNotBlank() }.joinToString("\n"), maxLines = 4, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { Icon(if (p.save) Icons.Filled.Download else if (s.playableHere) Icons.Filled.PlayCircle else Icons.Filled.OpenInNew, null) },
                        modifier = Modifier.clickableRow {
                            if (s.playableHere) onPlay(s)
                            else runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(s.url))) }
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(36.dp))
    }
}

@Composable
private fun EpisodeRow(ep: Stremio.Video, film: Film?, onPlay: () -> Unit, onSave: () -> Unit) {
    ListItem(
        headlineContent = { Text(ep.title.ifBlank { "Episódio ${ep.episode}" }) },
        supportingContent = { if (ep.overview.isNotBlank()) Text(ep.overview, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingContent = { Icon(Icons.Filled.PlayCircle, null) },
        trailingContent = {
            IconButton(onSave) {
                when (film?.state) {
                    null -> Icon(Icons.Filled.Download, "Baixar episódio")
                    Film.State.READY -> Icon(Icons.Filled.DownloadDone, "Baixado")
                    else -> CircularProgressIndicator({ film.percent / 100f }, Modifier.size(22.dp))
                }
            }
        },
        modifier = Modifier.clickableRow(onPlay)
    )
}

private fun Modifier.clickableRow(onClick: () -> Unit): Modifier =
    this.clickable(onClick = onClick)
