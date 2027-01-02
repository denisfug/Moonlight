package com.moonlight.android.ui.components

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.moonlight.android.data.TrackMeta
import com.moonlight.android.data.online.CatalogCard
import com.moonlight.android.data.online.MusicCatalog
import com.moonlight.android.data.online.OnlineMusic
import com.moonlight.android.data.online.OnlineTrack
import com.moonlight.android.ui.screens.AddToPlaylistSheet
import com.moonlight.android.ui.screens.openArtist
import com.moonlight.android.ui.theme.LocalRetro
import com.moonlight.android.ui.theme.OnColor
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import com.moonlight.android.ui.viewmodel.playableItem
import com.moonlight.android.ui.viewmodel.toMediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** O que aparece ao segurar o dedo numa música, ou num álbum ou playlist ([card]). */
class HeldItem(val title: String, val artist: String, val cover: String?, val uri: String = "", val card: CatalogCard? = null, val removeLabel: String = "", val onRemove: (() -> Unit)? = null)

/** Abre o menu. Vibra, para a pessoa saber que já pode soltar. */
val LocalHold = staticCompositionLocalOf<(HeldItem) -> Unit> { {} }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongMenuHost(nav: NavController, content: @Composable () -> Unit) {
    var held by remember { mutableStateOf<HeldItem?>(null) }
    var adding by remember { mutableStateOf<HeldItem?>(null) }
    val haptic = LocalHapticFeedback.current
    // Aqui em cima de propósito: o que a opção faz continua depois que a folha some.
    val scope = rememberCoroutineScope()
    val open = remember { { h: HeldItem -> haptic.performHapticFeedback(HapticFeedbackType.LongPress); held = h } }
    CompositionLocalProvider(LocalHold provides open, content = content)
    adding?.let { a -> AddToPlaylistSheet(a.title, a.artist, a.uri, a.cover) { adding = null } }

    val h = held ?: return
    val context = LocalContext.current
    val vm = playbackViewModel()
    val online = onlineViewModel()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun say(t: String) = Toast.makeText(context, t, Toast.LENGTH_SHORT).show()
    /** Fecha com a animação e só depois age: abrir outra folha por cima desta pisca. */
    fun then(act: suspend () -> Unit) { scope.launch { sheet.hide(); held = null; try { act() } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.message ?: "Não deu certo") } } }

    val tv = LocalTv.current
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    if (tv) LaunchedEffect(h) { repeat(10) { kotlinx.coroutines.delay(120); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
    ModalBottomSheet({ held = null }, sheetState = sheet, containerColor = LocalRetro.current.paper) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(h.cover, h.title, Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).border(2.dp, LocalRetro.current.ink, RoundedCornerShape(12.dp)))
                Column(Modifier.padding(start = 14.dp)) {
                    Text(h.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (h.artist.isNotBlank()) Text(h.artist, style = MaterialTheme.typography.bodyMedium, color = LocalRetro.current.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(thickness = 2.dp, color = LocalRetro.current.ink)
            val card = h.card
            if (card != null) {
                suspend fun tracks(): List<OnlineTrack> = MusicCatalog.collection(card.id, card.params).tracks.ifEmpty { error("Esta lista está vazia") }
                Option("Tocar", Icons.Filled.PlayArrow, Yellow, modifier = Modifier.focusRequester(first)) { then { val t = tracks(); vm.setShuffleEnabled(false); vm.playQueue(t.map { it.toMediaItem() }); nav.navigate("player") } }
                Option("Pôr na fila", Icons.Filled.QueueMusic, Periwinkle) { then { val t = tracks(); t.forEach { vm.enqueue(it.toMediaItem()) }; say(if (t.size == 1) "Entrou na fila" else "${t.size} músicas na fila") } }
                Option("Salvar nas playlists", Icons.Filled.PlaylistAdd, Pink) { then { online.saveCollection(h.title, tracks()); say("Salva em Playlists") } }
                if (!tv) Option("Compartilhar", Icons.Filled.Share, Periwinkle) { then { share(context, h.title, "https://music.youtube.com/" + if (card.id.startsWith("VL")) "playlist?list=" + card.id.drop(2) else "browse/" + card.id) } }
            } else {
                val item = playableItem(h.uri, h.title, h.artist, h.cover)
                Option("Pôr na fila", Icons.Filled.QueueMusic, Periwinkle, modifier = Modifier.focusRequester(first)) { vm.enqueue(item); say("Entrou na fila"); then { } }
                Option("Adicionar à playlist", Icons.Filled.PlaylistAdd, Yellow) { then { adding = h } }
                Option("Tocar parecidas", Icons.Filled.Radio, Pink) { then { vm.setShuffleEnabled(false); vm.playQueue(listOf(item)); nav.navigate("player") { launchSingleTop = true }; vm.playSimilar() } }
                if (!TrackMeta.isUnknown(h.artist)) Option("Ir para o artista", Icons.Filled.Person, Periwinkle) { then { nav.openArtist(h.artist) } }
                Option("Ouvir no Spotify", Icons.Filled.OpenInNew, Yellow, "Abre o app do Spotify. Lá aparece que você está ouvindo") { then { vm.pause(); if (!spotify(context, h.title, h.artist)) say("O Spotify não está instalado") } }
                if (!tv) Option("Compartilhar", Icons.Filled.Share, Pink) { then { share(context, listOf(h.title, h.artist).filter { it.isNotBlank() }.joinToString(", "), OnlineMusic.idFor(h.uri)?.let { "https://music.youtube.com/watch?v=$it" }) } }
            }
            h.onRemove?.let { rm -> Option(h.removeLabel, Icons.Filled.RemoveCircleOutline, Periwinkle) { then { rm() } } }
        }
    }
}

@Composable
private fun Option(label: String, icon: ImageVector, color: Color, note: String? = null, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(color).border(2.dp, OnColor, RoundedCornerShape(20.dp)), Alignment.Center) { Icon(icon, null, Modifier.size(21.dp), tint = OnColor) }
        Column(Modifier.padding(start = 16.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = LocalRetro.current.inkSoft)
        }
    }

private fun share(c: Context, name: String, link: String?) =
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, listOfNotNull(name, link).joinToString("\n")), null))

/** Pede ao app do Spotify para tocar a música, pelo mesmo caminho que o Android usa nos comandos de voz. */
private fun spotify(c: Context, title: String, artist: String): Boolean {
    val name = if (TrackMeta.isUnknown(artist)) title else "$title $artist"
    val play = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(SPOTIFY)
        .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/audio").putExtra(MediaStore.EXTRA_MEDIA_TITLE, title)
        .putExtra(MediaStore.EXTRA_MEDIA_ARTIST, artist).putExtra(SearchManager.QUERY, name)
    val look = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(name))).setPackage(SPOTIFY)
    return listOf(play, look).any { runCatching { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
}
private const val SPOTIFY = "com.spotify.music"
